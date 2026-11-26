package com.campusmarket.app.module.system.school;

/**
 * 学校（{@code ct_school}）。隔离根：商品、订单、列表都以 {@code school_id} 为数据边界。
 *
 * <p>字段全部可见性为包内 —— 它只在 service 层与 Mapper 之间流转，不直接出接口
 * （出接口一律用 VO，避免把 {@code status}、{@code sort} 这类内部字段透给客户端）。
 */
public class School {

    private Integer id;
    private String name;
    private String shortName;
    private String province;
    private String city;
    /** 拼音串，用于字母索引与搜索 */
    private String pinyin;
    private Integer sort;
    /** 0 否 1 是 */
    private Integer isHot;
    /** 0 正常 1 停用 */
    private Integer status;

    public Integer getId() {
        return id;
    }

    public void setId(Integer id) {
        this.id = id;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getShortName() {
        return shortName;
    }

    public void setShortName(String shortName) {
        this.shortName = shortName;
    }

    public String getProvince() {
        return province;
    }

    public void setProvince(String province) {
        this.province = province;
    }

    public String getCity() {
        return city;
    }

    public void setCity(String city) {
        this.city = city;
    }

    public String getPinyin() {
        return pinyin;
    }

    public void setPinyin(String pinyin) {
        this.pinyin = pinyin;
    }

    public Integer getSort() {
        return sort;
    }

    public void setSort(Integer sort) {
        this.sort = sort;
    }

    public Integer getIsHot() {
        return isHot;
    }

    public void setIsHot(Integer isHot) {
        this.isHot = isHot;
    }

    public Integer getStatus() {
        return status;
    }

    public void setStatus(Integer status) {
        this.status = status;
    }
}
