package com.campusmarket.app.module.market.product;

/**
 * 商品表的三个码值枚举。
 *
 * <p><b>数据库存数字、接口出字符串</b>（接口说明书 §1.6）：数字码值是给 SQL 做索引与比较用的，
 * 字符串枚举是给前端渲染与日志排查用的。转换只允许发生在这一层，<b>禁止在 Controller 里判断数字</b>
 * ——数字一旦散落到业务代码里，加一个状态就要全库搜索。
 *
 * <p>三个枚举放在同一个文件里，因为它们同属 {@code ct_product} 一张表，改一个必然要动另一个；
 * 拆三个文件只会让「改状态机」变成跨文件操作。
 */
public final class ProductEnums {

    private ProductEnums() {
    }

    /** {@code ct_product.status}：0在售 1已下架 2交易中 3已售出 4违规下架 5已删除 */
    public enum Status {
        ON_SALE(0, "在售"),
        OFF_SHELF(1, "已下架"),
        TRADING(2, "交易中"),
        SOLD(3, "已售出"),
        VIOLATED(4, "违规下架"),
        DELETED(5, "已删除");

        private final int code;
        private final String label;

        Status(int code, String label) {
            this.code = code;
            this.label = label;
        }

        public int code() {
            return code;
        }

        public String label() {
            return label;
        }

        public static Status of(Integer code) {
            if (code == null) {
                return DELETED;
            }
            for (Status s : values()) {
                if (s.code == code) {
                    return s;
                }
            }
            // 未知码值当作已删除：宁可前端看到一个不允许操作的商品，也不能放行
            return DELETED;
        }

        /** 买家看到的「不可购买原因」；{@code null} 表示可以买 */
        public String buyBlockedReason() {
            return switch (this) {
                case ON_SALE -> null;
                case SOLD -> "已售出";
                case TRADING -> "他人正在交易中";
                case OFF_SHELF -> "已下架";
                case VIOLATED, DELETED -> "已下架或删除";
            };
        }
    }

    /** {@code ct_product.cond_level}：1全新 2几乎全新 3轻微使用 4明显使用 */
    public enum Cond {
        NEW(1, "全新"),
        LIKE_NEW(2, "几乎全新"),
        LIGHT_USED(3, "轻微使用"),
        HEAVY_USED(4, "明显使用");

        private final int code;
        private final String label;

        Cond(int code, String label) {
            this.code = code;
            this.label = label;
        }

        public int code() {
            return code;
        }

        public String label() {
            return label;
        }

        public static Cond of(Integer code) {
            if (code != null) {
                for (Cond c : values()) {
                    if (c.code == code) {
                        return c;
                    }
                }
            }
            return LIGHT_USED;
        }

        /** 解析前端传的字符串枚举，非法值抛 1001 */
        public static Cond parse(String name) {
            if (name == null || name.isBlank()) {
                return null;
            }
            try {
                return valueOf(name.trim().toUpperCase(java.util.Locale.ROOT));
            } catch (IllegalArgumentException e) {
                throw com.campusmarket.common.exception.BizException.paramInvalid("成色取值不合法");
            }
        }
    }

    /** {@code ct_product.delivery_type}：0面交 1校内自提点 */
    public enum Delivery {
        MEET(0, "面交"),
        PICKUP(1, "校内自提");

        private final int code;
        private final String label;

        Delivery(int code, String label) {
            this.code = code;
            this.label = label;
        }

        public int code() {
            return code;
        }

        public String label() {
            return label;
        }

        public static Delivery of(Integer code) {
            return code != null && code == 1 ? PICKUP : MEET;
        }

        public static Delivery parse(String name) {
            if (name == null || name.isBlank()) {
                return null;
            }
            try {
                return valueOf(name.trim().toUpperCase(java.util.Locale.ROOT));
            } catch (IllegalArgumentException e) {
                throw com.campusmarket.common.exception.BizException.paramInvalid("交付方式取值不合法");
            }
        }
    }

    /** 列表排序方式（{@code GET /products?sort=}） */
    public enum Sort {
        NEW, PRICE_ASC, PRICE_DESC;

        public static Sort parse(String name) {
            if (name == null || name.isBlank()) {
                return NEW;
            }
            try {
                return valueOf(name.trim().toUpperCase(java.util.Locale.ROOT));
            } catch (IllegalArgumentException e) {
                // 排序参数非法不报错，回落默认排序：排序错了最多体验差，报错会让整页空白
                return NEW;
            }
        }
    }
}
