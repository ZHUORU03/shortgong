package com.campusmarket.app.module.message;

import com.campusmarket.app.module.market.product.Product;
import com.campusmarket.app.module.market.product.ProductMapper;
import com.campusmarket.app.module.trade.order.Order;
import com.campusmarket.app.module.trade.order.OrderMapper;
import com.campusmarket.app.module.wanted.Wanted;
import com.campusmarket.app.module.wanted.WantedMapper;
import org.springframework.stereotype.Component;

/**
 * 消息跳转目标解析（{@code bizType} + {@code bizId} → 小程序 {@code targetPath}）。
 *
 * <p>这是全项目唯一决定「消息点哪里」的地方：小程序页面路径定稿后，只改这里，
 * 不要散落在各 Service 手拼路径。
 *
 * <p><b>失效目标返回 null</b>（FR-907）：反查业务对象，查不到（商品已删、订单不存在）
 * 就返回 null，前端只展示文案不跳转。反查走主键索引，代价可忽略。
 *
 * <h3>跳转参数约定</h3>
 * <ul>
 *   <li>{@code ORDER}/{@code REFUND}/{@code SETTLE}：{@code bizId} 是订单主键 id，跳转需要业务单号
 *       {@code orderNo}，故反查 {@code ct_order} 取单号；</li>
 *   <li>{@code PRODUCT}/{@code WANTED}：{@code bizId} 即业务对象主键，直接用 id 拼参数。</li>
 * </ul>
 */
@Component
public class MessageTargetResolver {

    /**
     * 小程序路径（与 {@code miniprogram/app.json} 注册路径逐字对齐，见 utils/order-route.js）。
     *
     * <p>订单详情不带 role：{@code resolveOrderDetailRoute} 缺省 role 会回落 {@code BUYER}，
     * 而页面 onLoad 后立刻按接口返回的 {@code d.role}（BUY/SELL，服务端按 uid 推导）
     * 覆盖本地值，卖家点进来同样渲染卖家视角——不带参数比写死角色更稳。
     */
    private static final String ORDER_DETAIL = "/pages/order-detail/index";
    private static final String PRODUCT_DETAIL = "/pages/product-detail/index";
    private static final String WANTED_DETAIL = "/pages/wanted-detail/index";

    private final OrderMapper orderMapper;
    private final ProductMapper productMapper;
    private final WantedMapper wantedMapper;

    public MessageTargetResolver(OrderMapper orderMapper, ProductMapper productMapper,
                                 WantedMapper wantedMapper) {
        this.orderMapper = orderMapper;
        this.productMapper = productMapper;
        this.wantedMapper = wantedMapper;
    }

    /**
     * 解析跳转路径；业务对象失效返回 null。
     */
    public String resolve(String bizType, Long bizId) {
        if (bizType == null || bizType.isBlank() || bizId == null || bizId <= 0) {
            return null;
        }
        return switch (bizType) {
            case "ORDER", "REFUND", "SETTLE" -> orderPath(bizId);
            case "PRODUCT" -> productPath(bizId);
            case "WANTED" -> wantedPath(bizId);
            default -> null;
        };
    }

    private String orderPath(Long orderId) {
        Order order = orderMapper.selectById(orderId);
        return order == null ? null : ORDER_DETAIL + "?orderNo=" + order.getOrderNo();
    }

    private String productPath(Long productId) {
        Product product = productMapper.selectById(productId);
        return product == null ? null : PRODUCT_DETAIL + "?id=" + productId;
    }

    private String wantedPath(Long wantedId) {
        Wanted wanted = wantedMapper.selectById(wantedId);
        return wanted == null ? null : WANTED_DETAIL + "?id=" + wantedId;
    }
}
