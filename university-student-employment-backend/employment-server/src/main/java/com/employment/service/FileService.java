/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.employment.common.constant.ResultCode;
import com.employment.common.exception.BusinessException;
import com.employment.dto.ResumeRequest;
import com.employment.entity.Resume;
import com.employment.entity.ResumeAttachment;
import com.employment.entity.Student;
import com.employment.mapper.ResumeAttachmentMapper;
import com.employment.mapper.ResumeMapper;
import com.employment.mapper.StudentMapper;
import com.employment.security.LoginUser;
import com.employment.vo.AttachmentVO;
import com.employment.vo.ResumeVO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.core.io.UrlResource;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.HexFormat;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * 文件服务：
 * - 上传：multipart/form-data，仅 PDF、<=5MB、UUID 重命名、本地磁盘存储
 * - 当前附件仅学生本人及管理员可下载，企业通过投递快照下载历史附件。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class FileService {

    private final ResumeService resumeService;
    private final ResumeHistoryService history;
    private final ResumeMapper resumeMapper;
    private final ResumeAttachmentMapper attachmentMapper;
    private final StudentMapper studentMapper;

    @Value("${employment.file.upload-dir:./uploads}")
    private String uploadDir;

    private static final long MAX_SIZE = 5L * 1024 * 1024; // 5MB
    /** 简历附件：仅 PDF */
    private static final List<String> ALLOWED_EXTENSIONS = List.of(".pdf");
    /** 营业执照：文档 §7.2 说的是"营业执照图片"，故允许常见图片格式 */
    private static final List<String> ALLOWED_LICENSE_EXTENSIONS =
            List.of(".pdf", ".jpg", ".jpeg", ".png", ".webp");
    private static final String LICENSE_REFERENCE_PREFIX = "/uploads/";
    private static final String OWNED_LICENSE_DIR = "license/companies/";
    private static final Pattern LICENSE_REFERENCE = Pattern.compile(
            "/uploads/license/(?:[a-zA-Z0-9_-]+/)*[a-zA-Z0-9_.-]+\\.(?i:pdf|jpe?g|png|webp)");

    /**
     * 学生上传简历 PDF 附件
     * 绑定到指定简历；resumeId 为空时绑定到默认简历（兼容旧入口）
     */
    @Transactional(rollbackFor = Exception.class)
    public AttachmentVO uploadResumeAttachment(Long userId, Long resumeId, MultipartFile file) {
        validateFile(file);
        Student student = resumeService.lockStudent(userId);
        Resume resume;
        if (resumeId != null) {
            resume = resumeService.requireOwned(student.getId(), resumeId);
        } else {
            resume = resumeService.getOrCreateDefault(student);
        }

        return attachPdf(resume.getId(), file);
    }

    @Transactional(rollbackFor = Exception.class)
    public ResumeVO createResumeFromPdf(Long userId, ResumeRequest request, MultipartFile file) {
        validateFile(file);
        ResumeVO resume = resumeService.create(userId, request);
        resume.setAttachments(List.of(attachPdf(resume.getId(), file)));
        return resume;
    }

    private AttachmentVO attachPdf(Long resumeId, MultipartFile file) {
        history.ensureBaseline(resumeId);
        String relativePath = "resume/" + LocalDate.now().format(DateTimeFormatter.ofPattern("yyyyMM"))
                + "/" + UUID.randomUUID() + ".pdf";
        Path uploaded = resolve(relativePath);
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                if (status != STATUS_ROLLED_BACK) return;
                try {
                    Files.deleteIfExists(uploaded);
                } catch (IOException e) {
                    log.warn("回滚后无法清理本次上传的简历附件: {}", relativePath, e);
                }
            }
        });
        store(file, relativePath);

        ResumeAttachment attachment = new ResumeAttachment();
        attachment.setResumeId(resumeId);
        attachment.setFileName(file.getOriginalFilename());
        attachment.setFilePath(relativePath);
        attachment.setFileSize(file.getSize());
        attachmentMapper.insert(attachment);
        history.append(resumeId, "ATTACHMENT");
        return ResumeService.toAttachmentVO(attachment);
    }

    @Transactional(rollbackFor = Exception.class)
    public void deleteResumeAttachment(Long userId, Long attachmentId) {
        Student student = resumeService.lockStudent(userId);
        ResumeAttachment attachment = attachmentMapper.selectById(attachmentId);
        if (attachment == null) {
            throw new BusinessException(ResultCode.NOT_FOUND, "附件不存在");
        }

        Long resumeId = resumeService.requireOwned(student.getId(), attachment.getResumeId()).getId();
        history.ensureBaseline(resumeId);
        attachmentMapper.deleteById(attachmentId);
        // 历史版本和投递快照继续使用同一个文件。
        history.append(resumeId, "ATTACHMENT_REMOVED");
    }

    /** 按企业隔离上传，返回用于提交审核的内部引用。 */
    public String uploadLicense(Long companyId, MultipartFile file) {
        String extension = validateLicenseFile(file);
        String relativePath = licenseDirectory(companyId) + UUID.randomUUID() + "." + extension;
        store(file, relativePath);
        return LICENSE_REFERENCE_PREFIX + relativePath;
    }

    /** 新提交的执照必须是当前企业自己上传的文件。 */
    public void requireOwnedLicenseUpload(Long companyId, String reference) {
        String relativePath = licenseRelativePath(reference);
        if (!relativePath.startsWith(licenseDirectory(companyId))) {
            throw new BusinessException(ResultCode.FORBIDDEN, "只能提交本企业上传的营业执照");
        }
        licenseFile(relativePath);
    }

    /** 由企业资料服务完成权限校验后读取当前关联的文件。 */
    public ResponseEntity<Resource> readCompanyLicense(Long companyId, String reference) {
        String relativePath = licenseRelativePath(reference);
        if (relativePath.startsWith(OWNED_LICENSE_DIR) && !relativePath.startsWith(licenseDirectory(companyId))) {
            throw new BusinessException(ResultCode.FORBIDDEN, "营业执照不属于本企业");
        }
        Path file = licenseFile(relativePath);
        String extension = StringUtils.getFilenameExtension(relativePath).toLowerCase(Locale.ROOT);
        MediaType type = switch (extension) {
            case "png" -> MediaType.IMAGE_PNG;
            case "jpg", "jpeg" -> MediaType.IMAGE_JPEG;
            case "webp" -> MediaType.parseMediaType("image/webp");
            default -> MediaType.APPLICATION_PDF;
        };
        try {
            return ResponseEntity.ok()
                    .cacheControl(CacheControl.noStore())
                    .contentType(type)
                    .header(HttpHeaders.CONTENT_DISPOSITION, "inline; filename=license." + extension)
                    .header("X-Content-Type-Options", "nosniff")
                    .body(new UrlResource(file.toUri()));
        } catch (IOException e) {
            throw new BusinessException(ResultCode.INTERNAL_ERROR, "营业执照读取失败");
        }
    }

    private static String licenseDirectory(Long companyId) {
        return OWNED_LICENSE_DIR + companyId + "/";
    }

    private static String licenseRelativePath(String reference) {
        if (reference == null || !LICENSE_REFERENCE.matcher(reference).matches()) {
            throw new BusinessException(ResultCode.NOT_FOUND, "营业执照不存在或文件引用无效");
        }
        return reference.substring(LICENSE_REFERENCE_PREFIX.length());
    }

    private Path licenseFile(String relativePath) {
        Path directory = resolve("license");
        Path file = resolve(relativePath);
        for (Path entry = file; !entry.equals(directory); entry = entry.getParent()) {
            if (Files.isSymbolicLink(entry)) {
                throw new BusinessException(ResultCode.NOT_FOUND, "营业执照文件不存在");
            }
        }
        if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) {
            throw new BusinessException(ResultCode.NOT_FOUND, "营业执照文件不存在");
        }
        return file;
    }

    /** 下载当前附件，含简历归属校验。 */
    public ResponseEntity<Resource> download(Long attachmentId, LoginUser loginUser) {
        if (loginUser.isCompany()) {
            throw new BusinessException(ResultCode.FORBIDDEN, "请通过投递快照下载简历附件");
        }
        ResumeAttachment attachment = attachmentMapper.selectById(attachmentId);
        if (attachment == null) {
            throw new BusinessException(ResultCode.NOT_FOUND, "附件不存在");
        }
        checkDownloadPermission(attachment, loginUser);

        return readStored(attachment.getFilePath(), attachment.getFileName());
    }

    /** 仅供完成权限校验的业务入口调用。路径不由 HTTP 请求直接传入。 */
    public ResponseEntity<Resource> readStored(String relativePath, String fileName) {
        Path file = resolve(relativePath);
        if (!Files.exists(file)) {
            throw new BusinessException(ResultCode.NOT_FOUND, "文件不存在或已被清理");
        }
        try {
            Resource resource = new UrlResource(file.toUri());
            String encodedName = URLEncoder.encode(fileName, StandardCharsets.UTF_8)
                    .replace("+", "%20");
            return ResponseEntity.ok()
                    .cacheControl(CacheControl.noStore())
                    .contentType(MediaType.APPLICATION_PDF)
                    .header(HttpHeaders.CONTENT_DISPOSITION,
                            "inline; filename*=UTF-8''" + encodedName)
                    .body(resource);
        } catch (IOException e) {
            throw new BusinessException(ResultCode.INTERNAL_ERROR, "文件读取失败");
        }
    }

    /** 学生只能下载自己的当前附件。 */
    private void checkDownloadPermission(ResumeAttachment attachment, LoginUser loginUser) {
        if (loginUser.isAdmin()) {
            return;
        }
        Resume resume = resumeMapper.selectById(attachment.getResumeId());
        if (resume == null) {
            throw new BusinessException(ResultCode.NOT_FOUND, "附件关联的简历不存在");
        }
        if (loginUser.isStudent()) {
            Student student = studentMapper.selectOne(
                    new LambdaQueryWrapper<Student>().eq(Student::getUserId, loginUser.getUserId()));
            if (student == null || !student.getId().equals(resume.getStudentId())) {
                throw new BusinessException(ResultCode.FORBIDDEN, "只能下载自己简历的附件");
            }
            return;
        }
        throw new BusinessException(ResultCode.FORBIDDEN, "无权限下载该附件");
    }

    /** 简历附件：严格只允许 PDF（方案 §五.5：文件上传仅 PDF、≤5MB） */
    private void validateFile(MultipartFile file) {
        checkCommon(file);
        String lower = originalName(file).toLowerCase(Locale.ROOT);
        boolean extOk = ALLOWED_EXTENSIONS.stream().anyMatch(lower::endsWith);
        String contentType = file.getContentType();
        boolean typeOk = contentType != null
                && (contentType.equalsIgnoreCase("application/pdf") || contentType.equalsIgnoreCase("application/octet-stream"));
        if (!extOk || !typeOk) {
            throw new BusinessException("仅支持上传 PDF 文件");
        }
    }

    /**
     * 营业执照：允许 pdf / jpg / jpeg / png / webp，并返回规范化后的扩展名
     *
     * 扩展名以**文件名后缀**为准（multipart 的 Content-Type 经常缺失或不准，
     * 只做"若有则必须匹配"的宽松校验，避免误拒）。
     */
    private String validateLicenseFile(MultipartFile file) {
        checkCommon(file);
        String lower = originalName(file).toLowerCase(Locale.ROOT);
        String extension = ALLOWED_LICENSE_EXTENSIONS.stream()
                .filter(lower::endsWith)
                .map(ext -> ext.substring(1))
                .findFirst()
                .orElseThrow(() -> new BusinessException("营业执照仅支持 PDF、JPG、PNG、WEBP 格式"));

        String contentType = file.getContentType();
        if (contentType != null && !contentType.isBlank()
                && !contentType.equalsIgnoreCase("application/octet-stream")) {
            boolean typeOk = contentType.startsWith("image/") || contentType.equalsIgnoreCase("application/pdf");
            if (!typeOk) {
                throw new BusinessException("营业执照仅支持 PDF、JPG、PNG、WEBP 格式");
            }
        }
        try (var input = file.getInputStream()) {
            String signature = HexFormat.of().formatHex(input.readNBytes(12));
            boolean matches = switch (extension) {
                case "pdf" -> signature.startsWith("255044462d");
                case "jpg", "jpeg" -> signature.startsWith("ffd8ff");
                case "png" -> signature.startsWith("89504e470d0a1a0a");
                case "webp" -> signature.startsWith("52494646") && signature.startsWith("57454250", 16);
                default -> false;
            };
            if (!matches) throw new BusinessException("营业执照内容与所选格式不符");
        } catch (IOException e) {
            throw new BusinessException("无法读取上传的营业执照");
        }
        return "jpeg".equals(extension) ? "jpg" : extension;
    }

    /** 通用校验：非空 + 大小上限 */
    private void checkCommon(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new BusinessException("上传文件不能为空");
        }
        if (file.getSize() > MAX_SIZE) {
            throw new BusinessException("文件大小超过限制（最大 5MB）");
        }
    }

    private String originalName(MultipartFile file) {
        return StringUtils.cleanPath(
                file.getOriginalFilename() == null ? "" : file.getOriginalFilename());
    }

    private void store(MultipartFile file, String relativePath) {
        try {
            Path target = resolve(relativePath);
            Files.createDirectories(target.getParent());
            try (var input = file.getInputStream()) {
                Files.copy(input, target, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException e) {
            log.error("文件保存失败: {}", relativePath, e);
            throw new BusinessException(ResultCode.INTERNAL_ERROR, "文件保存失败");
        }
    }

    /**
     * 将相对路径解析为绝对路径，并校验结果仍在上传目录内，防止路径遍历攻击
     *
     * ⚠️ 修复记录：原实现只做了 normalize() 但未校验边界，
     *   若 relativePath 包含 ../../ 等遍历序列，normalize 后路径可能逃逸出上传目录。
     *   当前 relativePath 由代码内部生成（resume/yyyymm/uuid.pdf），不直接接受用户输入，
     *   但 download() 从数据库读取 attachment.getFilePath()——若数据库被注入或人工修改，
     *   就可能触发路径遍历。现增加边界校验，彻底堵死该攻击面。
     */
    public Path resolve(String relativePath) {
        Path baseDir = Paths.get(uploadDir).toAbsolutePath().normalize();
        Path resolved = baseDir.resolve(relativePath).normalize();
        if (!resolved.startsWith(baseDir)) {
            throw new BusinessException(ResultCode.FORBIDDEN, "非法文件路径");
        }
        return resolved;
    }
}
