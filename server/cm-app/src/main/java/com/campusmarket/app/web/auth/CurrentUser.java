package com.campusmarket.app.web.auth;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 注入当前登录身份。
 *
 * <pre>
 * &#64;GetMapping("/me")
 * public Result&lt;UserVO&gt; me(&#64;CurrentUser AuthPrincipal me) { ... }
 * </pre>
 *
 * <p>只能标在 {@link AuthPrincipal} 类型的参数上；该参数所在接口若未标
 * {@link PublicApi}，则必然经过鉴权，因此注入的一定是有效身份（不会是 null）。
 */
@Documented
@Target(ElementType.PARAMETER)
@Retention(RetentionPolicy.RUNTIME)
public @interface CurrentUser {

    /**
     * 是否必须已登录。
     *
     * <p>默认 {@code true}：受保护接口取不到身份就是 401。
     * 免鉴权接口（如 {@code GET /categories}，要按 schoolId 统计在售数）用
     * {@code @CurrentUser(required = false)}，未登录时注入 {@code null}，
     * 由 Controller 决定「匿名怎么处理」。
     */
    boolean required() default true;
}
