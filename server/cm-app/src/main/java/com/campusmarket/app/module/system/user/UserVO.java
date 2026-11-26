package com.campusmarket.app.module.system.user;

import com.campusmarket.app.module.system.school.SchoolVO;

import java.time.LocalDateTime;

/**
 * 用户相关 VO。
 *
 * <p><b>登录响应用户</b>与<b>我的页用户</b>是两个不同结构，刻意不合并：
 * 登录时还没有 {@code soldCount}、也不该返回 {@code createdAt}（新用户根本是刚建的），
 * 而契约明确「未列出的字段一律不返回」。
 */
public final class UserVO {

    private UserVO() {
    }

    /**
     * 登录响应里的 user（API-A01）。
     *
     * @param schoolId   未选校为 null，此时 {@code needSchool=true}
     * @param schoolName 冗余给前端直接显示，省一次学校详情请求
     */
    public record LoginUser(Long id, String nickname, String avatar, boolean hasPhone,
                            Integer schoolId, String schoolName) {
    }

    /**
     * 当前用户详情（API-A03）。
     *
     * <p>{@code id} 用 {@code Long} → 序列化成字符串（BIGINT 主键，JS 精度不足）；
     * {@code soldCount} 用 {@code int} → 序列化成数字。
     */
    public record Profile(Long id, String nickname, String avatar, String phoneTail,
                          SchoolVO.Brief school, boolean hasPhone,
                          LocalDateTime createdAt, int soldCount) {
    }

    /**
     * 登录结果（API-A01）。
     *
     * @param expiresIn 秒；契约固定 {@code 604800}（7 天）。用 int 保证序列化成数字而不是字符串
     */
    public record LoginResult(String token, int expiresIn, LoginUser user, boolean needSchool) {
    }

    /** 切校结果（API-A05） */
    public record SwitchSchoolResult(String token, SchoolVO.Brief school,
                                     boolean hasActiveOrder, String tip) {
    }

    /** 同意协议结果（API-A09） */
    public record AgreementResult(String agreementVersion, LocalDateTime agreedAt) {
    }

    /**
     * 手机号绑定结果。
     * @param phoneTail 手机号后 4 位（脱敏展示，绝不返明文）
     * @param newlyBound 是否本次新绑定（false = 之前已绑过，幂等重入）
     */
    public record PhoneBindResult(String phoneTail, boolean newlyBound) {
    }

    /**
     * 我的主页四格数据（P16 overview）。
     * onSale=在售商品数，bought=买入单数，sold=卖出单数，favorites=收藏数。
     * 计数字段用 int（Jackson 全局 Long→String，计数必须保持数字）。
     */
    public record Overview(int onSaleCount, int boughtCount, int soldCount, int favoriteCount) {
    }
}
