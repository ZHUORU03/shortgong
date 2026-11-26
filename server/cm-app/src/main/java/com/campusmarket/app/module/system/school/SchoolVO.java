package com.campusmarket.app.module.system.school;

import java.util.List;

/**
 * 学校相关 VO。**严格按接口说明书 §4.2 的字段清单**，不多给一个字段
 * （多给会让前端慢慢依赖上未定义契约，之后想删就是破坏性变更）。
 */
public final class SchoolVO {

    private SchoolVO() {
    }

    /** 列表项（P01 选校页） */
    public record Item(Integer id, String name, String shortName, String city, boolean isHot) {

        static Item from(School school) {
            return new Item(school.getId(), school.getName(), school.getShortName(),
                    school.getCity(), school.getIsHot() != null && school.getIsHot() == 1);
        }
    }

    /** 热门推荐项：只给展示需要的三个字段 */
    public record Hot(Integer id, String name, String shortName) {

        static Hot from(School school) {
            return new Hot(school.getId(), school.getName(), school.getShortName());
        }
    }

    /** 按拼音首字母分组 */
    public record Group(String letter, List<Item> schools) {
    }

    /** {@code GET /schools} 响应体 */
    public record ListResult(List<Group> groups, List<Hot> hot, int total) {
    }

    /** {@code GET /schools/{id}} 响应体；计数用 int，原因见 {@code CategoryVO.Item} */
    public record Detail(Integer id, String name, String shortName, String province, String city, int onSaleCount) {
    }

    /** 其它模块引用学校时的精简结构（用户详情、订单详情都嵌这个） */
    public record Brief(Integer id, String name, String shortName) {

        /** public：用户与订单模块都要用它把 School 转成 Brief */
        public static Brief from(School school) {
            return school == null ? null
                    : new Brief(school.getId(), school.getName(), school.getShortName());
        }
    }
}
