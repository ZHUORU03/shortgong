package com.campusmarket.app.web.admin;

import java.util.Set;

/**
 * 管理端请求上下文（request attribute）。由 {@code AuthInterceptor} 在校验通过后写入。
 *
 * @param adminId      管理员 ID（{@code ct_admin.id}）
 * @param username     登录名
 * @param realName     姓名
 * @param roleCode     角色编码
 * @param dataSchoolId 数据范围：NULL 表示全平台；非 NULL 时所有查询必须带此学校过滤（Mapper 层拼）
 * @param perms        权限码集合（含 {@code *} 视为全权）
 */
public record AdminContext(Integer adminId, String username, String realName,
                           String roleCode, Integer dataSchoolId, Set<String> perms) {

    public static final String ATTR = "cm.admin.context";

    /** 是否全平台数据范围（超级管理员） */
    public boolean isAllScope() {
        return dataSchoolId == null;
    }

    /** 是否拥有某权限码（{@code *} 全权；前缀通配如 {@code product:*} 按前缀匹配） */
    public boolean hasPerm(String required) {
        if (perms.contains("*")) {
            return true;
        }
        if (perms.contains(required)) {
            return true;
        }
        // 前缀通配：角色有 product:* 则拥有 product:approve
        int star = required.indexOf(':');
        if (star > 0) {
            return perms.contains(required.substring(0, star + 1) + "*");
        }
        return false;
    }
}
