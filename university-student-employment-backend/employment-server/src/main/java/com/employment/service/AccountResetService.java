/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.employment.common.constant.ResultCode;
import com.employment.common.exception.BusinessException;
import com.employment.common.result.PageQuery;
import com.employment.common.result.PageResult;
import com.employment.common.util.PageUtils;
import com.employment.entity.AccountResetRequest;
import com.employment.entity.AccountResetRequest.Status;
import com.employment.entity.Notification.Kind;
import com.employment.entity.SysUser;
import com.employment.mapper.AccountResetRequestMapper;
import com.employment.mapper.SysUserMapper;
import com.employment.security.LoginUser;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class AccountResetService {
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final int VALID_MINUTES = 30;

    private final AccountResetRequestMapper requests;
    private final SysUserMapper users;
    private final AccountPasswordService passwords;
    private final NotificationOutboxService notifications;

    @Transactional
    public void request(String username) {
        SysUser user = lockUser(username, null);
        // A neutral response avoids revealing whether the username exists or can log in.
        if (!enabled(user) || latest(user.getId(), Status.PENDING) != null || approved(user) != null) return;
        AccountResetRequest request = new AccountResetRequest();
        request.setUserId(user.getId());
        request.setStatus(Status.PENDING);
        request.setRequestedAt(now());
        requests.insert(request);
    }

    public PageResult<RequestView> page(PageQuery query, Status status) {
        var page = requests.selectPage(PageUtils.toPage(query), Wrappers.<AccountResetRequest>lambdaQuery()
                .select(AccountResetRequest.class, field -> !"codeHash".equals(field.getProperty()))
                .eq(status != null, AccountResetRequest::getStatus, status)
                .orderByDesc(AccountResetRequest::getId));
        var ids = page.getRecords().stream().map(AccountResetRequest::getUserId).distinct().toList();
        Map<Long, SysUser> accounts = ids.isEmpty() ? Map.of() : users.selectBatchIds(ids).stream()
                .collect(Collectors.toMap(SysUser::getId, Function.identity()));
        return PageResult.of(page.getRecords().stream().map(row -> {
            SysUser user = accounts.get(row.getUserId());
            return new RequestView(row.getId(), row.getUserId(), user == null ? null : user.getUsername(),
                    user == null ? null : user.getRoleKey(), row.getStatus(), row.getRequestedAt(),
                    row.getHandledAt(), row.getHandlingNote(), row.getExpiresAt());
        }).toList(), page.getTotal(), page.getCurrent(), page.getSize());
    }

    @Transactional
    public Issued decide(LoginUser operator, long id, boolean approve, String note, String currentPassword) {
        if (!operator.isAdmin()) throw new BusinessException(ResultCode.FORBIDDEN, "需要管理员权限");
        passwords.requirePassword(operator, currentPassword);
        AccountResetRequest request = requests.selectById(id);
        if (request == null) throw new BusinessException(ResultCode.NOT_FOUND, "重置申请不存在");
        SysUser target = lockUser(null, request.getUserId());
        if (target == null || (approve && (!enabled(target) || target.getId().equals(operator.getUserId())))) {
            throw new BusinessException(ResultCode.BAD_REQUEST, "该账号不可由当前管理员重置");
        }
        LocalDateTime time = now();
        String code = approve ? newCode() : null;
        LocalDateTime expiration = approve ? time.plusMinutes(VALID_MINUTES) : null;
        int updated = requests.update(null, Wrappers.<AccountResetRequest>lambdaUpdate()
                .eq(AccountResetRequest::getId, id)
                .eq(AccountResetRequest::getStatus, Status.PENDING)
                .set(AccountResetRequest::getStatus, approve ? Status.APPROVED : Status.REJECTED)
                .set(AccountResetRequest::getHandledBy, operator.getUserId())
                .set(AccountResetRequest::getHandledAt, time)
                .set(AccountResetRequest::getHandlingNote, note.strip())
                .set(AccountResetRequest::getExpiresAt, expiration)
                .set(AccountResetRequest::getCredentialVersion, target.getCredentialVersion())
                .set(AccountResetRequest::getCodeHash, approve ? hash(code) : null));
        if (updated != 1) throw new BusinessException(ResultCode.CONFLICT, "申请已经处理，请刷新");

        if (approve) {
            notifications.enqueue(target.getId(), "管理员已通过你的密码重置申请，请在 30 分钟内设置新密码。",
                    Kind.PASSWORD_RESET);
            return new Issued(target.getUsername(), code, VALID_MINUTES);
        }
        notifications.enqueue(target.getId(), "管理员未通过你的密码重置申请，请联系管理员了解详情。",
                Kind.ADMIN_MESSAGE);
        return null;
    }

    @Transactional
    public void reset(String username, String code, String newPassword) {
        SysUser user = lockUser(username, null);
        AccountResetRequest request = enabled(user) ? approved(user) : null;
        if (request == null || !hash(code).equals(request.getCodeHash())) {
            throw new BusinessException(ResultCode.BAD_REQUEST, "账号或管理员重置码无效，也可能已过期");
        }
        use(user, request, newPassword);
    }

    @Transactional
    public void resetFromNotification(LoginUser principal, String newPassword) {
        SysUser user = lockUser(null, principal.getUserId());
        AccountResetRequest request = enabled(user) && user.getCredentialVersion() == principal.getCredentialVersion()
                ? approved(user) : null;
        if (request == null) throw new BusinessException(ResultCode.BAD_REQUEST, "暂无有效的管理员重置授权，请重新申请");
        use(user, request, newPassword);
    }

    public boolean hasApproval(LoginUser principal) {
        return requests.exists(Wrappers.<AccountResetRequest>lambdaQuery()
                .eq(AccountResetRequest::getUserId, principal.getUserId())
                .eq(AccountResetRequest::getStatus, Status.APPROVED)
                .eq(AccountResetRequest::getCredentialVersion, principal.getCredentialVersion())
                .gt(AccountResetRequest::getExpiresAt, now()));
    }

    private void use(SysUser user, AccountResetRequest request, String newPassword) {
        if (!passwords.replacePassword(user, newPassword)) {
            throw new BusinessException(ResultCode.CONFLICT, "账号状态已变化，请重新登录或申请重置");
        }
        requests.update(null, Wrappers.<AccountResetRequest>lambdaUpdate()
                .eq(AccountResetRequest::getId, request.getId())
                .set(AccountResetRequest::getStatus, Status.USED)
                .set(AccountResetRequest::getCodeHash, null));
    }

    private SysUser lockUser(String username, Long userId) {
        return users.selectOne(Wrappers.<SysUser>lambdaQuery()
                .eq(username != null, SysUser::getUsername, username)
                .eq(userId != null, SysUser::getId, userId)
                .last("FOR UPDATE"));
    }

    private AccountResetRequest latest(long userId, Status status) {
        return requests.selectOne(Wrappers.<AccountResetRequest>lambdaQuery()
                .eq(AccountResetRequest::getUserId, userId).eq(AccountResetRequest::getStatus, status)
                .orderByDesc(AccountResetRequest::getId).last("LIMIT 1 FOR UPDATE"));
    }

    private AccountResetRequest approved(SysUser user) {
        AccountResetRequest request = latest(user.getId(), Status.APPROVED);
        return request != null && request.getExpiresAt().isAfter(now())
                && request.getCredentialVersion() == user.getCredentialVersion() ? request : null;
    }

    private static boolean enabled(SysUser user) {
        return user != null && LoginUser.statusEnabled(user.getStatus());
    }

    private static LocalDateTime now() {
        return LocalDateTime.now();
    }

    private static String newCode() {
        byte[] random = new byte[24];
        RANDOM.nextBytes(random);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(random);
    }

    private static String hash(String code) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(code.getBytes(StandardCharsets.US_ASCII));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    public record Issued(String username, String resetCode, int validMinutes) { }
    public record RequestView(long id, long userId, String username, String roleKey, Status status,
                              LocalDateTime requestedAt, LocalDateTime handledAt, String handlingNote,
                              LocalDateTime expiresAt) { }
}
