package com.campusmarket.app.module.admin;

/**
 * 角色行（AD40）。
 */
public class RoleRow {

    private Integer id;
    private String code;
    private String name;
    private String permJson;
    private Integer status;

    public Integer getId() {
        return id;
    }

    public void setId(Integer id) {
        this.id = id;
    }

    public String getCode() {
        return code;
    }

    public void setCode(String code) {
        this.code = code;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getPermJson() {
        return permJson;
    }

    public void setPermJson(String permJson) {
        this.permJson = permJson;
    }

    public Integer getStatus() {
        return status;
    }

    public void setStatus(Integer status) {
        this.status = status;
    }
}
