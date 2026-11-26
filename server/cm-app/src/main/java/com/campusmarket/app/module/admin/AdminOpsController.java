package com.campusmarket.app.module.admin;

import com.campusmarket.app.web.admin.AdminContext;
import com.campusmarket.app.web.admin.AdminContextResolver;
import com.campusmarket.app.web.admin.AdminOnly;
import com.campusmarket.app.web.admin.RequirePerm;
import com.campusmarket.common.api.Result;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.Map;

/**
 * 管理端业务操作：商品审核、订单、退款仲裁、结算、求购、看板（AD12~AD31、AD34~AD35）。
 */
@Tag(name = "管理端-业务", description = "商品审核、订单管理、退款仲裁、结算重试、求购管理、看板、对账")
@RestController
@RequestMapping("/admin")
public class AdminOpsController {

    private final AdminOpsService opsService;

    public AdminOpsController(AdminOpsService opsService) {
        this.opsService = opsService;
    }

    // ---------------------------------------------------------------- 商品 AD12~AD17

    @AdminOnly
    @RequirePerm("product:*")
    @Operation(summary = "AD12 商品列表", description = "schoolId/categoryId/status/kw/sellerId 筛选")
    @GetMapping("/products")
    public Result<Map<String, Object>> products(@AdminContextResolver AdminContext admin,
                                                @RequestParam(value = "categoryId", required = false) Integer categoryId,
                                                @RequestParam(value = "status", required = false) Integer status,
                                                @RequestParam(value = "kw", required = false) String kw,
                                                @RequestParam(value = "sellerId", required = false) Long sellerId,
                                                @RequestParam(value = "page", defaultValue = "1") int page,
                                                @RequestParam(value = "pageSize", defaultValue = "20") int pageSize) {
        return Result.ok(opsService.products(admin, categoryId, status, kw, sellerId, page, pageSize));
    }

    @AdminOnly
    @RequirePerm("product:view")
    @Operation(summary = "AD13 商品详情")
    @GetMapping("/products/{id}")
    public Result<Map<String, Object>> productDetail(@AdminContextResolver AdminContext admin,
                                                     @PathVariable Long id) {
        return Result.ok(opsService.productDetail(admin, id));
    }

    public record ReasonBody(String reason) {
    }

    @AdminOnly
    @RequirePerm("product:approve")
    @Operation(summary = "AD14 审核通过", description = "抽检场景：已下架 → 在售")
    @PostMapping("/products/{id}/approve")
    public Result<Map<String, Object>> approve(@AdminContextResolver AdminContext admin,
                                               @PathVariable Long id, HttpServletRequest request) {
        return Result.ok(opsService.approveProduct(admin, id, ip(request), ua(request)));
    }

    @AdminOnly
    @RequirePerm("product:approve")
    @Operation(summary = "AD15 驳回", description = "reason 必填 → 违规下架")
    @PostMapping("/products/{id}/reject")
    public Result<Map<String, Object>> reject(@AdminContextResolver AdminContext admin,
                                              @PathVariable Long id,
                                              @jakarta.validation.Valid @RequestBody ReasonBody body,
                                              HttpServletRequest request) {
        return Result.ok(opsService.rejectProduct(admin, id, body.reason(), ip(request), ua(request)));
    }

    @AdminOnly
    @RequirePerm("product:approve")
    @Operation(summary = "AD16 强制下架", description = "在售 → 已下架，reason 必填")
    @PostMapping("/products/{id}/off-shelf")
    public Result<Map<String, Object>> offShelf(@AdminContextResolver AdminContext admin,
                                                @PathVariable Long id,
                                                @jakarta.validation.Valid @RequestBody ReasonBody body,
                                                HttpServletRequest request) {
        return Result.ok(opsService.offShelfProduct(admin, id, body.reason(), ip(request), ua(request)));
    }

    @AdminOnly
    @RequirePerm("product:approve")
    @Operation(summary = "AD17 恢复上架")
    @PostMapping("/products/{id}/restore")
    public Result<Map<String, Object>> restore(@AdminContextResolver AdminContext admin,
                                               @PathVariable Long id, HttpServletRequest request) {
        return Result.ok(opsService.restoreProduct(admin, id, ip(request), ua(request)));
    }

    // ---------------------------------------------------------------- 订单 AD18~AD21

