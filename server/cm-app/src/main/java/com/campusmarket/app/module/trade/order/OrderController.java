package com.campusmarket.app.module.trade.order;

import com.campusmarket.app.module.trade.pay.PayService;
import com.campusmarket.app.module.trade.pay.PayVO;
import com.campusmarket.app.web.auth.AuthPrincipal;
import com.campusmarket.app.web.auth.CurrentUser;
import com.campusmarket.common.api.Result;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 订单接口（O01~O06、O08、O11）。
 *
 * <p>路由顺序上有一个容易踩的点：{@code GET /orders/confirm-info} 与
 * {@code GET /orders/{orderNo}} 同层，必须声明在 {@code /{orderNo}} 之前。
 * Spring 的 {@code PatternsRequestCondition} 会让字面路径优先匹配，所以顺序其实不影响结果，
 * 但把字面路径写在前面能让人读代码时不必去回忆这条规则。
 *
 * <p><b>本类不做任何权限判断</b>：谁能看哪张单由 Service 按 {@code uid} 与订单参与方比对，
 * Controller 只负责「取参数、调 Service、包 Result」。判断散在两层是越权漏洞的常见来源。
 */
@Tag(name = "订单", description = "下单、支付、列表、详情、取消")
@RestController
@RequestMapping("/orders")
public class OrderController {

    private final OrderService orderService;
    private final PayService payService;

    public OrderController(OrderService orderService, PayService payService) {
        this.orderService = orderService;
        this.payService = payService;
    }

    @Operation(summary = "确认订单页信息",
            description = "价格仅用于展示，最终以下单时刻为准；买家侧不展示服务费明细（有意为之）")
    @GetMapping("/confirm-info")
    public Result<OrderVO.ConfirmInfo> confirmInfo(@CurrentUser AuthPrincipal principal,
                                                   @Parameter(description = "商品 ID（字符串）")
                                                   @RequestParam("productId") String productId) {
        return Result.ok(orderService.confirmInfo(principal.uid(), principal.schoolId(), productId));
    }

    @Operation(summary = "创建订单",
            description = "下单即锁价与占货。预支付失败不会导致下单失败，payParams 为 null 时看 payParamsError")
    @PostMapping
    public Result<OrderVO.CreateResult> create(@CurrentUser AuthPrincipal principal,
                                               @Valid @RequestBody OrderRequest.Create request) {
        return Result.ok(orderService.create(principal.uid(), principal.schoolId(), request));
    }

    @Operation(summary = "我的订单列表",
            description = "role 必填：BUY=我买到的 / SELL=我卖出的。status=REFUNDING 含「已退款」")
    @GetMapping
    public Result<OrderVO.ListResult> list(@CurrentUser AuthPrincipal principal,
                                           @Parameter(description = "BUY / SELL") @RequestParam("role") String role,
                                           @Parameter(description = "WAIT_PAY / WAIT_DELIVER / WAIT_CONFIRM / FINISHED / REFUNDING")
                                           @RequestParam(value = "status", required = false) String status,
                                           @RequestParam(value = "cursor", required = false) String cursor,
                                           @RequestParam(value = "limit", required = false) Integer limit) {
        return Result.ok(orderService.list(principal.uid(), role, status, cursor, limit));
    }

    @Operation(summary = "订单详情（双视角）", description = "amounts 与 actions 按角色计算，前端只渲染不判断")
    @GetMapping("/{orderNo}")
    public Result<OrderVO.Detail> detail(@CurrentUser AuthPrincipal principal,
                                         @PathVariable String orderNo) {
        return Result.ok(orderService.detail(principal.uid(), orderNo));
    }

    @Operation(summary = "发起 / 重新发起支付",
            description = "仅待支付且未超时；超时返回 3003，已支付/已取消返回 3002/3003")
    @PostMapping("/{orderNo}/prepay")
    public Result<PayVO.PrepayResult> prepay(@CurrentUser AuthPrincipal principal,
                                             @PathVariable String orderNo) {
        return Result.ok(payService.prepay(principal.uid(), orderNo));
    }

    @Operation(summary = "支付结果查询（前端主动补偿）",
            description = "未支付时会向微信查单一次，防止回调丢失导致的「已付但未生效」")
    @GetMapping("/{orderNo}/pay-status")
    public Result<PayVO.PayStatusResult> payStatus(@CurrentUser AuthPrincipal principal,
                                                   @PathVariable String orderNo) {
        return Result.ok(payService.payStatus(principal.uid(), orderNo));
    }

    @Operation(summary = "取消订单", description = "仅买家、仅待支付；已支付需走退款")
    @PostMapping("/{orderNo}/cancel")
    public Result<OrderVO.CancelResult> cancel(@CurrentUser AuthPrincipal principal,
                                               @PathVariable String orderNo,
                                               @RequestBody(required = false) OrderRequest.Cancel request) {
        String reason = request == null ? null : request.reason();
        return Result.ok(orderService.cancel(principal.uid(), orderNo, reason));
    }

    @Operation(summary = "查看对方联系方式",
            description = "支付后可见，返回完整号码；详情页只给脱敏号，每次调用留痕（争议举证）")
    @PostMapping("/{orderNo}/view-contact")
    public Result<OrderVO.ContactView> viewContact(@CurrentUser AuthPrincipal principal,
                                                   @PathVariable String orderNo) {
        return Result.ok(orderService.viewContact(principal.uid(), orderNo));
    }

    @Operation(summary = "上传交付凭证（仅卖家）",
            description = "1-3 张图，成功后订单进入待确认收货并开启 72 小时自动确认；已待确认时幂等返回")
    @PostMapping("/{orderNo}/proof")
    public Result<OrderVO.ProofResult> uploadProof(@CurrentUser AuthPrincipal principal,
                                                   @PathVariable String orderNo,
                                                   @Valid @RequestBody OrderRequest.Proof request) {
        return Result.ok(orderService.uploadProof(principal.uid(), orderNo, request));
    }

    @Operation(summary = "确认收货（仅买家，MARKET 唯一完成入口）",
            description = "同步创建结算单并发起转账；转账失败不回滚完成状态，settlement.status 会显示 RETRYING/MANUAL")
    @PostMapping("/{orderNo}/confirm")
    public Result<OrderVO.ConfirmResult> confirm(@CurrentUser AuthPrincipal principal,
                                                 @PathVariable String orderNo,
                                                 @RequestBody(required = false) OrderRequest.Confirm request) {
        Boolean confirmed = request == null ? null : request.confirmed();
        return Result.ok(orderService.confirm(principal.uid(), orderNo, confirmed));
    }

    @Operation(summary = "订单状态日志", description = "详情页已内联 timeline，此接口供客服排查与管理端复用")
    @GetMapping("/{orderNo}/logs")
    public Result<OrderVO.LogResult> logs(@CurrentUser AuthPrincipal principal,
                                          @PathVariable String orderNo) {
        return Result.ok(orderService.logs(principal.uid(), orderNo));
    }
}
