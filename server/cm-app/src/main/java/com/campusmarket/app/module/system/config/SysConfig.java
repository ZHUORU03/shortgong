package com.campusmarket.app.module.system.config;

/**
 * ct_config 行映射（可变 POJO）。
 *
 * <p>**这里刻意不用 record**：MyBatis 对 record 的构造器自动映射依赖
 * {@code argNameBasedConstructorAutoMapping} + 编译期 {@code -parameters}，
 * 一旦哪次构建丢了参数名，映射会静默变成全 null，而且只在运行时暴露。
 * DB 行用带 setter 的 POJO 最稳；对外 DTO 才用 record。
 */
public class SysConfig {

    private String configKey;
    private String configValue;
    private String valueType;
    private String remark;

    public String getConfigKey() {
        return configKey;
    }

    public void setConfigKey(String configKey) {
        this.configKey = configKey;
    }

    public String getConfigValue() {
        return configValue;
    }

    public void setConfigValue(String configValue) {
        this.configValue = configValue;
    }

    public String getValueType() {
        return valueType;
    }

    public void setValueType(String valueType) {
        this.valueType = valueType;
    }

    public String getRemark() {
        return remark;
    }

    public void setRemark(String remark) {
        this.remark = remark;
    }
}
