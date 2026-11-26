package com.campusmarket.app.module.message;

/**
 * 各类型未读数行（M02 byType 分组结果）。
 */
public class UnreadByTypeRow {

    private Integer type;
    private Integer cnt;

    public Integer getType() {
        return type;
    }

    public void setType(Integer type) {
        this.type = type;
    }

    public Integer getCnt() {
        return cnt;
    }

    public void setCnt(Integer cnt) {
        this.cnt = cnt;
    }
}
