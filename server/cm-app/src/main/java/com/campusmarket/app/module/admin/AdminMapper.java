package com.campusmarket.app.module.admin;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 管理员与角色读写。
 *
 * <p>登录失败次数不在这里（在 Redis，{@code AdminService} 用 {@code mk:admin:fail:{username}}）。
 * 权限码存 {@code ct_role.perm_json}（JSON 数组字符串，如 {@code ["*"]}），
 * 读取后由 {@code AdminService} 解析成 {@code Set<String>}。
 */
@Mapper
public interface AdminMapper {

    String ADMIN_COLUMNS = """
            id, username, password, real_name, role_id, school_id, status,
            last_login_time, last_login_ip, create_time, update_time
            """;

    /** 管理员 + 角色码 + 权限 JSON 一次取完（鉴权热路径，避免两次查询） */
    @Select("""
            SELECT a.id, a.username, a.password, a.real_name, a.role_id, a.school_id, a.status,
                   r.code AS role_code, r.perm_json AS perm_json
            FROM ct_admin a
            JOIN ct_role r ON r.id = a.role_id
            WHERE a.username = #{username}
            LIMIT 1
            """)
    AdminWithRole selectByUsername(@Param("username") String username);

    /** 按主键取（鉴权拦截器用：token 合法但账号可能已被停用） */
    @Select("""
            SELECT a.id, a.username, a.password, a.real_name, a.role_id, a.school_id, a.status,
                   r.code AS role_code, r.perm_json AS perm_json
            FROM ct_admin a
            JOIN ct_role r ON r.id = a.role_id
            WHERE a.id = #{id}
            LIMIT 1
            """)
    AdminWithRole selectById(@Param("id") Integer id);

    @Select("SELECT " + ADMIN_COLUMNS + " FROM ct_admin WHERE id = #{id}")
    Admin selectRawById(@Param("id") Integer id);

    @Update("""
            UPDATE ct_admin SET last_login_time = NOW(), last_login_ip = #{ip}
            WHERE id = #{id}
            """)
    int touchLogin(@Param("id") Integer id, @Param("ip") String ip);

    @Update("UPDATE ct_admin SET password = #{password} WHERE id = #{id}")
    int updatePassword(@Param("id") Integer id, @Param("password") String password);

    // ---------------------------------------------------------------- AD37~AD39 管理员管理

    @Select("""
            SELECT a.id, a.username, a.real_name, a.role_id, a.school_id, a.status,
                   a.last_login_time, a.create_time,
                   r.name AS role_name, s.name AS school_name
            FROM ct_admin a
            JOIN ct_role r ON r.id = a.role_id
            LEFT JOIN ct_school s ON s.id = a.school_id
            ORDER BY a.id
            LIMIT #{fetch} OFFSET #{offset}
            """)
    List<AdminRow> selectPage(@Param("fetch") int fetch, @Param("offset") int offset);

    @Select("SELECT COUNT(*) FROM ct_admin")
    int countAll();

    @Insert("""
            INSERT INTO ct_admin (username, password, real_name, role_id, school_id, status)
            VALUES (#{username}, #{password}, #{realName}, #{roleId}, #{schoolId}, 0)
            """)
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insert(Admin admin);

    @Update("""
            <script>
            UPDATE ct_admin
            <set>
              <if test="realName != null"> real_name = #{realName}, </if>
              <if test="roleId != null"> role_id = #{roleId}, </if>
              <if test="schoolId != null"> school_id = #{schoolId}, </if>
              <if test="status != null"> status = #{status}, </if>
              update_time = NOW()
            </set>
            WHERE id = #{id}
            </script>
            """)
    int update(@Param("id") Integer id, @Param("realName") String realName,
               @Param("roleId") Integer roleId, @Param("schoolId") Integer schoolId,
               @Param("status") Integer status);
}
