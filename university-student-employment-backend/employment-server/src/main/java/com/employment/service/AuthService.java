/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.employment.common.enums.AuditStatus;
import com.employment.common.enums.RoleKey;
import com.employment.common.exception.BusinessException;
import com.employment.common.constant.ResultCode;
import com.employment.config.StatisticsCacheEvictor;
import com.employment.dto.LoginRequest;
import com.employment.dto.RefreshRequest;
import com.employment.dto.RegisterRequest;
import com.employment.dto.StudentProfileRequest;
import com.employment.entity.Company;
import com.employment.entity.Student;
import com.employment.entity.SysUser;
import com.employment.mapper.CompanyMapper;
import com.employment.mapper.StudentMapper;
import com.employment.mapper.SysUserMapper;
import com.employment.security.JwtUtil;
import com.employment.security.LoginUser;
import com.employment.security.TokenBlacklist;
import com.employment.vo.LoginVO;
import com.employment.vo.UserVO;
import io.jsonwebtoken.Claims;
import lombok.RequiredArgsConstructor;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.DisabledException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.util.UUID;

/**
 * 认证服务：登录 / 注册 / 刷新 Token / 当前用户信息
 */
@Service
@RequiredArgsConstructor
public class AuthService {

    private final AuthenticationManager authenticationManager;
    private final PasswordEncoder passwordEncoder;
    private final JwtUtil jwtUtil;
    private final TokenBlacklist tokenBlacklist;
    private final SysUserMapper sysUserMapper;
    private final StudentMapper studentMapper;
    private final CompanyMapper companyMapper;
    private final StatisticsCacheEvictor cacheEvictor;

    /**
     * 登录：AuthenticationManager + BCrypt 校验，签发双 Token
     */
    public LoginVO login(LoginRequest request) {
        return loginWithPassword(request.getUsername(), request.getPassword(), "用户名或密码错误");
    }

    LoginVO loginWithPassword(String username, String password, String failureMessage) {
        Authentication authentication;
        try {
            authentication = authenticationManager.authenticate(
                    new UsernamePasswordAuthenticationToken(username, password));
        } catch (DisabledException e) {
            throw new BusinessException(ResultCode.UNAUTHORIZED, "账号已被封禁，请联系管理员");
        } catch (BadCredentialsException e) {
            throw new BusinessException(ResultCode.UNAUTHORIZED, failureMessage);
        }
        LoginUser loginUser = (LoginUser) authentication.getPrincipal();
        return buildLoginVO(loginUser.getUserId(), loginUser.getUsername(), loginUser.getRoleKey(),
                loginUser.getCredentialVersion());
    }

    /**
     * 注册（仅开放 STUDENT / COMPANY；管理员由 data.sql 预置）
     */
    @Transactional(rollbackFor = Exception.class)
    public LoginVO register(RegisterRequest request) {
        Long count = sysUserMapper.selectCount(
                new LambdaQueryWrapper<SysUser>().eq(SysUser::getUsername, request.getUsername()));
        if (count != null && count > 0) {
            throw new BusinessException(ResultCode.CONFLICT, "用户名已存在");
        }

        SysUser user = new SysUser();
        user.setUsername(request.getUsername());
        user.setPassword(passwordEncoder.encode(request.getPassword()));
        user.setRoleKey(request.getRoleKey());
        user.setStatus(1);
        sysUserMapper.insert(user);

        if (RoleKey.STUDENT.name().equals(request.getRoleKey())) {
            if (request.getRealName() == null || request.getRealName().isBlank()
                    || request.getMajor() == null || request.getMajor().isBlank()
                    || request.getEducation() == null || request.getEducation().isBlank()
                    || request.getGraduationYear() == null) {
                throw new BusinessException("学生注册必须填写姓名、专业、学历和毕业年份");
            }
            Student student = new Student();
            student.setUserId(user.getId());
            student.setRealName(request.getRealName().trim());
            student.setMajor(request.getMajor().trim());
            student.setGraduationYear(request.getGraduationYear());
            student.setEducation(request.getEducation().trim());
            studentMapper.insert(student);
        } else {
            if (request.getCompanyName() == null || request.getCompanyName().isBlank()) {
                throw new BusinessException("企业注册必须填写企业名称");
            }
            Company company = new Company();
            company.setUserId(user.getId());
            company.setCompanyName(request.getCompanyName());
            company.setAuditStatus(AuditStatus.PENDING.name());
            companyMapper.insert(company);
        }
        return buildLoginVO(user.getId(), user.getUsername(), user.getRoleKey(), user.getCredentialVersion());
    }

