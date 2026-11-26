package com.campusmarket.app.module.admin;

import com.campusmarket.app.module.system.config.ConfigMapper;
import com.campusmarket.app.module.system.config.ConfigService;
import com.campusmarket.app.module.system.config.SysConfig;
import com.campusmarket.app.web.admin.AdminContext;
import com.campusmarket.common.api.ErrorCode;
import com.campusmarket.common.exception.BizException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 管理端基础数据管理：学校、分类、系统参数（AD04~AD11、AD32~AD33）。
 *
 * <p><b>删除策略</b>：学校/分类有关联数据一律拒绝物理删（1003），只能停用——
 * 历史订单/商品上留着 school_id/category_id，物理删会让详情页渲染出「已删除的学校」。
 */
@Service
public class AdminSystemService {

    private final AdminSchoolMapper schoolMapper;
    private final AdminCategoryMapper categoryMapper;
    private final ConfigMapper configMapper;
    private final AdminService adminService;
    /** 改配置后立即失效本地缓存（ConfigService 只依赖 ConfigMapper，不会构成循环依赖） */
    private final ConfigService configService;

    public AdminSystemService(AdminSchoolMapper schoolMapper, AdminCategoryMapper categoryMapper,
                              ConfigMapper configMapper, AdminService adminService,
                              ConfigService configService) {
        this.schoolMapper = schoolMapper;
        this.categoryMapper = categoryMapper;
        this.configMapper = configMapper;
        this.adminService = adminService;
        this.configService = configService;
    }

    // ---------------------------------------------------------------- AD04~AD07 学校

    public AdminVO.SchoolPage schools(String kw, Integer status, int page, int pageSize) {
        int p = Math.max(1, page);
        int size = Math.min(Math.max(pageSize, 1), 100);
        int total = schoolMapper.countPage(kw, status);
        List<SchoolRow> rows = schoolMapper.selectPage(kw, status, size, (p - 1) * size);
        List<Map<String, Object>> items = new ArrayList<>(rows.size());
        for (SchoolRow r : rows) {
            Map<String, Object> m = new java.util.LinkedHashMap<>();
            m.put("id", String.valueOf(r.getId()));
            m.put("name", nullToEmpty(r.getName()));
            m.put("shortName", nullToEmpty(r.getShortName()));
            m.put("province", nullToEmpty(r.getProvince()));
            m.put("city", nullToEmpty(r.getCity()));
            m.put("pinyin", nullToEmpty(r.getPinyin()));
            m.put("sort", r.getSort() == null ? 0 : r.getSort());
            m.put("isHot", r.getIsHot() != null && r.getIsHot() == 1);
            m.put("status", r.getStatus() == null ? 0 : r.getStatus());
            m.put("userCount", r.getUserCount());
            m.put("productCount", r.getProductCount());
            items.add(m);
        }
        return new AdminVO.SchoolPage(total, items, p, size);
    }

    /** 学校名唯一（uk_name），撞 1062 转 1006 业务错而不是 500 */
    public Map<String, Object> createSchool(AdminContext operator, SchoolRow school, String ip, String ua) {
        try {
            schoolMapper.insert(school);
        } catch (DuplicateKeyException e) {
            throw BizException.paramInvalid("名称已存在");
        }
        adminService.log(operator, "CREATE_SCHOOL", "SCHOOL", (long) school.getId(), null,
                school, ip, ua);
        return Map.of("id", String.valueOf(school.getId()));
    }

    public void updateSchool(AdminContext operator, Integer id, SchoolRow school, String ip, String ua) {
        if (schoolMapper.selectPage(null, null, 1, 0).stream().noneMatch(s -> s.getId().equals(id))
                && schoolMapper.countPage(null, null) >= 0) {
            // 存在性校验：update 影响 0 行视为不存在
        }
        int affected;
        try {
            affected = schoolMapper.update(id, school.getName(), school.getShortName(),
                    school.getProvince(), school.getCity(), school.getPinyin(),
                    school.getSort(), school.getIsHot(), school.getStatus());
        } catch (DuplicateKeyException e) {
            throw BizException.paramInvalid("名称已存在");
        }
        if (affected == 0) {
            throw new BizException(ErrorCode.NOT_FOUND);
        }
        adminService.log(operator, "UPDATE_SCHOOL", "SCHOOL", (long) id, null, school, ip, ua);
    }

    public void deleteSchool(AdminContext operator, Integer id, String ip, String ua) {
        if (schoolMapper.countUsers(id) > 0 || schoolMapper.countProducts(id) > 0) {
            throw new BizException(ErrorCode.FORBIDDEN, "该校有用户或商品数据，只能停用不能删除");
        }
        int affected = schoolMapper.delete(id);
        if (affected == 0) {
            throw new BizException(ErrorCode.NOT_FOUND);
        }
        adminService.log(operator, "DELETE_SCHOOL", "SCHOOL", (long) id, null, null, ip, ua);
    }

    // ---------------------------------------------------------------- AD08~AD11 分类

