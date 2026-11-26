package com.campusmarket.app.module.admin;

import com.campusmarket.app.web.admin.AdminContext;
import com.campusmarket.common.api.ErrorCode;
import com.campusmarket.common.exception.BizException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 管理端基础管理：操作日志检索、管理员管理、角色权限（AD36~AD41）。
 */
@Service
public class AdminManageService {

    private final AdminMapper adminMapper;
    private final RoleMapper roleMapper;
    private final AdminLogMapper adminLogMapper;
    private final AdminService adminService;
    private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder();

    public AdminManageService(AdminMapper adminMapper, RoleMapper roleMapper,
                              AdminLogMapper adminLogMapper, AdminService adminService) {
        this.adminMapper = adminMapper;
        this.roleMapper = roleMapper;
        this.adminLogMapper = adminLogMapper;
        this.adminService = adminService;
    }

    // ---------------------------------------------------------------- AD36 日志

    public AdminVO.LogPage logs(Integer adminId, String action, String targetType,
                                LocalDate beginDate, LocalDate endDate, int page, int pageSize) {
        int p = Math.max(1, page);
        int size = Math.min(Math.max(pageSize, 1), 100);
        LocalDateTime begin = beginDate == null ? null : beginDate.atStartOfDay();
        LocalDateTime end = endDate == null ? null : endDate.plusDays(1).atStartOfDay();
        int total = adminLogMapper.countPage(adminId, action, targetType, begin, end);
        List<AdminLogRow> rows = adminLogMapper.selectPage(adminId, action, targetType, begin, end,
                size, (p - 1) * size);
        List<AdminVO.LogItem> items = new ArrayList<>(rows.size());
        for (AdminLogRow r : rows) {
            items.add(new AdminVO.LogItem(String.valueOf(r.getId()), String.valueOf(r.getAdminId()),
                    r.getAction(), r.getTargetType(),
                    r.getTargetId() == null ? null : String.valueOf(r.getTargetId()),
                    r.getBeforeJson(), r.getAfterJson(), r.getIp(),
                    r.getCreateTime() == null ? null : r.getCreateTime().toString()));
        }
        return new AdminVO.LogPage(total, items, p, size);
    }

    // ---------------------------------------------------------------- AD37~AD39 管理员

    public AdminVO.AdminPage admins(int page, int pageSize) {
        int p = Math.max(1, page);
        int size = Math.min(Math.max(pageSize, 1), 100);
        int total = adminMapper.countAll();
        List<AdminRow> rows = adminMapper.selectPage(size, (p - 1) * size);
        List<AdminVO.AdminItem> items = new ArrayList<>(rows.size());
        for (AdminRow r : rows) {
            items.add(new AdminVO.AdminItem(String.valueOf(r.getId()), r.getUsername(), r.getRealName(),
                    String.valueOf(r.getRoleId()), r.getRoleName(),
                    r.getSchoolId() == null ? null : String.valueOf(r.getSchoolId()),
                    r.getSchoolName(), r.getStatus() == null ? 0 : r.getStatus(),
                    r.getLastLoginTime() == null ? null : r.getLastLoginTime().toString(),
                    r.getCreateTime() == null ? null : r.getCreateTime().toString()));
        }
        return new AdminVO.AdminPage(total, items, p, size);
    }