    /**
     * 学生修改本人资料。专业变化会影响就业率统计，所以清掉看板缓存。
     */
    public UserVO updateStudentProfile(Long userId, StudentProfileRequest request) {
        Student student = studentMapper.selectOne(
                new LambdaQueryWrapper<Student>().eq(Student::getUserId, userId));
        if (student == null) {
            throw new BusinessException(ResultCode.NOT_FOUND, "学生资料不存在");
        }
        student.setRealName(request.getRealName().trim());
        student.setMajor(request.getMajor().trim());
        student.setGraduationYear(request.getGraduationYear());
        student.setEducation(request.getEducation().trim());
        studentMapper.updateById(student);
        cacheEvictor.evictAll();
        return currentUser(userId);
    }

    /**
     * 刷新 Token：Refresh Token（7 天）换新双 Token
     *
     * ⚠️ 修复记录：原实现未校验 Refresh Token 是否在黑名单中，
     *   若管理员强制下线或登出后 Refresh Token 也被加入黑名单，
     *   仍可通过该 Token 换取新 Access Token，成为安全漏洞。
     *   现增加黑名单校验，与 Access Token 的校验逻辑对齐。
     */
    @Transactional(rollbackFor = Exception.class, timeout = 60)
    public LoginVO refresh(RefreshRequest request) {
        String refreshToken = request.getRefreshToken();
        Claims claims = jwtUtil.parse(refreshToken);
        if (claims == null || claims.getExpiration() == null
                || !JwtUtil.TYPE_REFRESH.equals(claims.get(JwtUtil.CLAIM_TYPE, String.class))) {
            throw new BusinessException(ResultCode.UNAUTHORIZED, "Refresh Token 无效或已过期");
        }
        String tokenKey = TokenBlacklist.tokenKey(refreshToken, claims);
        String sessionId = refreshSessionId(claims, tokenKey);
        if (tokenBlacklist.isRevoked(tokenKey, sessionId)) {
            throw new BusinessException(ResultCode.UNAUTHORIZED, "Refresh Token 已失效，请重新登录");
        }
        Long userId = ((Number) claims.get(JwtUtil.CLAIM_USER_ID)).longValue();
        SysUser user = sysUserMapper.selectById(userId);
        if (user == null || user.getStatus() != 1) {
            throw new BusinessException(ResultCode.UNAUTHORIZED, "用户不存在或已被封禁");
        }
        if (user.getCredentialVersion() != JwtUtil.credentialVersion(claims)) {
            throw new BusinessException(ResultCode.UNAUTHORIZED, "登录凭证已失效，请重新登录");
        }
        if (!tokenBlacklist.revokeToken(tokenKey, claims.getExpiration().getTime())) {
            throw new BusinessException(ResultCode.UNAUTHORIZED, "Refresh Token 已使用，请重新登录");
        }
        return buildLoginVO(user.getId(), user.getUsername(), user.getRoleKey(), sessionId,
                user.getCredentialVersion());
    }

