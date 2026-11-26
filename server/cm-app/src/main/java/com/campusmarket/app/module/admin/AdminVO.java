package com.campusmarket.app.module.admin;

import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 管理端响应体（AD01~AD03、AD37~AD41）。
 */
public final class AdminVO {

    private AdminVO() {
    }

    // ---------------------------------------------------------------- AD01 登录 / AD03 我

    /**
     * @param menus 导航菜单（按角色映射）
     */
    public record LoginResult(String token, long expiresIn, AdminInfo admin) {
    }

    /**
     * @param schoolId 数据范围学校；null=全平台
     * @param perms    权限码集合（含 "*" 视为全权）
     */
    public record AdminInfo(String id, String username, String realName, String roleCode,
                            String schoolId, Set<String> perms) {
    }

    public record MenuItem(String key, String name, String path) {
    }

    /** AD03：我的信息 + 菜单 */
    public record MeResult(AdminInfo admin, List<MenuItem> menus) {
    }

    // ---------------------------------------------------------------- AD36 操作日志

    public record LogItem(String id, String adminId, String action, String targetType,
                          String targetId, String beforeJson, String afterJson,
                          String ip, String createdAt) {
    }

    public record LogPage(int total, List<LogItem> list, int page, int pageSize) {
    }

    // ---------------------------------------------------------------- AD37 管理员列表

    public record AdminItem(String id, String username, String realName, String roleId,
                            String roleName, String schoolId, String schoolName,
                            int status, String lastLoginTime, String createdAt) {
    }

    public record AdminPage(int total, List<AdminItem> list, int page, int pageSize) {
    }

    // ---------------------------------------------------------------- AD40/AD41 角色

    /**
     * @param permJson 原始 JSON 数组字符串（前端直接解析编辑）
     */
    public record RoleItem(String id, String code, String name, String permJson, int status) {
    }

    // ---------------------------------------------------------------- AD04 学校列表

    public record SchoolPage(int total, List<Map<String, Object>> list, int page, int pageSize) {
    }
}
