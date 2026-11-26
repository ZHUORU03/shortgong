package com.campusmarket.app.module.system.config;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;

@Mapper
public interface ConfigMapper {

    @Select("SELECT config_key, config_value, value_type, remark FROM ct_config")
    List<SysConfig> selectAll();

    @Select("SELECT config_key, config_value, value_type, remark FROM ct_config WHERE config_key = #{key} LIMIT 1")
    SysConfig selectByKey(@Param("key") String key);

    /**
     * 后台改配置。**只能 UPDATE 已存在的键**，不提供 INSERT——
     * 新增键必须走 sql/migrate/ 脚本，否则代码里读不到的键会被当成"配了但没生效"。
     */
    @Update("UPDATE ct_config SET config_value = #{value}, update_by = #{operator} WHERE config_key = #{key}")
    int updateValue(@Param("key") String key, @Param("value") String value, @Param("operator") String operator);
}