    public AdminVO.AdminItem createAdmin(AdminContext operator, String username, String password,
                                         String realName, Integer roleId, Integer schoolId,
                                         String ip, String ua) {
        // 数据范围收窄：校级管理员不能建全平台账号，也不能把别人提到比自己高的范围
        if (!operator.isAllScope()) {
            throw new BizException(ErrorCode.ADMIN_FORBIDDEN, "仅全平台管理员可管理账号");
        }
        if (password == null || password.length() < 8) {
            throw BizException.paramInvalid("密码至少 8 位");
        }
        if (roleMapper.selectById(roleId) == null) {
            throw BizException.paramInvalid("角色不存在");
        }
        Admin admin = new Admin();
        admin.setUsername(username);
        admin.setPassword(encoder.encode(password));
        admin.setRealName(realName);
        admin.setRoleId(roleId);
        admin.setSchoolId(schoolId);
        try {
            adminMapper.insert(admin);
        } catch (org.springframework.dao.DuplicateKeyException e) {
            throw BizException.paramInvalid("登录名已存在");
        }
        adminService.log(operator, "CREATE_ADMIN", "ADMIN", (long) admin.getId(), null,
                Map.of("username", username, "roleId", roleId), ip, ua);
        return new AdminVO.AdminItem(String.valueOf(admin.getId()), username, realName,
                String.valueOf(roleId), null,
                schoolId == null ? null : String.valueOf(schoolId), null, 0, null, null);
    }

    public void updateAdmin(AdminContext operator, Integer id, String realName, Integer roleId,
                            Integer schoolId, Integer status, String ip, String ua) {
        if (!operator.isAllScope()) {
            throw new BizException(ErrorCode.ADMIN_FORBIDDEN, "仅全平台管理员可管理账号");
        }
        AdminWithRole before = adminMapper.selectById(id);
        if (before == null) {
            throw new BizException(ErrorCode.NOT_FOUND);
        }
        if (id.equals(operator.adminId()) && status != null && status != 0) {
            throw BizException.paramInvalid("不能停用自己的账号");
        }
        // 不能变更自己的角色：AdminContext 只带 roleCode 不带 roleId，
        // 与库里的当前角色（before.roleId）对比——传了不同的 roleId 就是「变更角色」，
        // 直接拒绝。否则最后一个超管把自己降级后没人能再改回来。
        if (id.equals(operator.adminId()) && roleId != null && !roleId.equals(before.getRoleId())) {
            throw BizException.paramInvalid("不能变更自己的角色");
        }
        adminMapper.update(id, realName, roleId, schoolId, status);
        adminService.log(operator, "UPDATE_ADMIN", "ADMIN", (long) id,
                Map.of("realName", nullToEmpty(before.getRealName()), "roleId", String.valueOf(before.getRoleId()),
                        "status", String.valueOf(before.getStatus())),
                Map.of("realName", nullToEmpty(realName), "roleId", String.valueOf(roleId),
                        "status", String.valueOf(status)),
                ip, ua);
    }

    // ---------------------------------------------------------------- AD40/AD41 角色

    public List<AdminVO.RoleItem> roles() {
        return roleMapper.selectAll().stream()
                .map(r -> new AdminVO.RoleItem(String.valueOf(r.getId()), r.getCode(), r.getName(),
                        r.getPermJson(), r.getStatus() == null ? 0 : r.getStatus()))
                .toList();
    }

    public AdminVO.RoleItem updateRole(AdminContext operator, Integer id, String permJson, String ip, String ua) {
        RoleRow before = roleMapper.selectById(id);
        if (before == null) {
            throw new BizException(ErrorCode.NOT_FOUND);
        }
        // 先校验是合法 JSON 数组再入库，防止存进去一个坏值让全部管理端 403
        Set<String> parsed = adminService.parsePerms(permJson);
        if (parsed.isEmpty() && !permJson.contains("*")) {
            // 允许清空（显式收回全部权限），但必须是合法数组
            try {
                new com.fasterxml.jackson.databind.ObjectMapper().readTree(permJson);
            } catch (Exception e) {
                throw BizException.paramInvalid("permJson 必须是 JSON 数组");
            }
        }
        roleMapper.updatePermJson(id, permJson);
        adminService.log(operator, "UPDATE_ROLE", "ROLE", (long) id, before.getPermJson(), permJson, ip, ua);
        return new AdminVO.RoleItem(String.valueOf(id), before.getCode(), before.getName(),
                permJson, before.getStatus() == null ? 0 : before.getStatus());
    }

    private static String nullToEmpty(String v) {
        return v == null ? "" : v;
    }
}
