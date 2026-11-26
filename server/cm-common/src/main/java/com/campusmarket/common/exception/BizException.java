package com.campusmarket.common.exception;

import com.campusmarket.common.api.ErrorCode;

/**
 * 业务异常。**这是唯一允许携带「可展示文案」的异常类型**。
 *
 * <p>与 {@link RuntimeException} 的区别：BizException 是「预期内的失败」（库存抢完、状态不对），
 * 全局处理器会把它转成 {@code {code, msg}} 原样返回；其他异常一律折叠成 {@code SERVER_ERROR}，
 * 详情只进日志。这条界线不能模糊，否则 SQL 异常会漏到用户界面上。
 */
public class BizException extends RuntimeException {

    private final ErrorCode errorCode;

    /**
     * 需要随错误一起返回给前端的结构化数据，落在响应体的 {@code data} 上。
     *
     * <p>目前只有两处用：机审命中回 {@code data.words}（前端高亮违规词）、
     * 售价过低回 {@code data.minPrice}（前端直接把输框改成下限）。
     * 其余场景保持 {@code null} —— 契约规定 {@code data} 字段必须存在但可以为 null。
     */
    private final Object payload;

    public BizException(ErrorCode errorCode) {
        this(errorCode, errorCode.getMsg(), null, null);
    }

    /** msgOverride 用于拼接动态内容，如「售价不能低于 ¥0.60」 */
    public BizException(ErrorCode errorCode, String msgOverride) {
        this(errorCode, msgOverride, null, null);
    }

    /** 需要把底层异常带进日志（但不给用户看）时用，保留 cause 供排查 */
    public BizException(ErrorCode errorCode, String msgOverride, Throwable cause) {
        this(errorCode, msgOverride, null, cause);
    }

    public BizException(ErrorCode errorCode, String msgOverride, Object payload, Throwable cause) {
        super(msgOverride, cause);
        this.errorCode = errorCode;
        this.payload = payload;
    }

    public ErrorCode getErrorCode() {
        return errorCode;
    }

    public Object getPayload() {
        return payload;
    }

    public static BizException of(ErrorCode errorCode) {
        return new BizException(errorCode);
    }

    /** 参数校验快速失败 */
    public static BizException paramInvalid(String msg) {
        return new BizException(ErrorCode.PARAM_INVALID, msg);
    }

    /** 带结构化数据失败，如 {@code 1009} + {@code {"words":["代写论文"]}} */
    public static BizException withPayload(ErrorCode errorCode, String msg, Object payload) {
        return new BizException(errorCode, msg, payload, null);
    }
}
