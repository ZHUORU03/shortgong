package com.campusmarket.app.web.auth;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 免鉴权白名单。
 *
 * <p><b>默认是需要登录的</b>（fail-closed）：漏标一个接口的后果是「用户被多要求一次登录」，
 * 而漏掉鉴权的后果是「任何人能读别人的订单」。所以新增接口不标这个注解就是安全的。
 *
 * <p>与接口说明书 §1.3 的白名单严格一致：
 * {@code POST /auth/login}、{@code GET /schools*}、{@code GET /categories}、
 * {@code GET /configs/public}、三个微信回调。
 *
 * <p>标了它也不妨碍读取身份——带了合法 token 一样能拿到 {@code @CurrentUser}
 * （分类列表要按用户的 schoolId 统计在售数，就是这个场景）。
 */
@Documented
@Target({ElementType.METHOD, ElementType.TYPE})
@Retention(RetentionPolicy.RUNTIME)
public @interface PublicApi {
}
