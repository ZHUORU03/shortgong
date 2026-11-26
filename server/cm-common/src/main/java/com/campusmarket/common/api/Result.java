package com.campusmarket.common.api;

import com.fasterxml.jackson.annotation.JsonIgnore;

/**
 * 统一响应体。
 *
 * <p>契约（document/api/06_接口设计说明书 §1.2）：
 * <pre>{ "code": 0, "msg": "ok", "data": {...}, "traceId": "3f9a1c2e8b7d4a10" }</pre>
 *
 * <p>纪律：
 * <ul>
 *   <li>判断成败只看 {@code code}，不看 HTTP status（业务失败也是 200）</li>
 *   <li>{@code msg} 必须是可直接 toast 的中文，禁止把异常 message 透出（会泄露 SQL 与表名）</li>
 *   <li>{@code data} 出错时为 null，但字段本身必须存在（前端可能读 data.xxx）</li>
 * </ul>
 */
public record Result<T>(int code, String msg, T data, String traceId) {

    public static final int SUCCESS = ErrorCode.SUCCESS.getCode();

    public static <T> Result<T> ok(T data) {
        return new Result<>(SUCCESS, ErrorCode.SUCCESS.getMsg(), data, TraceContext.current());
    }

    public static Result<Void> ok() {
        return ok(null);
    }

    public static <T> Result<T> fail(ErrorCode errorCode) {
        return new Result<>(errorCode.getCode(), errorCode.getMsg(), null, TraceContext.current());
    }

    /** 覆盖默认文案时使用（例如「售价不能低于 ¥0.60」里的具体数值由调用方拼好传入） */
    public static <T> Result<T> fail(ErrorCode errorCode, String msgOverride) {
        return new Result<>(errorCode.getCode(), msgOverride, null, TraceContext.current());
    }

    public static <T> Result<T> fail(ErrorCode errorCode, String msgOverride, T data) {
        return new Result<>(errorCode.getCode(), msgOverride, data, TraceContext.current());
    }

    /**
     * 仅供服务端判断用。**必须 @JsonIgnore**：否则 Jackson 会把 record 的这个方法当成
     * 名为 {@code success} 的属性一起序列化出去，响应体就多出一个契约外的字段。
     */
    @JsonIgnore
    public boolean isSuccess() {
        return code == SUCCESS;
    }
}
