package com.campusmarket.app.module.admin;

import com.campusmarket.app.module.trade.order.OrderMapper;
import com.campusmarket.app.module.trade.refund.RefundService;
import com.campusmarket.app.module.trade.refund.RefundVO;
import com.campusmarket.app.module.trade.settle.Settlement;
import com.campusmarket.app.module.trade.settle.SettlementMapper;
import com.campusmarket.app.module.trade.settle.SettlementService;
import com.campusmarket.app.web.admin.AdminContext;
import com.campusmarket.common.api.ErrorCode;
import com.campusmarket.common.exception.BizException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 管理端业务操作：商品审核、订单管理、退款仲裁、结算重试、求购管理、看板、对账
 * （AD12~AD21、AD22~AD28、AD29~AD31、AD34~AD35）。
 *
 * <p><b>数据范围</b>：{@link AdminContext#dataSchoolId()} 非 null（校级）时传给 Mapper 强制过滤；
 * null（全平台）不过滤。列表类口径只在 Mapper 的 {@code schoolId} 参数一处；
 * 详情/仲裁等点操作在 Service 入口用 {@code requireInScope} 校验（见 {@code ct_order.school_id}）。
 *
 * <p><b>所有状态推进都是 CAS</b>（WHERE 带旧状态）：两个管理员同时操作同一商品/求购时
 * 只有一个生效，另一个影响 0 行按「状态已变化」处理。
 */
@Service
public class AdminOpsService {

    private static final Logger log = LoggerFactory.getLogger(AdminOpsService.class);

    /** {@code ct_product.status}：0在售 1已下架 2交易中 3已售出 4违规下架 5已删除 */
    private static final int PRODUCT_ON_SALE = 0;
    private static final int PRODUCT_OFF_SHELF = 1;
    private static final int PRODUCT_VIOLATED = 4;

    /** {@code ct_order.status_reason} 列长度（V6 迁移定义），超长入库会直接报错 */
    private static final int REMARK_MAX_LEN = 200;

    private final AdminOpsMapper opsMapper;
    private final AdminService adminService;
    private final OrderMapper orderMapper;
    /**
     * 退款仲裁复用退款域的同意/驳回/重试链路。
     * {@code @Lazy} 断环：AdminOpsService → RefundService（构造期不初始化，首次使用才解析），
     * RefundService 本身不依赖 AdminOpsService，环更多来自 Bean 创建顺序，
     * 加 {@code @Lazy} 是 Spring 官方推荐的最小干预解法。
     */
    private final RefundService refundService;
    /**
     * 结算重试后立即续做转账（AD27）。
     * {@code @Lazy} 断环：SettlementService → ConfigService/…，与 AdminOpsService 无直接环，
     * 但 Bean 创建顺序上 AdminOpsService 先于结算域初始化，构造期解析会互相等待。
     */
    private final SettlementService settlementService;
    /** 重试后按 {@code out_bill_no} 读整单（transfer 需要完整字段，opsMapper 的精简投影不够） */
    private final SettlementMapper settlementMapper;

    public AdminOpsService(AdminOpsMapper opsMapper, AdminService adminService,
                           OrderMapper orderMapper, @Lazy RefundService refundService,
                           @Lazy SettlementService settlementService, SettlementMapper settlementMapper) {
        this.opsMapper = opsMapper;
        this.adminService = adminService;
        this.orderMapper = orderMapper;
        this.refundService = refundService;
        this.settlementService = settlementService;
        this.settlementMapper = settlementMapper;
    }

    // ---------------------------------------------------------------- 商品 AD12~AD17

    public Map<String, Object> products(AdminContext admin, Integer categoryId, Integer status,
                                        String kw, Long sellerId, int page, int pageSize) {
        int p = Math.max(1, page);
        int size = Math.min(Math.max(pageSize, 1), 100);
        int total = opsMapper.countProducts(admin.dataSchoolId(), categoryId, status, kw, sellerId);
        List<Map<String, Object>> rows = opsMapper.selectProducts(admin.dataSchoolId(), categoryId, status,
                kw, sellerId, size, (p - 1) * size);
        List<Map<String, Object>> items = normalizeMaps(rows);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("total", total);
        result.put("list", items);
        result.put("page", p);
        result.put("pageSize", size);
        return result;
    }

    public Map<String, Object> productDetail(AdminContext admin, Long id) {
        requireProductInScope(admin, id);
        Map<String, Object> detail = opsMapper.selectProductDetail(id);
        if (detail == null) {
            throw new BizException(ErrorCode.NOT_FOUND);
        }
        detail.put("images", opsMapper.selectProductImages(id));
        return normalize(detail);
    }

    /** AD14 审核通过（抽检场景：已下架 → 在售） */
    public Map<String, Object> approveProduct(AdminContext admin, Long id, String ip, String ua) {
        requireProductInScope(admin, id);
        int affected = opsMapper.casProductStatus(id, PRODUCT_OFF_SHELF, PRODUCT_ON_SALE, "");
        requireAffected(affected);
        adminService.log(admin, "PRODUCT_APPROVE", "PRODUCT", id, null, Map.of("status", PRODUCT_ON_SALE), ip, ua);
        return Map.of("id", String.valueOf(id), "status", PRODUCT_ON_SALE);
    }

    /** AD15 驳回（reason 必填）：非交易中/已售/已删除 → 违规下架 */
    public Map<String, Object> rejectProduct(AdminContext admin, Long id, String reason, String ip, String ua) {
        requireProductInScope(admin, id);
        Map<String, Object> detail = opsMapper.selectProductDetail(id);
        if (detail == null) {
            throw new BizException(ErrorCode.NOT_FOUND);
        }
        int from = ((Number) detail.get("status")).intValue();
        if (from == 2 || from == 3) {
            throw new BizException(ErrorCode.FORBIDDEN, "交易中/已售出商品不能驳回，等交易结束再处理");
        }
        if (from == 5) {
            throw new BizException(ErrorCode.FORBIDDEN, "已删除商品不可操作");
        }
        requireReason(reason);
        int affected = opsMapper.casProductStatus(id, from, PRODUCT_VIOLATED, reason);
        requireAffected(affected);
        adminService.log(admin, "PRODUCT_REJECT", "PRODUCT", id, Map.of("status", from),
                Map.of("status", PRODUCT_VIOLATED, "reason", reason), ip, ua);
        return Map.of("id", String.valueOf(id), "status", PRODUCT_VIOLATED);
    }

    /** AD16 强制下架（在售 → 已下架） */
    public Map<String, Object> offShelfProduct(AdminContext admin, Long id, String reason, String ip, String ua) {
        requireProductInScope(admin, id);
        requireReason(reason);
        int affected = opsMapper.casProductStatus(id, PRODUCT_ON_SALE, PRODUCT_OFF_SHELF, reason);
        requireAffected(affected);
        adminService.log(admin, "PRODUCT_OFF_SHELF", "PRODUCT", id, Map.of("status", PRODUCT_ON_SALE),
                Map.of("status", PRODUCT_OFF_SHELF, "reason", reason), ip, ua);
        return Map.of("id", String.valueOf(id), "status", PRODUCT_OFF_SHELF);
    }

    /** AD17 恢复上架（已下架/违规下架 → 在售） */
    public Map<String, Object> restoreProduct(AdminContext admin, Long id, String ip, String ua) {
        requireProductInScope(admin, id);
        int affected = opsMapper.casProductStatus(id, PRODUCT_OFF_SHELF, PRODUCT_ON_SALE, "");
        if (affected == 0) {
            affected = opsMapper.casProductStatus(id, PRODUCT_VIOLATED, PRODUCT_ON_SALE, "");
        }
        requireAffected(affected);
        adminService.log(admin, "PRODUCT_RESTORE", "PRODUCT", id, null, Map.of("status", PRODUCT_ON_SALE), ip, ua);
        return Map.of("id", String.valueOf(id), "status", PRODUCT_ON_SALE);
    }

    // ---------------------------------------------------------------- 订单 AD18~AD20

    public Map<String, Object> orders(AdminContext admin, String orderNo, Integer status,
                                      Long buyerId, Long sellerId, LocalDate beginDate, LocalDate endDate,
                                      int page, int pageSize) {
        int p = Math.max(1, page);
        int size = Math.min(Math.max(pageSize, 1), 100);
        LocalDateTime begin = beginDate == null ? null : beginDate.atStartOfDay();
        LocalDateTime end = endDate == null ? null : endDate.plusDays(1).atStartOfDay();
        int total = opsMapper.countOrders(admin.dataSchoolId(), orderNo, status, buyerId, sellerId, begin, end);
        List<Map<String, Object>> rows = opsMapper.selectOrders(admin.dataSchoolId(), orderNo, status,
                buyerId, sellerId, begin, end, size, (p - 1) * size);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("total", total);
        result.put("list", normalizeMaps(rows));
        result.put("page", p);
        result.put("pageSize", size);
        return result;
    }

    /** AD21 导出：本期同步生成 CSV 内容（量级小；异步化等量大再做）。
     *
     * <p>内容首字符带 UTF-8 BOM（{@code \uFEFF}）：Excel 需要 BOM 才把无 Data 声明的
     * UTF-8 流识别为 UTF-8（否则按本机 ANSI 解码，中文全乱码）。BOM 只加这一次，
     * Controller 直接按 UTF-8 落字节，不再追加。
     */
    public String exportOrdersCsv(AdminContext admin) {
        List<Map<String, Object>> rows = opsMapper.selectOrders(admin.dataSchoolId(), null, null,
                null, null, null, null, 10_000, 0);
        StringBuilder csv = new StringBuilder("\uFEFForder_no,product_title,total_amount,platform_fee,settle_amount,trade_status,pay_status,create_time\n");
        for (Map<String, Object> r : rows) {
            csv.append(csvEscape(v(r, "order_no"))).append(',')
                    .append(csvEscape(v(r, "product_title"))).append(',')
                    .append(csvEscape(v(r, "total_amount"))).append(',')
                    .append(csvEscape(v(r, "platform_fee"))).append(',')
                    .append(csvEscape(v(r, "settle_amount"))).append(',')
                    .append(csvEscape(v(r, "trade_status"))).append(',')
                    .append(csvEscape(v(r, "pay_status"))).append(',')
                    .append(csvEscape(v(r, "create_time"))).append('\n');
        }
        return csv.toString();
    }

    /**
     * AD20 标记异常单（内部备注，不影响状态机）。校级管理员只能标记本校订单。
     *
     * <p>remark 落 {@code ct_order.status_reason}（V6 迁移引入，VARCHAR(200)），
     * 所以这里先 trim + 截断到 200 再入库——DB 层 NOT NULL 无默认可依的写入会直接报错，
     * 与其让 SQL 异常变成 500，不如入口规整掉。
     */
    public void remarkOrder(AdminContext admin, String orderNo, String remark, String ip, String ua) {
        requireOrderInScope(admin, orderMapper.selectByNo(orderNo));
        String normalized = normalizeRemark(remark);
        if (opsMapper.remarkOrder(orderNo, normalized) == 0) {
            throw new BizException(ErrorCode.NOT_FOUND);
        }
        adminService.log(admin, "ORDER_REMARK", "ORDER", null, null,
                Map.of("orderNo", orderNo, "remark", normalized), ip, ua);
    }

    // ---------------------------------------------------------------- 退款 AD22~AD25

    public Map<String, Object> refunds(AdminContext admin, Integer status, int page, int pageSize) {
        int p = Math.max(1, page);
        int size = Math.min(Math.max(pageSize, 1), 100);
        int total = opsMapper.countRefunds(admin.dataSchoolId(), status);
        List<Map<String, Object>> rows = opsMapper.selectRefunds(admin.dataSchoolId(), status,
                size, (p - 1) * size);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("total", total);
        result.put("list", normalizeMaps(rows));
        result.put("page", p);
        result.put("pageSize", size);
        return result;
    }

    public Map<String, Object> refundDetail(AdminContext admin, String refundNo) {
        Map<String, Object> detail = opsMapper.selectRefundDetail(refundNo);
        if (detail == null) {
            throw new BizException(ErrorCode.NOT_FOUND);
        }
        requireRefundInScope(admin, detail);
        return normalize(detail);
    }

    /**
     * AD24 仲裁：{@code result=BUYER/SELLER}。
     *
     * <p>仲裁是人工终审，但<b>不能自己手搓状态机</b>，两条分支都复用退款域已有的链路：
     * <ul>
     *   <li><b>BUYER（支持买家）</b>：等价于客服代卖家点「同意」——
     *       {@link RefundService#agreeByAdmin} 负责「退款单 0→2 + 事务外出账 + 失败转仲裁」
     *       全套口径（与卖家同意完全一致，含幂等与降级）。返回退款单的最新状态。</li>
     *   <li><b>SELLER（支持卖家）</b>：{@link RefundService#dismissByAdmin} 负责
     *       「退款单 1→4 + 订单 5→待交付/待确认 + 商品释放 + 订单日志」——
     *       只置退款单不回写订单会造成双向死锁（订单永远卡退款中）。</li>
     * </ul>
     */
    public Map<String, Object> arbitrateRefund(AdminContext admin, String refundNo, String result,
                                               String remark, String ip, String ua) {
        requireReason(remark);
        Map<String, Object> detail = opsMapper.selectRefundDetail(refundNo);
        if (detail == null) {
            throw new BizException(ErrorCode.NOT_FOUND);
        }
        requireRefundInScope(admin, detail);
        int status = ((Number) detail.get("status")).intValue();
        // 只能仲裁「待仲裁」态（1）；其他状态仲裁没有意义
        if (status != 1) {
            throw new BizException(ErrorCode.FORBIDDEN, "仅待仲裁的退款单可以仲裁");
        }
        if ("BUYER".equals(result)) {
            // 支持买家：复用卖家同意链路（0→2、事务外出账、失败转仲裁），CAS 在链路内部
            RefundVO.ActionResult action = refundService.agreeByAdmin(refundNo,
                    (long) admin.adminId(), "仲裁支持买家：" + remark);
            adminService.log(admin, "REFUND_ARBITRATE", "REFUND", (Long) detail.get("id"),
                    Map.of("status", status), Map.of("result", result,
                            "refundStatus", action.status(), "remark", remark), ip, ua);
            return Map.of("refundNo", refundNo, "status", action.status());
        }
        if ("SELLER".equals(result)) {
            // 支持卖家：退款单 1→4 + 订单回写 + 商品释放 + 留痕（事务内，CAS 抢占）
            if (!refundService.dismissByAdmin(refundNo, (long) admin.adminId(), remark)) {
                throw new BizException(ErrorCode.FORBIDDEN, "状态已变化，请刷新后重试");
            }
            adminService.log(admin, "REFUND_ARBITRATE", "REFUND", (Long) detail.get("id"),
                    Map.of("status", status), Map.of("status", 4, "result", result, "remark", remark), ip, ua);
            return Map.of("refundNo", refundNo, "status", 4);
        }
        throw BizException.paramInvalid("result 只支持 BUYER/SELLER");
    }

    /** AD25 退款失败重试：先查微信侧真实状态，再决定推进/在途等待/转仲裁（绝不盲目回退） */
    public Map<String, Object> retryRefund(AdminContext admin, String refundNo, String ip, String ua) {
        Map<String, Object> detail = opsMapper.selectRefundDetail(refundNo);
        if (detail == null) {
            throw new BizException(ErrorCode.NOT_FOUND);
        }
        requireRefundInScope(admin, detail);
        int status = ((Number) detail.get("status")).intValue();
        if (status != 2) {
            throw new BizException(ErrorCode.FORBIDDEN, "仅退款中状态可以重试");
        }
        int newStatus = refundService.retryFromRefunding(refundNo, "管理端重试");
        adminService.log(admin, "REFUND_RETRY", "REFUND", (Long) detail.get("id"),
                Map.of("status", status), Map.of("status", newStatus), ip, ua);
        return Map.of("refundNo", refundNo, "status", newStatus);
    }

    // ---------------------------------------------------------------- 结算 AD26~AD28

    public Map<String, Object> settlements(AdminContext admin, Integer status, int page, int pageSize) {
        int p = Math.max(1, page);
        int size = Math.min(Math.max(pageSize, 1), 100);
        int total = opsMapper.countSettlements(admin.dataSchoolId(), status);
        List<Map<String, Object>> rows = opsMapper.selectSettlements(admin.dataSchoolId(), status,
                size, (p - 1) * size);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("total", total);
        result.put("list", normalizeMaps(rows));
        result.put("page", p);
        result.put("pageSize", size);
        return result;
    }

    /**
     * AD27 手动重试转账：失败重试(4)/转人工(5) → 待转账(0)。
     *
     * <p><b>CAS 置 0 之后必须立即续做转账</b>——结算兜底任务只扫
     * {@code status=4 AND next_retry_time<=now}（{@code selectRetryDue}）和
     * 卡 1/2 太久的单（{@code selectStale}），<b>永远不会扫 status=0</b>。
     * 旧实现置 0 后只改注释说「任务会重新拾起」，实际单子会永远停在待转账。
     *
     * <p>续做调 {@link SettlementService#transfer}（幂等，可反复调用）：复用原
     * {@code out_bill_no}（微信侧按单号幂等），失败会在链路内部走
     * {@code scheduleRetryOrManual} 排下一次重试或转人工，天然回到既有兜底机制。
     * transfer 是同步出账（事务外调微信），这里在事务外调用并吞异常记日志：
     * 出账失败单子仍在非终态，不阻断管理端的这次重试操作本身。
     */
    public Map<String, Object> retrySettlement(AdminContext admin, String billNo, String ip, String ua) {
        Map<String, Object> st = opsMapper.selectSettlement(billNo);
        if (st == null) {
            throw new BizException(ErrorCode.NOT_FOUND);
        }
        int status = ((Number) st.get("status")).intValue();
        if (status != 4 && status != 5) {
            throw new BizException(ErrorCode.FORBIDDEN, "仅失败/转人工的结算单可以重试");
        }
        int affected = opsMapper.casSettlementStatus(billNo, status, 0);
        requireAffected(affected);
        adminService.log(admin, "SETTLEMENT_RETRY", "SETTLEMENT", (Long) st.get("id"),
                Map.of("status", status), Map.of("status", 0), ip, ua);

        // CAS 置 0 后立即续做转账（selectSettlement 只有 id/out_bill_no/order_id/status，
        // transfer 需要整单字段，按主键读 fresh；读不到说明单子刚被并发处理，交给兜底任务）
        try {
            Settlement fresh = settlementMapper.selectById((Long) st.get("id"));
            if (fresh != null) {
                settlementService.transfer(fresh);
            }
        } catch (RuntimeException e) {
            // transfer 内部已把可预见的失败落为 4/5 + fail_reason；这里的异常兜底
            // 只防网关抛出的意外运行时异常，重试操作本身不因此报错
            log.error("结算重试后续做转账失败 billNo={}", billNo, e);
        }
        // 返回转账后的最新状态（成功可能是 1/2/3，失败回到 4/5 等既有机制或下次重试）
        Map<String, Object> latest = opsMapper.selectSettlement(billNo);
        int nowStatus = latest == null ? 0 : ((Number) latest.get("status")).intValue();
        return Map.of("billNo", billNo, "status", nowStatus);
    }

    /** AD28 对账视图：GMV/服务费/退款。校级管理员按学校过滤（全平台口径保留给超管） */
    public Map<String, Object> financeDaily(AdminContext admin, LocalDate date) {
        LocalDate d = date == null ? LocalDate.now() : date;
        Map<String, Object> row = opsMapper.financeDaily(admin.dataSchoolId(),
                d.atStartOfDay(), d.plusDays(1).atStartOfDay());
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("date", d.toString());
        result.put("gmv", normalizeMoney(row.get("gmv")));
        result.put("platformFee", normalizeMoney(row.get("fee")));
        result.put("refunded", normalizeMoney(row.get("refunded")));
        return result;
    }

    // ---------------------------------------------------------------- 求购 AD29~AD31

    public Map<String, Object> wanted(AdminContext admin, Integer status, String kw, int page, int pageSize) {
        int p = Math.max(1, page);
        int size = Math.min(Math.max(pageSize, 1), 100);
        int total = opsMapper.countWanted(admin.dataSchoolId(), status, kw);
        List<Map<String, Object>> rows = opsMapper.selectWanted(admin.dataSchoolId(), status, kw,
                size, (p - 1) * size);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("total", total);
        result.put("list", normalizeMaps(rows));
        result.put("page", p);
        result.put("pageSize", size);
        return result;
    }

    public Map<String, Object> wantedDetail(AdminContext admin, Long id) {
        requireWantedInScope(admin, id);
        Map<String, Object> detail = opsMapper.selectWantedDetail(id);
        if (detail == null) {
            throw new BizException(ErrorCode.NOT_FOUND);
        }
        return normalize(detail);
    }

    public Map<String, Object> offShelfWanted(AdminContext admin, Long id, String reason, String ip, String ua) {
        requireWantedInScope(admin, id);
        requireReason(reason);
        int affected = opsMapper.casOffShelfWanted(id, reason);
        requireAffected(affected);
        adminService.log(admin, "WANTED_OFF_SHELF", "WANTED", id, null,
                Map.of("status", 4, "reason", reason), ip, ua);
        return Map.of("id", String.valueOf(id), "status", 4);
    }

    // ---------------------------------------------------------------- 看板 AD34/AD35

    /** AD34 工作台总览：核心指标 + 待办卡。校级管理员按学校过滤，null=全平台 */
    public Map<String, Object> dashboardOverview(AdminContext admin) {
        Integer schoolId = admin.dataSchoolId();
        LocalDateTime todayStart = LocalDate.now().atStartOfDay();
        LocalDateTime d7 = LocalDate.now().minusDays(6).atStartOfDay();
        LocalDateTime d30 = LocalDate.now().minusDays(29).atStartOfDay();
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("today", Map.of(
                "gmv", normalizeMoney(opsMapper.sumGmvSince(schoolId, todayStart)),
                "platformFee", normalizeMoney(opsMapper.sumFeeSince(schoolId, todayStart)),
                "orderCount", opsMapper.countOrdersSince(schoolId, todayStart),
                "newUsers", opsMapper.countNewUsersSince(schoolId, todayStart)));
        result.put("d7", Map.of(
                "gmv", normalizeMoney(opsMapper.sumGmvSince(schoolId, d7)),
                "platformFee", normalizeMoney(opsMapper.sumFeeSince(schoolId, d7)),
                "orderCount", opsMapper.countOrdersSince(schoolId, d7),
                "newUsers", opsMapper.countNewUsersSince(schoolId, d7)));
        result.put("d30", Map.of(
                "gmv", normalizeMoney(opsMapper.sumGmvSince(schoolId, d30)),
                "platformFee", normalizeMoney(opsMapper.sumFeeSince(schoolId, d30)),
                "orderCount", opsMapper.countOrdersSince(schoolId, d30),
                "newUsers", opsMapper.countNewUsersSince(schoolId, d30)));
        result.put("onSaleProducts", opsMapper.countOnSaleProducts(schoolId));
        result.put("todo", Map.of(
                "pendingRefunds", opsMapper.countPendingRefunds(schoolId),
                "failedSettlements", opsMapper.countFailedSettlements(schoolId)));
        return result;
    }

    /** AD35 趋势折线：订单/用户按天。校级管理员按学校过滤，null=全平台 */
    public Map<String, Object> dashboardTrend(AdminContext admin, String metric, int rangeDays) {
        Integer schoolId = admin.dataSchoolId();
        int days = Math.min(Math.max(rangeDays, 1), 90);
        LocalDateTime since = LocalDate.now().minusDays(days - 1).atStartOfDay();
        List<Map<String, Object>> rows;
        if ("user".equals(metric)) {
            rows = opsMapper.userTrendSince(schoolId, since);
        } else {
            // 默认 order（含 gmv）
            rows = opsMapper.orderTrendSince(schoolId, since);
        }
        List<Map<String, Object>> items = new ArrayList<>(rows.size());
        for (Map<String, Object> r : rows) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("date", String.valueOf(r.get("d")));
            // cnt 是 SQL 聚合返回的 Long，直接 put 会以 JSON 数字下发；
            // 显式转 int 保证前后端契约稳定（避免某些序列化路径把 Long 写成字符串）
            m.put("count", ((Number) r.get("cnt")).intValue());
            if (r.get("gmv") != null) {
                m.put("gmv", normalizeMoney(r.get("gmv")));
            }
            items.add(m);
        }
        return Map.of("metric", metric, "days", days, "list", items);
    }

    // ---------------------------------------------------------------- 内部

    // -------- 数据范围校验（点操作；列表类过滤在 Mapper 的 schoolId 参数） --------

    /**
     * 订单点操作的数据范围校验：非 null 且不等 → 无权（对齐 {@code SCHOOL_MISMATCH} 口径）。
     *
     * <p>「不存在」和「不在你的范围」对外表现一致（都按 1004 处理），不向越权探测者泄露单号存在性。
     */
    private void requireOrderInScope(AdminContext admin, com.campusmarket.app.module.trade.order.Order order) {
        if (order == null) {
            throw new BizException(ErrorCode.NOT_FOUND);
        }
        if (!admin.isAllScope() && !admin.dataSchoolId().equals(order.getSchoolId())) {
            throw new BizException(ErrorCode.SCHOOL_MISMATCH, "该订单属于其他学校");
        }
    }

    /** 退款单点操作的数据范围校验：反查所属订单的 school_id（BIZ 快照兜底 ct_user.school_id） */
    private void requireRefundInScope(AdminContext admin, Map<String, Object> refundDetail) {
        if (!admin.isAllScope()) {
            Long orderId = ((Number) refundDetail.get("order_id")).longValue();
            requireOrderInScope(admin, orderMapper.selectById(orderId));
        }
    }

    /**
     * 商品点操作的数据范围校验：反查 {@code selectProductDetail} 的 {@code school_id}。
     *
     * <p>「不存在」按 1004、「不在你的范围」按 1008，与订单域 {@link #requireOrderInScope}
     * 的口径一致；超管（{@code dataSchoolId()=null}）全放行。
     * 注意：{@code selectProductDetail} 已经在调用方查过一遍时，这里是第二次查询——
     * 点操作低频，用一次多余的主键查询换「所有入口都强制过 scope」的简单性，值。
     */
    private void requireProductInScope(AdminContext admin, Long productId) {
        if (admin.isAllScope()) {
            return;
        }
        Map<String, Object> detail = opsMapper.selectProductDetail(productId);
        if (detail == null) {
            throw new BizException(ErrorCode.NOT_FOUND);
        }
        Object schoolId = detail.get("school_id");
        if (schoolId != null && !admin.dataSchoolId().equals(((Number) schoolId).intValue())) {
            throw new BizException(ErrorCode.SCHOOL_MISMATCH, "该商品属于其他学校");
        }
    }

    /**
     * 求购点操作的数据范围校验：同 {@link #requireProductInScope}，反查 {@code selectWantedDetail}。
     *
     * <p>{@code selectWantedDetail} 的投影已带 {@code school_id}（原来只有 school_name，
     * 为本校验补了一列）；不存在按 1004、不等按 1008，与商品/订单域同口径。
     */
    private void requireWantedInScope(AdminContext admin, Long wantedId) {
        if (admin.isAllScope()) {
            return;
        }
        Map<String, Object> detail = opsMapper.selectWantedDetail(wantedId);
        if (detail == null) {
            throw new BizException(ErrorCode.NOT_FOUND);
        }
        Object schoolId = detail.get("school_id");
        if (schoolId != null && !admin.dataSchoolId().equals(((Number) schoolId).intValue())) {
            throw new BizException(ErrorCode.SCHOOL_MISMATCH, "该求购属于其他学校");
        }
    }

    /** remark 规整：null → 空串，trim 后截断到 {@code ct_order.status_reason} 列长（200） */
    private static String normalizeRemark(String remark) {
        String trimmed = remark == null ? "" : remark.trim();
        return trimmed.length() > REMARK_MAX_LEN ? trimmed.substring(0, REMARK_MAX_LEN) : trimmed;
    }

    /** AD24 用 CAS：待仲裁(1) → 退款中(2)/已驳回(4)；remark 写 reject_reason 复用 */
    private void requireAffected(int affected) {
        if (affected == 0) {
            throw new BizException(ErrorCode.FORBIDDEN, "状态已变化，请刷新后重试");
        }
    }

    private void requireReason(String reason) {
        if (reason == null || reason.isBlank()) {
            throw BizException.paramInvalid("reason 必填");
        }
    }

    private Map<String, Object> normalize(Map<String, Object> row) {
        Map<String, Object> out = new LinkedHashMap<>();
        row.forEach((k, v) -> {
            if (v instanceof BigDecimal || k.endsWith("_amount") || k.equals("budget_min") || k.equals("budget_max")) {
                out.put(k, v == null ? null : String.valueOf(v));
            } else if (v instanceof LocalDateTime dt) {
                out.put(k, dt.toString());
            } else if (k.equals("id") || k.equals("order_id") || k.equals("product_id")
                    || k.equals("user_id") || k.equals("seller_id") || k.equals("school_id")
                    || k.equals("category_id") || k.equals("buyer_id")) {
                out.put(k, v == null ? null : String.valueOf(v));
            } else {
                out.put(k, v);
            }
        });
        return out;
    }

    private List<Map<String, Object>> normalizeMaps(List<Map<String, Object>> rows) {
        List<Map<String, Object>> items = new ArrayList<>(rows.size());
        for (Map<String, Object> r : rows) {
            items.add(normalize(r));
        }
        return items;
    }

    private static String normalizeMoney(Object v) {
        return v == null ? "0.00" : String.valueOf(v);
    }

    private static String v(Map<String, Object> row, String key) {
        Object val = row.get(key);
        return val == null ? "" : String.valueOf(val);
    }

    /**
     * CSV 单元格转义：公式注入防护 + 标准 RFC 4180 引号规则。
     *
     * <p><b>公式注入</b>（OWASP CSV Injection）：值以 {@code = + - @}、TAB 或 CR 开头时
     * 前置单引号（Excel 惯例）——用户可控的 product_title 若写成
     * {@code =HYPERLINK("http://evil","x")} 会被 Excel 当公式执行。金额列由平台生成
     * 不含这些前缀，但所有单元格走同一个 escape 才不会有「新列忘了防」的洞。
     * <p><b>引号规则保持不变</b>：含逗号/双引号/换行时整格加引号、内部双引号翻倍。
     */
    static String csvEscape(String value) {
        if (value == null || value.isEmpty()) {
            return "";
        }
        String escaped = value;
        char first = escaped.charAt(0);
        if (first == '=' || first == '+' || first == '-' || first == '@'
                || first == '\t' || first == '\r') {
            escaped = "'" + escaped;
        }
        if (escaped.contains(",") || escaped.contains("\"") || escaped.contains("\n")) {
            return "\"" + escaped.replace("\"", "\"\"") + "\"";
        }
        return escaped;
    }
}