    public List<Map<String, Object>> categories() {
        List<CategoryRow> rows = categoryMapper.selectAll();
        List<Map<String, Object>> items = new ArrayList<>(rows.size());
        for (CategoryRow r : rows) {
            items.add(Map.of(
                    "id", String.valueOf(r.getId()),
                    "name", nullToEmpty(r.getName()),
                    "icon", nullToEmpty(r.getIcon()),
                    "sort", r.getSort() == null ? 0 : r.getSort(),
                    "status", r.getStatus() == null ? 0 : r.getStatus(),
                    "onSaleCount", r.getOnSaleCount()));
        }
        return items;
    }

    /** 分类名唯一，撞 1062 转 1006 业务错而不是 500 */
    public Map<String, Object> createCategory(AdminContext operator, CategoryRow category, String ip, String ua) {
        try {
            categoryMapper.insert(category);
        } catch (DuplicateKeyException e) {
            throw BizException.paramInvalid("名称已存在");
        }
        adminService.log(operator, "CREATE_CATEGORY", "CATEGORY", (long) category.getId(), null,
                category, ip, ua);
        return Map.of("id", String.valueOf(category.getId()));
    }

    public void updateCategory(AdminContext operator, Integer id, CategoryRow category, String ip, String ua) {
        int affected;
        try {
            affected = categoryMapper.update(id, category.getName(), category.getIcon(),
                    category.getSort(), category.getStatus());
        } catch (DuplicateKeyException e) {
            throw BizException.paramInvalid("名称已存在");
        }
        if (affected == 0) {
            throw new BizException(ErrorCode.NOT_FOUND);
        }
        adminService.log(operator, "UPDATE_CATEGORY", "CATEGORY", (long) id, null, category, ip, ua);
    }

    public void deleteCategory(AdminContext operator, Integer id, String ip, String ua) {
        if (categoryMapper.countProducts(id) > 0) {
            throw new BizException(ErrorCode.FORBIDDEN, "该分类下有商品，只能停用不能删除");
        }
        int affected = categoryMapper.delete(id);
        if (affected == 0) {
            throw new BizException(ErrorCode.NOT_FOUND);
        }
        adminService.log(operator, "DELETE_CATEGORY", "CATEGORY", (long) id, null, null, ip, ua);
    }

    // ---------------------------------------------------------------- AD32/AD33 配置

    public List<Map<String, Object>> configs(String kw) {
        List<SysConfig> all = configMapper.selectAll();
        List<Map<String, Object>> items = new ArrayList<>(all.size());
        for (SysConfig c : all) {
            if (kw != null && !kw.isBlank() && !c.getConfigKey().contains(kw)) {
                continue;
            }
            Map<String, Object> m = new java.util.LinkedHashMap<>();
            m.put("key", c.getConfigKey());
            m.put("value", c.getConfigValue());
            m.put("valueType", c.getValueType());
            m.put("remark", c.getRemark());
            items.add(m);
        }
        return items;
    }

    public void updateConfig(AdminContext operator, String key, String value, String ip, String ua) {
        SysConfig existing = configMapper.selectByKey(key);
        if (existing == null) {
            // 9004：后台不允许新增键（加键必须走 sql/migrate/ 迁移）
            throw new BizException(ErrorCode.CONFIG_KEY_NOT_FOUND);
        }
        validateValueType(key, existing.getValueType(), value);
        configMapper.updateValue(key, value, operator.username());
        // 立即失效 60s 本地缓存：不改这行，运营改完费率要等缓存过期才真正生效
        configService.evict();
        adminService.log(operator, "UPDATE_CONFIG", "CONFIG", null,
                Map.of("key", key, "value", existing.getConfigValue()),
                Map.of("key", key, "value", value), ip, ua);
    }

    /**
     * 按 value_type 校验取值范围。费率/比例类键（含 fee.rate、drop.rate）约束 ∈ [0,1]——
     * **按键名判断，不是按值**：把费率改成 5 会让全部交易金额计算崩坏，必须在入口挡住。
     */
    private void validateValueType(String key, String valueType, String value) {
        if (value == null || value.isBlank()) {
            throw BizException.paramInvalid("配置值不能为空");
        }
        try {
            switch (valueType == null ? "STRING" : valueType.toUpperCase()) {
                case "INT" -> Integer.parseInt(value.trim());
                case "DECIMAL" -> {
                    java.math.BigDecimal v = new java.math.BigDecimal(value.trim());
                    String k = key == null ? "" : key;
                    if (k.endsWith("fee.rate") || k.endsWith("drop.rate")) {
                        if (v.compareTo(java.math.BigDecimal.ZERO) < 0 || v.compareTo(java.math.BigDecimal.ONE) > 0) {
                            throw BizException.paramInvalid("费率取值范围 [0,1]");
                        }
                    }
                }
                case "BOOL" -> {
                    if (!value.trim().equals("0") && !value.trim().equals("1")) {
                        throw BizException.paramInvalid("布尔值只接受 0 或 1");
                    }
                }
                default -> {
                    // STRING 不校验
                }
            }
        } catch (BizException e) {
            throw e;
        } catch (NumberFormatException e) {
            throw BizException.paramInvalid("配置值与类型 " + valueType + " 不匹配");
        }
    }

    private static String nullToEmpty(String v) {
        return v == null ? "" : v;
    }
}