    /**
     * 当前登录用户信息（含学生/企业关联资料）
     */
    public UserVO currentUser(Long userId) {
        SysUser user = sysUserMapper.selectById(userId);
        if (user == null) {
            throw new BusinessException(ResultCode.UNAUTHORIZED, "用户不存在");
        }
        UserVO.UserVOBuilder builder = UserVO.builder()
                .id(user.getId())
                .username(user.getUsername())
                .roleKey(user.getRoleKey())
                .status(user.getStatus());

        if (RoleKey.STUDENT.name().equals(user.getRoleKey())) {
            Student student = studentMapper.selectOne(
                    new LambdaQueryWrapper<Student>().eq(Student::getUserId, user.getId()));
            if (student != null) {
                builder.studentId(student.getId())
                        .realName(student.getRealName())
                        .major(student.getMajor())
                        .graduationYear(student.getGraduationYear())
                        .education(student.getEducation());
            }
        } else if (RoleKey.COMPANY.name().equals(user.getRoleKey())) {
            Company company = companyMapper.selectOne(
                    new LambdaQueryWrapper<Company>().eq(Company::getUserId, user.getId()));
            if (company != null) {
                builder.companyId(company.getId())
                        .companyName(company.getCompanyName())
                        .companyAuditStatus(company.getAuditStatus())
                        .companyRejectReason(company.getRejectReason());
            }
        }
        return builder.build();
    }

    /**
     * 登出：将 Access Token 和 Refresh Token 加入黑名单，使其在有效期内不可再使用
     *
     * ⚠️ 修复记录：原实现仅将 Access Token 加入黑名单，Refresh Token 仍可使用，
     *   登出后可通过 Refresh Token 换取新的 Access Token 绕过登出。
     *   现同时将 Refresh Token 加入黑名单，确保登出后双 Token 均失效。
     *   调用方需同时传入 accessToken 和 refreshToken（Controller 层从请求体获取）。
     */
    @Transactional(rollbackFor = Exception.class)
    public void logout(String accessToken, String refreshToken) {
        Claims access = jwtUtil.parse(accessToken);
        if (access == null || access.getExpiration() == null
                || !JwtUtil.TYPE_ACCESS.equals(access.get(JwtUtil.CLAIM_TYPE, String.class))) {
            return;
        }
        String sessionId = access.get(JwtUtil.CLAIM_SESSION_ID, String.class);
        if (refreshToken != null) {
            Claims refresh = jwtUtil.parse(refreshToken);
            if (refresh != null && refresh.getExpiration() != null
                    && JwtUtil.TYPE_REFRESH.equals(refresh.get(JwtUtil.CLAIM_TYPE, String.class))
                    && access.get(JwtUtil.CLAIM_USER_ID).equals(refresh.get(JwtUtil.CLAIM_USER_ID))) {
                String key = TokenBlacklist.tokenKey(refreshToken, refresh);
                String refreshSession = refreshSessionId(refresh, key);
                if (sessionId == null || sessionId.equals(refreshSession)) {
                    tokenBlacklist.revokeToken(key, refresh.getExpiration().getTime());
                    sessionId = refreshSession;
                }
            }
        }
        tokenBlacklist.revokeToken(TokenBlacklist.tokenKey(accessToken, access), access.getExpiration().getTime());
        if (sessionId != null) {
            long tokenLifetime = Math.max(jwtUtil.getAccessExpireMillis(), jwtUtil.getRefreshExpireMillis());
            tokenBlacklist.revokeSession(sessionId,
                    System.currentTimeMillis() + tokenLifetime + Duration.ofMinutes(2).toMillis());
        }
    }

    private static String refreshSessionId(Claims claims, String tokenKey) {
        String sessionId = claims.get(JwtUtil.CLAIM_SESSION_ID, String.class);
        return sessionId == null ? "legacy-" + tokenKey : sessionId;
    }

    LoginVO buildLoginVO(Long userId, String username, String roleKey, int version) {
        return buildLoginVO(userId, username, roleKey, UUID.randomUUID().toString(), version);
    }

    private LoginVO buildLoginVO(Long userId, String username, String roleKey, String sessionId, int version) {
        String accessToken = jwtUtil.generateAccessToken(userId, username, roleKey, sessionId, version);
        String refreshToken = jwtUtil.generateRefreshToken(userId, username, roleKey, sessionId, version);
        return LoginVO.builder()
                .tokenType("Bearer")
                .accessToken(accessToken)
                .refreshToken(refreshToken)
                .expiresIn(jwtUtil.getAccessExpireMillis() / 1000)
                .user(currentUser(userId))
                .build();
    }
}
