package com.campusmarket.app.web.auth;

/**
 * 已解析的登录身份。<b>数据边界的唯一来源</b>（接口说明书 §1.3）。
 *
 * <p>纪律：任何接口都不得接受前端传 {@code schoolId} 作为数据范围，只能用这里的 {@link #schoolId}。
 * 跨校浏览的唯一合法路径是「切校 → 换 token」。
 *
 * @param uid      用户 ID（{@code ct_user.id}）
 * @param schoolId 当前学校；<b>未选校为 null</b>。未选校的 token 仍然合法——
 *                 否则 {@code PUT /user/school} 自己就无法鉴权
 * @param jti      token 唯一 ID，退出登录时写 Redis 黑名单用
 */
public record AuthPrincipal(Long uid, Integer schoolId, String jti, long expEpochSecond, String scope) {

    /** 用户端 scope */
    public boolean isUser() {
        return JwtUtil.SCOPE_USER.equals(scope);
    }

    /** 管理端 scope */
    public boolean isAdmin() {
        return JwtUtil.SCOPE_ADMIN.equals(scope);
    }

    /** 未选校时抛 {@code 1007}，前端据此跳选校页 */
    public boolean hasSchool() {
        return schoolId != null && schoolId > 0;
    }

    /** 剩余有效期（秒），退出登录写黑名单时作为 TTL，过期即自然淘汰 */
    public long remainingSeconds() {
        return Math.max(0L, expEpochSecond - System.currentTimeMillis() / 1000L);
    }
}
