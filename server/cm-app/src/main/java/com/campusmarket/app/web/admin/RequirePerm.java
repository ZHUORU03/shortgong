package com.campusmarket.app.web.admin;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 管理端权限码要求。与 {@link AdminOnly} 连用（单独使用不生效）。
 *
 * <p>权限码来自角色的 {@code perm_json} 数组，如 {@code product:approve}、{@code settlement:*}。
 * 角色含 {@code "*"}（超级管理员）视为拥有一切权限。一个注解只写一个权限码；
 * 需要多选一的场景拆成两个接口。
 */
@Target({ElementType.METHOD, ElementType.TYPE})
@Retention(RetentionPolicy.RUNTIME)
public @interface RequirePerm {

    /** 权限码，如 {@code product:approve} */
    String value();
}
