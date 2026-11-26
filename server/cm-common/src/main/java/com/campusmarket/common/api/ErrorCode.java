package com.campusmarket.common.api;

/**
 * 业务错误码。**与 document/api/06_接口设计说明书 §1.4 的表格逐条对应**，新增必须两边同时登记。
 *
 * <pre>
 * 0      成功
 * 1xxx   通用 / 鉴权 / 学校
 * 2xxx   内容域（商品、分类、上传）
 * 3xxx   交易域（订单、支付、退款、结算）
 * 4xxx   求购
 * 5xxx   消息与订阅
 * 6xxx   AI
 * 9xxx   后台
 * </pre>
 *
 * <p>纪律：同一 code 的含义全局唯一，不复用、不改义。{@code code} 一旦上线就是外部契约，
 * 前端可能已经按它写了分支逻辑。
 */
public enum ErrorCode {

    SUCCESS(0, "ok"),

    // ---------------- 1xxx 通用 ----------------
    PARAM_INVALID(1001, "参数有误，请检查后重试"),
    UNAUTHORIZED(1002, "登录已失效，请重新进入"),
    FORBIDDEN(1003, "无权进行该操作"),
    NOT_FOUND(1004, "内容不存在或已删除"),
    RATE_LIMITED(1005, "操作太快了，请稍后再试"),
    SERVER_ERROR(1006, "系统繁忙，请稍后再试"),
    SCHOOL_NOT_SELECTED(1007, "请先选择学校"),
    SCHOOL_MISMATCH(1008, "该商品属于其他学校"),
    CONTENT_REJECTED(1009, "内容包含违规词"),
    /** 仅内部日志标记，不返回给用户 */
    IDEMPOTENT_REPLAY(1010, "已处理，请勿重复提交"),

    // ---------------- 11xx 账号 ----------------
    LOGIN_CODE_INVALID(1101, "登录失败，请重新进入小程序"),
    USER_BANNED(1102, "账号已被限制使用"),
    PHONE_ALREADY_BOUND(1103, "该手机号已绑定其他账号"),
    /** v1.3 真用户门槛：微信登录但未完成手机号授权时，写操作（发布/下单）被拒绝 */
    PHONE_REQUIRED(1108, "请先完成手机号授权"),
    PHONE_DECRYPT_FAILED(1104, "手机号获取失败，请重试"),
    ACCOUNT_HAS_ACTIVE_ORDER(1105, "有进行中的订单，暂不能注销"),
    ACCOUNT_HAS_PENDING_SETTLE(1106, "有未到账的收入，暂不能注销"),
    AGREEMENT_NOT_ACCEPTED(1107, "请先阅读并同意用户协议"),

    // ---------------- 12xx 学校 ----------------
    SCHOOL_DISABLED(1201, "该学校暂未开放"),

    // ---------------- 2xxx 内容域 ----------------
    PRODUCT_NOT_FOUND(2001, "商品不存在或已下架"),
    PRODUCT_NOT_ON_SALE(2002, "商品已下架或已售出"),
    PRODUCT_OWN(2003, "不能购买自己发布的商品"),
    PRODUCT_PRICE_CHANGED(2004, "价格已更新，请确认后重新提交"),
    PRODUCT_PRICE_TOO_LOW(2005, "售价不能低于最低可售价"),
    PRODUCT_EDIT_FORBIDDEN(2006, "当前状态不支持编辑"),
    PRODUCT_DELETE_FORBIDDEN(2007, "有进行中的订单，不能删除"),
    PRODUCT_IMAGE_INVALID(2008, "请上传 1-9 张图片"),

    CATEGORY_NOT_FOUND(2011, "分类不存在或已停用"),

    FILE_TOO_LARGE(2101, "图片不能超过 5MB"),
    FILE_TYPE_UNSUPPORTED(2102, "仅支持 jpg/png/webp"),
    UPLOAD_FAILED(2103, "图片上传失败，请重试"),

