package com.campusmarket.app.web.admin;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 管理端接口标记。拦截器校验三件事：
 * <ol>
 *   <li>token 的 {@code scope=admin}（用户 token 打管理接口一律 401）</li>
 *   <li>管理员存在且启用（停用账号即使 token 未过期也立即失效）</li>
 *   <li>若同时标了 {@link RequirePerm}，校验权限码（角色 {@code perm_json} 含 {@code *} 或精确匹配）</li>
 * </ol>
 *
 * <p>放在 {@code POST /admin/login} 上没意义（登录前没有身份）——登录接口自己标 {@code @PublicApi}。
 */
@Target({ElementType.METHOD, ElementType.TYPE})
@Retention(RetentionPolicy.RUNTIME)
public @interface AdminOnly {
}