    @AdminOnly
    @RequirePerm("order:view")
    @Operation(summary = "AD18 订单列表", description = "orderNo/status/buyerId/sellerId/dateRange 筛选")
    @GetMapping("/orders")
    public Result<Map<String, Object>> orders(@AdminContextResolver AdminContext admin,
                                              @RequestParam(value = "orderNo", required = false) String orderNo,
                                              @RequestParam(value = "status", required = false) Integer status,
                                              @RequestParam(value = "buyerId", required = false) Long buyerId,
                                              @RequestParam(value = "sellerId", required = false) Long sellerId,
                                              @RequestParam(value = "beginDate", required = false) LocalDate beginDate,
                                              @RequestParam(value = "endDate", required = false) LocalDate endDate,
                                              @RequestParam(value = "page", defaultValue = "1") int page,
                                              @RequestParam(value = "pageSize", defaultValue = "20") int pageSize) {
        return Result.ok(opsService.orders(admin, orderNo, status, buyerId, sellerId,
                beginDate, endDate, page, pageSize));
    }

    @AdminOnly
    @RequirePerm("order:view")
    @Operation(summary = "AD21 订单导出", description = "CSV；本期同步生成（量大再异步化）。内容已含 UTF-8 BOM（Excel 中文乱码修复）")
    @GetMapping(value = "/orders/export", produces = "text/csv;charset=UTF-8")
    public ResponseEntity<byte[]> exportOrders(@AdminContextResolver AdminContext admin) {
        // BOM 由 Service 写进内容首字符，这里只按 UTF-8 落字节（不要重复加）
        byte[] csv = opsService.exportOrdersCsv(admin).getBytes(java.nio.charset.StandardCharsets.UTF_8);
        return ResponseEntity.ok()
                .header("Content-Disposition", "attachment; filename=orders.csv")
                .contentType(MediaType.parseMediaType("text/csv;charset=UTF-8"))
                .body(csv);
    }

    public record RemarkBody(String remark) {
    }

    @AdminOnly
    @RequirePerm("order:view")
    @Operation(summary = "AD20 标记异常单", description = "内部备注，不影响状态")
    @PostMapping("/orders/{orderNo}/remark")
    public Result<Void> remarkOrder(@AdminContextResolver AdminContext admin,
                                    @PathVariable String orderNo,
                                    @RequestBody RemarkBody body,
                                    HttpServletRequest request) {
        opsService.remarkOrder(admin, orderNo, body.remark(), ip(request), ua(request));
        return Result.ok();
    }

    // ---------------------------------------------------------------- 退款 AD22~AD25

    @AdminOnly
    @RequirePerm("refund:view")
    @Operation(summary = "AD22 退款单列表", description = "按状态筛选")
    @GetMapping("/refunds")
    public Result<Map<String, Object>> refunds(@AdminContextResolver AdminContext admin,
                                               @RequestParam(value = "status", required = false) Integer status,
                                               @RequestParam(value = "page", defaultValue = "1") int page,
                                               @RequestParam(value = "pageSize", defaultValue = "20") int pageSize) {
        return Result.ok(opsService.refunds(admin, status, page, pageSize));
    }

    @AdminOnly
    @RequirePerm("refund:view")
    @Operation(summary = "AD23 退款单详情")
    @GetMapping("/refunds/{refundNo}")
    public Result<Map<String, Object>> refundDetail(@AdminContextResolver AdminContext admin,
                                                    @PathVariable String refundNo) {
        return Result.ok(opsService.refundDetail(admin, refundNo));
    }

    public record ArbitrateBody(String result, String remark) {
    }

    @AdminOnly
    @RequirePerm("refund:arbitrate")
    @Operation(summary = "AD24 仲裁", description = "result=BUYER（支持买家，走同意链路出账）/SELLER（支持卖家，驳回+订单回写+商品释放）")
    @PostMapping("/refunds/{refundNo}/arbitrate")
    public Result<Map<String, Object>> arbitrate(@AdminContextResolver AdminContext admin,
                                                 @PathVariable String refundNo,
                                                 @jakarta.validation.Valid @RequestBody ArbitrateBody body,
                                                 HttpServletRequest request) {
        return Result.ok(opsService.arbitrateRefund(admin, refundNo, body.result(), body.remark(),
                ip(request), ua(request)));
    }

    @AdminOnly
    @RequirePerm("refund:arbitrate")
    @Operation(summary = "AD25 退款失败重试", description = "先查微信侧真实状态：成功→推进到账；在途→不动；失败→转仲裁")
    @PostMapping("/refunds/{refundNo}/retry")
    public Result<Map<String, Object>> retryRefund(@AdminContextResolver AdminContext admin,
                                                   @PathVariable String refundNo,
                                                   HttpServletRequest request) {
        return Result.ok(opsService.retryRefund(admin, refundNo, ip(request), ua(request)));
    }

    // ---------------------------------------------------------------- 结算 AD26~AD28

