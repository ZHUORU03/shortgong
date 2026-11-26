package com.campusmarket.app.web;

import com.campusmarket.common.api.ErrorCode;
import com.campusmarket.common.api.Result;
import com.campusmarket.common.exception.BizException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.ConstraintViolationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.BindException;
import org.springframework.validation.FieldError;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 全局异常出口 —— **统一响应体的唯一出口，Controller 不允许自己 try-catch 拼错误返回**。
 *
 * <p>分层策略：
 * <ul>
 *   <li>{@link BizException}：预期内的业务失败，{@code msg} 原样给用户，日志记 warn</li>
 *   <li>参数校验类：折叠成 {@code 1001}，并把字段级明细放进 {@code data.errors}，前端可就地标红</li>
 *   <li>其他一切：折叠成 {@code 1006}，**异常堆栈只进日志**。绝不把 {@code e.getMessage()}
 *       透出去——它常含 SQL 片段与表名字段名，属于信息泄露</li>
 * </ul>
 */
@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(BizException.class)
    public ResponseEntity<Result<Object>> handleBiz(BizException e, HttpServletRequest request) {
        ErrorCode code = e.getErrorCode();
        log.warn("业务失败 code={} path={} msg={}", code.getCode(), request.getRequestURI(), e.getMessage());
        // 契约（§1.2）：HTTP status 只表达传输层语义，与业务 code 解耦。
        // 只有鉴权与限流这几类「前端要换动作」的失败才用非 200，其余业务失败一律 200。
        HttpStatus status = switch (code) {
            case UNAUTHORIZED -> HttpStatus.UNAUTHORIZED;
            case FORBIDDEN -> HttpStatus.FORBIDDEN;
            case RATE_LIMITED -> HttpStatus.TOO_MANY_REQUESTS;
            default -> HttpStatus.OK;
        };
        return ResponseEntity.status(status).body(Result.fail(code, e.getMessage(), e.getPayload()));
    }

    /** @RequestBody + @Valid 校验失败 */
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public Result<Map<String, String>> handleInvalidBody(MethodArgumentNotValidException e) {
        Map<String, String> errors = new LinkedHashMap<>();
        for (FieldError fieldError : e.getBindingResult().getFieldErrors()) {
            errors.putIfAbsent(fieldError.getField(), fieldError.getDefaultMessage());
        }
        return Result.fail(ErrorCode.PARAM_INVALID, ErrorCode.PARAM_INVALID.getMsg(), errors);
    }

    /** 表单/Query 绑定校验失败 */
    @ExceptionHandler(BindException.class)
    public Result<Map<String, String>> handleBind(BindException e) {
        Map<String, String> errors = new LinkedHashMap<>();
        e.getFieldErrors().forEach(fe -> errors.putIfAbsent(fe.getField(), fe.getDefaultMessage()));
        return Result.fail(ErrorCode.PARAM_INVALID, ErrorCode.PARAM_INVALID.getMsg(), errors);
    }

    /** @RequestParam 上的 @Min/@NotNull 等约束 */
    @ExceptionHandler(ConstraintViolationException.class)
    public Result<Map<String, String>> handleConstraint(ConstraintViolationException e) {
        Map<String, String> errors = new LinkedHashMap<>();
        e.getConstraintViolations()
                .forEach(v -> errors.putIfAbsent(String.valueOf(v.getPropertyPath()), v.getMessage()));
        return Result.fail(ErrorCode.PARAM_INVALID, ErrorCode.PARAM_INVALID.getMsg(), errors);
    }

    @ExceptionHandler({
            MissingServletRequestParameterException.class,
            MethodArgumentTypeMismatchException.class,
            HttpMessageNotReadableException.class,
            IllegalArgumentException.class
    })
    public Result<Object> handleBadRequest(Exception e) {
        log.warn("请求参数不合法：{}", e.getMessage());
        return Result.fail(ErrorCode.PARAM_INVALID);
    }

    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<Result<Object>> handleNoResource(NoResourceFoundException e) {
        // 路径不存在属于传输层语义，HTTP 用 404，body 仍走统一结构
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Result.fail(ErrorCode.NOT_FOUND));
    }

    /**
     * 上传超过 multipart 限制。
     *
     * <p>Spring 在进入 Controller 之前就抛这个异常，所以 {@code UploadService} 里的
     * 大小校验对「超大文件」根本来不及执行——必须在这里兜住，否则用户看到的是 1006 系统繁忙，
     * 而真实原因是图片太大（用户改小就能成功，错误文案必须说清）。
     */
    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ResponseEntity<Result<Object>> handleUploadTooLarge(MaxUploadSizeExceededException e) {
        log.warn("上传文件超过限制：{}", e.getMessage());
        return ResponseEntity.status(HttpStatus.OK)
                .body(Result.fail(ErrorCode.FILE_TOO_LARGE, "图片不能超过 5MB"));
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<Result<Object>> handleMethodNotSupported(HttpRequestMethodNotSupportedException e) {
        return ResponseEntity.status(HttpStatus.METHOD_NOT_ALLOWED).body(Result.fail(ErrorCode.PARAM_INVALID));
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<Result<Object>> handleUnexpected(Exception e, HttpServletRequest request) {
        // traceId 会随日志一起打进 logback，用户截屏的 traceId 能直接定位这一行
        log.error("未捕获异常 path={} method={}", request.getRequestURI(), request.getMethod(), e);
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(Result.fail(ErrorCode.SERVER_ERROR));
    }
}
