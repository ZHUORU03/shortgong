package com.campusmarket.app.module.admin;

/**
 * 分类管理行（AD08）。
 */
public class CategoryRow {

    private Integer id;
    private Integer parentId;
    private String name;
    private String icon;
    private Integer sort;
    private Integer status;
    private int onSaleCount;

    public Integer getId() {
        return id;
    }

    public void setId(Integer id) {
        this.id = id;
    }

    public Integer getParentId() {
        return parentId;
    }

    public void setParentId(Integer parentId) {
        this.parentId = parentId;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getIcon() {
        return icon;
    }

    public void setIcon(String icon) {
        this.icon = icon;
    }

    public Integer getSort() {
        return sort;
    }

    public void setSort(Integer sort) {
        this.sort = sort;
    }

    public Integer getStatus() {
        return status;
    }

    public void setStatus(Integer status) {
        this.status = status;
    }

    public int getOnSaleCount() {
        return onSaleCount;
    }

    public void setOnSaleCount(int onSaleCount) {
        this.onSaleCount = onSaleCount;
    }
}
