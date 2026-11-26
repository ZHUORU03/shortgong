package com.campusmarket.app.module.admin;

import com.campusmarket.app.web.admin.AdminContext;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 管理端权限模型单测：{@code *} 全权、前缀通配、精确匹配、无权限。
 */
class AdminContextTest {

    private AdminContext ctx(String... perms) {
        return new AdminContext(1, "admin", "管理员", "TEST", null, Set.of(perms));
    }

    @Test
    @DisplayName("超级管理员通配 * 拥有一切权限")
    void starAll() {
        AdminContext super_ = ctx("*");
        assertTrue(super_.hasPerm("product:approve"));
        assertTrue(super_.hasPerm("admin:*"));
        assertTrue(super_.hasPerm("anything:at:all"));
    }

    @Test
    @DisplayName("前缀通配 product:* 覆盖 product: 下全部动作，不越到其他域")
    void prefixWildcard() {
        AdminContext c = ctx("product:*", "dashboard:view");
        assertTrue(c.hasPerm("product:approve"));
        assertTrue(c.hasPerm("product:reject"));
        assertTrue(c.hasPerm("dashboard:view"));
        assertFalse(c.hasPerm("admin:*"));
        assertFalse(c.hasPerm("order:view"));
    }

    @Test
    @DisplayName("精确匹配：只命中声明的码值")
    void exactMatch() {
        AdminContext c = ctx("refund:arbitrate", "order:view");
        assertTrue(c.hasPerm("refund:arbitrate"));
        assertTrue(c.hasPerm("order:view"));
        assertFalse(c.hasPerm("refund:execute"));
    }

    @Test
    @DisplayName("空权限集没有任何权限；无冒号的码值不做前缀推断")
    void emptyAndNoColon() {
        AdminContext c = ctx();
        assertFalse(c.hasPerm("product:view"));
        assertFalse(c.hasPerm("*"));

        AdminContext plain = ctx("config");
        assertTrue(plain.hasPerm("config"));
        assertFalse(plain.hasPerm("config:*"));
    }

    @Test
    @DisplayName("数据范围：schoolId 为 null 是全平台")
    void dataScope() {
        assertTrue(ctx("*").isAllScope());
        assertFalse(new AdminContext(2, "s", "校级", "SCHOOL_ADMIN", 3, Set.of("*")).isAllScope());
        assertEquals(3, new AdminContext(2, "s", "校级", "SCHOOL_ADMIN", 3, Set.of("*")).dataSchoolId());
    }
}
