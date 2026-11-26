package com.campusmarket.app.module.market.product;

import com.campusmarket.common.exception.BizException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * 商品码值与状态机。
 *
 * <p>这些映射看着无聊，但 `buyBlockedReason` 一旦漏了某个状态，前端就会把「已售出」的商品
 * 显示成可购买，用户下单时才报 2002——这类问题在真机上很难复现，只能靠穷举所有码值来钉住。
 */
class ProductEnumsTest {

    @Test
    @DisplayName("状态码值 0-5 与库注释一一对应")
    void statusCodes() {
        assertEquals(0, ProductEnums.Status.ON_SALE.code());
        assertEquals(1, ProductEnums.Status.OFF_SHELF.code());
        assertEquals(2, ProductEnums.Status.TRADING.code());
        assertEquals(3, ProductEnums.Status.SOLD.code());
        assertEquals(4, ProductEnums.Status.VIOLATED.code());
        assertEquals(5, ProductEnums.Status.DELETED.code());
    }

    @Test
    @DisplayName("只有 ON_SALE 允许下单，其余状态都必须给出原因")
    void buyBlockedReasonCoversAllStatuses() {
        assertNull(ProductEnums.Status.ON_SALE.buyBlockedReason());
        for (ProductEnums.Status status : ProductEnums.Status.values()) {
            if (status == ProductEnums.Status.ON_SALE) {
                continue;
            }
            assertNotNull(status.buyBlockedReason(), status + " 缺少不可购买原因");
            assertEquals(false, status.buyBlockedReason().isBlank());
        }
    }

    @Test
    @DisplayName("未知码值兜底为 DELETED（宁可禁操作，不可放行）")
    void unknownStatusFallsBackToDeleted() {
        assertEquals(ProductEnums.Status.DELETED, ProductEnums.Status.of(99));
        assertEquals(ProductEnums.Status.DELETED, ProductEnums.Status.of(-1));
        assertEquals(ProductEnums.Status.DELETED, ProductEnums.Status.of(null));
    }

    @Test
    @DisplayName("成色：库值 1-4 与字符串枚举双向对应，大小写不敏感")
    void condMapping() {
        assertEquals(1, ProductEnums.Cond.of(1).code());
        assertEquals("全新", ProductEnums.Cond.of(1).label());
        assertEquals(ProductEnums.Cond.LIKE_NEW, ProductEnums.Cond.parse("like_new"));
        assertEquals(ProductEnums.Cond.NEW, ProductEnums.Cond.parse("  NEW  "));
        assertEquals(ProductEnums.Cond.HEAVY_USED, ProductEnums.Cond.of(4));
    }

    @Test
    @DisplayName("成色非法值抛 1001；空值返回 null 由调用方给「请选择成色」")
    void condRejectsIllegalValue() {
        assertEquals(1001, assertThrows(BizException.class,
                () -> ProductEnums.Cond.parse("BRAND_NEW")).getErrorCode().getCode());
        assertNull(ProductEnums.Cond.parse(null));
        assertNull(ProductEnums.Cond.parse(""));
    }

    @Test
    @DisplayName("交付方式：0=面交 1=自提；未知值回落面交")
    void deliveryMapping() {
        assertEquals("面交", ProductEnums.Delivery.of(0).label());
        assertEquals("校内自提", ProductEnums.Delivery.of(1).label());
        assertEquals(ProductEnums.Delivery.MEET, ProductEnums.Delivery.of(null));
        assertEquals(ProductEnums.Delivery.PICKUP, ProductEnums.Delivery.parse("pickup"));
        assertEquals(1001, assertThrows(BizException.class,
                () -> ProductEnums.Delivery.parse("EXPRESS")).getErrorCode().getCode());
    }

    @Test
    @DisplayName("排序参数非法时回落 NEW 而不是报错——排序错了最多体验差，报错会让整页空白")
    void sortFallsBackSilently() {
        assertEquals(ProductEnums.Sort.NEW, ProductEnums.Sort.parse("whatever"));
        assertEquals(ProductEnums.Sort.NEW, ProductEnums.Sort.parse(null));
        assertEquals(ProductEnums.Sort.PRICE_ASC, ProductEnums.Sort.parse("price_asc"));
        assertEquals(ProductEnums.Sort.PRICE_DESC, ProductEnums.Sort.parse("PRICE_DESC"));
    }
}
