package com.campusmarket.app.module.system.category;

/**
 * 分类在售数聚合行（直接映射 {@code SELECT category_id, COUNT(*)}）。
 *
 * <p>用可写 POJO 而不是 record：MyBatis 对 record 的构造器映射要求参数名与列名严格对应，
 * 别名大小写在不同版本下表现不稳，POJO + setter 更省心。
 */
public class CategoryCount {

    private Integer categoryId;
    private Long cnt;

    public Integer getCategoryId() {
        return categoryId;
    }

    public void setCategoryId(Integer categoryId) {
        this.categoryId = categoryId;
    }

    public Long getCnt() {
        return cnt;
    }

    public void setCnt(Long cnt) {
        this.cnt = cnt;
    }
}