    @AdminOnly
    @RequirePerm("settlement:*")
    @Operation(summary = "AD26 结算单列表", description = "失败/人工单优先")
    @GetMapping("/settlements")
    public Result<Map<String, Object>> settlements(@AdminContextResolver AdminContext admin,
                                                   @RequestParam(value = "status", required = false) Integer status,
                                                   @RequestParam(value = "page", defaultValue = "1") int page,
                                                   @RequestParam(value = "pageSize", defaultValue = "20") int pageSize) {
        return Result.ok(opsService.settlements(admin, status, page, pageSize));
    }

    @AdminOnly
    @RequirePerm("settlement:*")
    @Operation(summary = "AD27 手动重试转账", description = "失败/转人工 → 待转账")
    @PostMapping("/settlements/{billNo}/retry")
    public Result<Map<String, Object>> retrySettlement(@AdminContextResolver AdminContext admin,
                                                       @PathVariable String billNo,
                                                       HttpServletRequest request) {
        return Result.ok(opsService.retrySettlement(admin, billNo, ip(request), ua(request)));
    }

    @AdminOnly
    @RequirePerm("report:view")
    @Operation(summary = "AD28 对账视图", description = "date → GMV/服务费/退款")
    @GetMapping("/finance/daily")
    public Result<Map<String, Object>> financeDaily(@AdminContextResolver AdminContext admin,
                                                    @RequestParam(value = "date", required = false) LocalDate date) {
        return Result.ok(opsService.financeDaily(admin, date));
    }

    // ---------------------------------------------------------------- 求购 AD29~AD31

    @AdminOnly
    @RequirePerm("wanted:*")
    @Operation(summary = "AD29 求购列表")
    @GetMapping("/wanted")
    public Result<Map<String, Object>> wanted(@AdminContextResolver AdminContext admin,
                                              @RequestParam(value = "status", required = false) Integer status,
                                              @RequestParam(value = "kw", required = false) String kw,
                                              @RequestParam(value = "page", defaultValue = "1") int page,
                                              @RequestParam(value = "pageSize", defaultValue = "20") int pageSize) {
        return Result.ok(opsService.wanted(admin, status, kw, page, pageSize));
    }

    @AdminOnly
    @RequirePerm("wanted:*")
    @Operation(summary = "AD30 求购详情")
    @GetMapping("/wanted/{id}")
    public Result<Map<String, Object>> wantedDetail(@AdminContextResolver AdminContext admin,
                                                    @PathVariable Long id) {
        return Result.ok(opsService.wantedDetail(admin, id));
    }

    @AdminOnly
    @RequirePerm("wanted:*")
    @Operation(summary = "AD31 求购强制下架", description = "reason 必填 → 违规下架")
    @PostMapping("/wanted/{id}/off-shelf")
    public Result<Map<String, Object>> offShelfWanted(@AdminContextResolver AdminContext admin,
                                                      @PathVariable Long id,
                                                      @jakarta.validation.Valid @RequestBody ReasonBody body,
                                                      HttpServletRequest request) {
        return Result.ok(opsService.offShelfWanted(admin, id, body.reason(), ip(request), ua(request)));
    }

    // ---------------------------------------------------------------- 看板 AD34/AD35

    @AdminOnly
    @RequirePerm("dashboard:view")
    @Operation(summary = "AD34 工作台总览", description = "今日/7日/30日核心指标 + 待办卡")
    @GetMapping("/dashboard/overview")
    public Result<Map<String, Object>> overview(@AdminContextResolver AdminContext admin) {
        return Result.ok(opsService.dashboardOverview(admin));
    }

    @AdminOnly
    @RequirePerm("dashboard:view")
    @Operation(summary = "AD35 趋势折线", description = "metric=order/user，range=天数（≤90）")
    @GetMapping("/dashboard/trend")
    public Result<Map<String, Object>> trend(@AdminContextResolver AdminContext admin,
                                             @RequestParam(value = "metric", defaultValue = "order") String metric,
                                             @RequestParam(value = "range", defaultValue = "7") int range) {
        return Result.ok(opsService.dashboardTrend(admin, metric, range));
    }

    private static String ip(HttpServletRequest request) {
        String xff = request.getHeader("X-Forwarded-For");
        if (xff != null && !xff.isBlank()) {
            int comma = xff.indexOf(',');
            return comma > 0 ? xff.substring(0, comma).trim() : xff.trim();
        }
        return request.getRemoteAddr();
    }

    private static String ua(HttpServletRequest request) {
        String ua = request.getHeader("User-Agent");
        return ua == null ? "" : (ua.length() > 255 ? ua.substring(0, 255) : ua);
    }
}
