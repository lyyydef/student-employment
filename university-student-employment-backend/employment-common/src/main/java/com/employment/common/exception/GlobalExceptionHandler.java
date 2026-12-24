/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.common.exception;

import com.employment.common.constant.ResultCode;
import com.employment.common.result.Result;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.validation.BindException;
import org.springframework.validation.FieldError;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import jakarta.validation.ConstraintViolationException;
import java.util.stream.Collectors;

/**
 * 全局异常处理器：统一兜底，返回 { code, message, data }
 */
@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler {

    /** 业务异常 */
    @ExceptionHandler(BusinessException.class)
    public ResponseEntity<Result<Void>> handleBusiness(BusinessException e) {
        return ResponseEntity.status(mapHttpStatus(e.getCode()))
                .body(Result.error(e.getCode(), e.getMessage()));
    }

    /** @RequestBody 参数校验失败（JSR-303） */
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<Result<Void>> handleMethodArgumentNotValid(MethodArgumentNotValidException e) {
        String msg = e.getBindingResult().getFieldErrors().stream()
                .map(f -> f.getField() + ": " + f.getDefaultMessage())
                .collect(Collectors.joining("; "));
        return ResponseEntity.badRequest().body(Result.error(ResultCode.BAD_REQUEST, msg));
    }

    /** 表单绑定校验失败 */
    @ExceptionHandler(BindException.class)
    public ResponseEntity<Result<Void>> handleBind(BindException e) {
        String msg = e.getBindingResult().getFieldErrors().stream()
                .map(FieldError::getDefaultMessage)
                .collect(Collectors.joining("; "));
        return ResponseEntity.badRequest().body(Result.error(ResultCode.BAD_REQUEST, msg));
    }

    /** 方法级参数校验失败（@RequestParam / @PathVariable + @Validated） */
    @ExceptionHandler(ConstraintViolationException.class)
    public ResponseEntity<Result<Void>> handleConstraintViolation(ConstraintViolationException e) {
        return ResponseEntity.badRequest().body(Result.error(ResultCode.BAD_REQUEST, e.getMessage()));
    }

    /** 缺少请求参数 */
    @ExceptionHandler(MissingServletRequestParameterException.class)
    public ResponseEntity<Result<Void>> handleMissingParam(MissingServletRequestParameterException e) {
        return ResponseEntity.badRequest()
                .body(Result.error(ResultCode.BAD_REQUEST, "缺少参数: " + e.getParameterName()));
    }

    /** 权限不足（@PreAuthorize 等抛出的 AccessDeniedException） */
    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<Result<Void>> handleAccessDenied(AccessDeniedException e) {
        return ResponseEntity.status(HttpStatus.FORBIDDEN)
                .body(Result.error(ResultCode.FORBIDDEN, "无权限访问"));
    }

    /** 重复键（用户名重复等数据库唯一约束兜底） */
    @ExceptionHandler(DuplicateKeyException.class)
    public ResponseEntity<Result<Void>> handleDuplicateKey(DuplicateKeyException e) {
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(Result.error(ResultCode.CONFLICT, "数据已存在，请勿重复提交"));
    }

    /** 乐观锁并发冲突 */
    @ExceptionHandler(OptimisticLockConflictException.class)
    public ResponseEntity<Result<Void>> handleOptimisticLock(OptimisticLockConflictException e) {
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(Result.error(ResultCode.CONFLICT, e.getMessage()));
    }

    /** 上传文件超过大小限制 */
    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ResponseEntity<Result<Void>> handleMaxUpload(MaxUploadSizeExceededException e) {
        return ResponseEntity.badRequest()
                .body(Result.error(ResultCode.BAD_REQUEST, "文件大小超过限制（最大 5MB）"));
    }

    /**
     * 请求体不可解析（畸形 JSON，或**字段类型 / 日期格式不匹配**）
     *
     * 🎤 答辩可讲（把"含糊的 400"变成"能自救的 400"）：
     *   原实现无论什么原因都回一句「请求格式错误，请检查 JSON 结构」。
     *   但实测最常触发的**根本不是畸形 JSON，而是日期格式不匹配**：
     *   `spring.jackson.date-format: yyyy-MM-dd HH:mm:ss` 会作用于
     *   `LocalDateTime` 的**反序列化**（不只是序列化！），因此
     *   `"2026-11-20T14:00:00"`（ISO 带 T，正是 API文档 示例的写法）会被拒，
     *   只有 `"2026-11-20 14:00:00"`（空格分隔）才通过。
     *   调用方拿着"请检查 JSON 结构"完全猜不到问题出在日期上——
     *   **错误提示把人引向错误的排查方向，比报错本身更浪费时间**。
     *
     *   现在把具体原因透出来，并在识别到 LocalDateTime 时直接给出正确格式，
     *   调用方一次就能改对。前端 `el-date-picker` 用
     *   `value-format="YYYY-MM-DD HH:mm:ss"` 恰好匹配，所以自有前端不受影响；
     *   这条改动主要救的是"照文档写代码"的第三方集成方。
     */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<Result<Void>> handleNotReadable(HttpMessageNotReadableException e) {
        String detail = e.getMostSpecificCause() == null ? "" : e.getMostSpecificCause().getMessage();
        String hint;
        if (detail != null && detail.contains("LocalDateTime")) {
            hint = "日期时间字段格式不正确：请使用 \"yyyy-MM-dd HH:mm:ss\"（空格分隔，"
                    + "例如 2026-11-20 14:00:00），不要使用 ISO 的 \"T\" 分隔形式";
        } else if (detail != null && !detail.isBlank()) {
            hint = "请求体解析失败：" + detail;
        } else {
            hint = "请求格式错误，请检查 JSON 结构";
        }
        log.warn("请求体解析失败: {}", detail);
        return ResponseEntity.badRequest().body(Result.error(ResultCode.BAD_REQUEST, hint));
    }

    /** 请求方法不支持（POST 调 GET 等） */
    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<Result<Void>> handleMethodNotSupported(HttpRequestMethodNotSupportedException e) {
        return ResponseEntity.status(HttpStatus.METHOD_NOT_ALLOWED)
                .body(Result.error(ResultCode.METHOD_NOT_ALLOWED, "请求方法不允许: " + e.getMethod()));
    }

    /** 参数类型不匹配（@RequestParam 传入字符串但参数是 int） */
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<Result<Void>> handleTypeMismatch(MethodArgumentTypeMismatchException e) {
        return ResponseEntity.badRequest()
                .body(Result.error(ResultCode.BAD_REQUEST, "参数类型错误: " + e.getName()));
    }

    /** 静态资源 404 不打印异常日志 */
    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<Result<Void>> handleNoResource(NoResourceFoundException e) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .body(Result.error(ResultCode.NOT_FOUND, "资源不存在"));
    }

    /** 未捕获的其余异常，统一兜底 */
    @ExceptionHandler(Exception.class)
    public ResponseEntity<Result<Void>> handleOther(Exception e) {
        log.error("未捕获的异常:", e);
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(Result.error(ResultCode.INTERNAL_ERROR, "服务器内部错误"));
    }

    /** 业务错误码 -> HTTP 状态码 */
    private HttpStatus mapHttpStatus(int code) {
        return switch (code) {
            case 400, 1001, 1002, 1003, 1004, 1005 -> HttpStatus.BAD_REQUEST;
            case 401 -> HttpStatus.UNAUTHORIZED;
            case 403 -> HttpStatus.FORBIDDEN;
            case 404 -> HttpStatus.NOT_FOUND;
            case 429 -> HttpStatus.TOO_MANY_REQUESTS;
            case 409 -> HttpStatus.CONFLICT;
            default -> HttpStatus.INTERNAL_SERVER_ERROR;
        };
    }
}