    // ---------------- 3xxx 交易域 ----------------
    ORDER_NOT_FOUND(3001, "订单不存在"),
    ORDER_STATUS_ILLEGAL(3002, "订单状态已变化，请刷新"),
    ORDER_PAY_EXPIRED(3003, "订单已超时关闭"),
    ORDER_CONFLICT(3004, "该商品已被他人抢先下单"),
    ORDER_LOCK_BUSY(3005, "下单人数较多，请稍后重试"),
    ORDER_NOT_PARTICIPANT(3006, "你不是该订单的参与方"),
    ORDER_PROOF_INVALID(3007, "请上传 1-3 张交付凭证"),
    ORDER_CONTACT_LOCKED(3008, "支付后才能查看对方联系方式"),

    PREPAY_FAILED(3101, "唤起支付失败，请重试"),
    PAY_AMOUNT_MISMATCH(3102, "支付金额校验失败"),
    /** 回调验签失败，不回给用户 */
    PAY_NOTIFY_INVALID(3103, "支付回调校验失败"),
    PAY_CLOSED(3104, "订单已关闭"),

    REFUND_ALREADY_EXISTS(3201, "已有一笔退款处理中"),
    REFUND_STATUS_ILLEGAL(3202, "退款单状态已变化，请刷新"),
    REFUND_NOT_ALLOWED(3203, "当前订单状态不支持退款"),
    REFUND_WX_FAILED(3204, "退款发起失败，已转人工处理"),
    REFUND_SELLER_ONLY(3205, "仅卖家可处理该退款"),

    SETTLE_AMOUNT_TOO_LOW(3301, "结算金额过低，暂无法转账"),
    SETTLE_NOT_ARRIVED(3302, "尚未到账，请稍后刷新"),
    /**
     * 转账发起失败。**不返回给用户看**：确认收货已经成功，结算失败只是「钱晚点到」，
     * 弹错误框会让买家以为自己的操作失败了。文案用于后台与日志，前端只显示「结算处理中」。
     */
    SETTLE_TRANSFER_FAILED(3303, "结算转账失败，已转人工处理"),

    /** 免确认收款授权：发起失败（缺 openid、商户未开通、微信侧报错） */
    TRANSFER_AUTH_FAILED(3401, "收款授权发起失败，请重试"),
    /** 未完成收款授权：发布闲置/结算前被拦截，前端应拉起 wx.requestMerchantTransfer */
    TRANSFER_AUTH_REQUIRED(3402, "请先完成收款授权"),
    TRANSFER_AUTH_QUERY_FAILED(3403, "收款授权状态查询失败，请稍后重试"),

    // ---------------- 4xxx 求购 ----------------
    WANTED_NOT_FOUND(4001, "求购不存在"),
    WANTED_EXPIRED(4002, "该求购已失效"),
    WANTED_CONTACT_LIMIT(4003, "今日查看联系方式次数已用完"),
    WANTED_STATUS_ILLEGAL(4004, "当前状态不支持该操作"),
    WANTED_BUDGET_INVALID(4005, "预算区间填写有误"),

    // ---------------- 5xxx 消息与订阅 ----------------
    MESSAGE_NOT_FOUND(5001, "消息不存在"),
    SUBSCRIPTION_LIMIT(5002, "订阅数量已达上限"),
    SUBSCRIPTION_DUPLICATE(5003, "已订阅该条件"),
    /** 内部状态，不弹窗 */
    WX_QUOTA_EMPTY(5004, "订阅额度不足"),

    // ---------------- 6xxx AI ----------------
    AI_DISABLED(6001, "智能填写暂不可用"),
    AI_DAILY_LIMIT(6002, "今日智能填写次数已用完"),
    AI_IMAGE_REQUIRED(6003, "请先上传一张商品图"),

    // ---------------- 9xxx 后台 ----------------
    ADMIN_LOGIN_FAILED(9001, "账号或密码错误"),
    ADMIN_LOCKED(9002, "密码错误次数过多，请 15 分钟后再试"),
    ADMIN_FORBIDDEN(9003, "无该功能权限"),
    CONFIG_KEY_NOT_FOUND(9004, "参数不存在");

    private final int code;
    private final String msg;

    ErrorCode(int code, String msg) {
        this.code = code;
        this.msg = msg;
    }

    public int getCode() {
        return code;
    }

    public String getMsg() {
        return msg;
    }
}
