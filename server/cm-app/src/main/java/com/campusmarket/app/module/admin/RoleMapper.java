package com.campusmarket.app.module.admin;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;

/**
 * 角色读写（AD40/AD41）。
 */
@Mapper
public interface RoleMapper {

    @Select("SELECT id, code, name, perm_json, status FROM ct_role WHERE id = #{id}")
    RoleRow selectById(@Param("id") Integer id);

    @Select("SELECT id, code, name, perm_json, status FROM ct_role ORDER BY id")
    List<RoleRow> selectAll();

    @Select("""
            SELECT perm_json FROM ct_role WHERE id = #{id} LIMIT 1
            """)
    String selectPermJson(@Param("id") Integer id);

    /** 整组替换权限码（AD41）。只改 perm_json，不动 code/name/status */
    @Update("UPDATE ct_role SET perm_json = #{permJson, javaType=String, jdbcType=OTHER} WHERE id = #{id}")
    int updatePermJson(@Param("id") Integer id, @Param("permJson") String permJson);
}
