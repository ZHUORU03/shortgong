package com.campusmarket.app.module.admin;

/**
 * 管理员 + 角色信息（鉴权热路径一次取完）。
 *
 * <p>{@code permJson} 是 {@code ct_role.perm_json} 的原始 JSON 字符串
 * （如 {@code ["*"]} 或 {@code ["dashboard:view","product:*"]}），由 Service 解析。
 */
public class AdminWithRole {

    private Integer id;
    private String username;
    private String password;
    private String realName;
    private Integer roleId;
    private Integer schoolId;
    private Integer status;
    private String roleCode;
    private String permJson;

    public Integer getId() {
        return id;
    }

    public void setId(Integer id) {
        this.id = id;
    }

    public String getUsername() {
        return username;
    }

    public void setUsername(String username) {
        this.username = username;
    }

    public String getPassword() {
        return password;
    }

    public void setPassword(String password) {
        this.password = password;
    }

    public String getRealName() {
        return realName;
    }

    public void setRealName(String realName) {
        this.realName = realName;
    }

    public Integer getRoleId() {
        return roleId;
    }

    public void setRoleId(Integer roleId) {
        this.roleId = roleId;
    }

    public Integer getSchoolId() {
        return schoolId;
    }

    public void setSchoolId(Integer schoolId) {
        this.schoolId = schoolId;
    }

    public Integer getStatus() {
        return status;
    }

    public void setStatus(Integer status) {
        this.status = status;
    }

    public String getRoleCode() {
        return roleCode;
    }

    public void setRoleCode(String roleCode) {
        this.roleCode = roleCode;
    }

    public String getPermJson() {
        return permJson;
    }

    public void setPermJson(String permJson) {
        this.permJson = permJson;
    }
}
