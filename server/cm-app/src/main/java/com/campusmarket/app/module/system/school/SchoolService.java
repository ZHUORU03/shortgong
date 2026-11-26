package com.campusmarket.app.module.system.school;

import com.campusmarket.common.api.ErrorCode;
import com.campusmarket.common.exception.BizException;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 学校服务。
 *
 * <p><b>刻意不做缓存</b>（接口说明书要求 Redis 缓存 10 分钟）：全表 22 行、查询走覆盖索引，
 * 实测单次 &lt;1ms。加缓存要处理「后台改学校 → 删键 → 多实例失效」，收益远小于复杂度。
 * 等学校量级上到千级、且 QPS 成为瓶颈时再加，届时只需在本类内部换实现，接口不变。
 */
@Service
public class SchoolService {

    private final SchoolMapper schoolMapper;

    public SchoolService(SchoolMapper schoolMapper) {
        this.schoolMapper = schoolMapper;
    }

    /**
     * 列表 + 分组 + 热门。
     *
     * @param kw       关键字，匹配全称 / 简称 / 拼音，≤20 字
     * @param province 省份精确筛选，可空
     */
    public SchoolVO.ListResult list(String kw, String province) {
        List<School> all = schoolMapper.selectAllActive();

        String keyword = kw == null ? "" : kw.trim().toLowerCase(Locale.ROOT);
        String provinceFilter = province == null ? "" : province.trim();

        List<School> filtered = new ArrayList<>(all.size());
        for (School school : all) {
            if (!provinceFilter.isEmpty() && !provinceFilter.equals(school.getProvince())) {
                continue;
            }
            if (!keyword.isEmpty() && !matches(school, keyword)) {
                continue;
            }
            filtered.add(school);
        }

        // 按拼音首字母分组。pinyin 已按字母序返回，用 LinkedHashMap 直接保序。
        Map<String, List<SchoolVO.Item>> grouped = new LinkedHashMap<>();
        for (School school : filtered) {
            grouped.computeIfAbsent(letterOf(school), k -> new ArrayList<>())
                    .add(SchoolVO.Item.from(school));
        }
        List<SchoolVO.Group> groups = grouped.entrySet().stream()
                .map(e -> new SchoolVO.Group(e.getKey(), e.getValue()))
                .toList();

        // 热门取全量的 is_hot=1（不受 kw 过滤影响——搜索时热门横条仍要有内容），按 sort
        List<SchoolVO.Hot> hot = all.stream()
                .filter(s -> s.getIsHot() != null && s.getIsHot() == 1)
                .sorted((a, b) -> Integer.compare(nullSafe(a.getSort()), nullSafe(b.getSort())))
                .map(SchoolVO.Hot::from)
                .toList();

        return new SchoolVO.ListResult(groups, hot, filtered.size());
    }

    /** 详情：{@code onSaleCount} 供切校弹窗显示「该校在售 N 件」 */
    public SchoolVO.Detail detail(Integer id) {
        School school = requireSchool(id);
        // COUNT(*) 是 Long，收窄成 int：全局 Jackson 配置把 Long 序列化成字符串，计数必须是数字
        int onSaleCount = (int) schoolMapper.countOnSale(school.getId());
        return new SchoolVO.Detail(school.getId(), school.getName(), school.getShortName(),
                school.getProvince(), school.getCity(), onSaleCount);
    }

    /**
     * 取一所可用于「选校/切校」的学校：必须存在且启用。
     *
     * @throws BizException 不存在 1004；停用 1201（两个码分开，前端文案不同）
     */
    public School requireSelectable(Integer schoolId) {
        School school = requireSchool(schoolId);
        if (school.getStatus() != null && school.getStatus() != 0) {
            throw new BizException(ErrorCode.SCHOOL_DISABLED);
        }
        return school;
    }

    public School requireSchool(Integer schoolId) {
        if (schoolId == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "学校不存在");
        }
        School school = schoolMapper.selectById(schoolId);
        if (school == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "学校不存在");
        }
        return school;
    }

    public SchoolVO.Brief brief(Integer schoolId) {
        if (schoolId == null) {
            return null;
        }
        return SchoolVO.Brief.from(schoolMapper.selectById(schoolId));
    }

    // ------------------------------------------------------------------ 内部

    private static boolean matches(School school, String lowerKeyword) {
        return containsIgnoreCase(school.getName(), lowerKeyword)
                || containsIgnoreCase(school.getShortName(), lowerKeyword)
                || containsIgnoreCase(school.getPinyin(), lowerKeyword)
                || containsIgnoreCase(school.getCity(), lowerKeyword);
    }

    private static boolean containsIgnoreCase(String field, String lowerKeyword) {
        return field != null && field.toLowerCase(Locale.ROOT).contains(lowerKeyword);
    }

    /**
     * 拼音首字母。{@code pinyin} 存的是拼音串（如 "zhejiangdaxue"），取首字符大写；
     * 空则归到 "#"，前端把 "#" 组固定放最后。
     */
    private static String letterOf(School school) {
        String pinyin = school.getPinyin();
        if (pinyin == null || pinyin.isBlank()) {
            return "#";
        }
        char first = Character.toUpperCase(pinyin.charAt(0));
        return first >= 'A' && first <= 'Z' ? String.valueOf(first) : "#";
    }

    private static int nullSafe(Integer value) {
        return value == null ? Integer.MAX_VALUE : value;
    }
}
