package com.campusmarket.app.module.trade.auth;

import com.campusmarket.common.api.ErrorCode;
import com.campusmarket.common.exception.BizException;
import com.campusmarket.app.module.system.user.User;
import com.campusmarket.app.module.system.user.UserMapper;
import com.campusmarket.app.module.trade.pay.WxPayGateway;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.UUID;

/**
 * 免确认收款授权：发起、查询、回调、重置。
 *
 * <h3>状态机</h3>
 * {@code 0 未授权 → 1 授权中 → 2 已授权}；用户取消/失败回到 0。
 * 每次重新发起都换新的 {@code out_authorization_no}，旧单号立即失效。
 *
 * <h3>为什么「授权中」要能重置</h3>
 * 微信侧授权页可能被用户直接杀掉，本地会一直停在 1。前端再次发起前先重置，
 * 否则同一个用户永远拿不到新的 package。
 */
@Service
public class TransferAuthService {

    private static final Logger log = LoggerFactory.getLogger(TransferAuthService.class);

    private static final DateTimeFormatter AUTH_TIME = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");

    private final UserWalletMapper walletMapper;
    private final UserMapper userMapper;
    private final WxPayGateway gateway;

    public TransferAuthService(UserWalletMapper walletMapper, UserMapper userMapper, WxPayGateway gateway) {
        this.walletMapper = walletMapper;
        this.userMapper = userMapper;
        this.gateway = gateway;
    }

    /** 查询授权状态：卡在「授权中」时主动问一次微信（回调可能丢失） */
    public TransferAuthVO.Status status(Long uid) {
        boolean enabled = gateway.transferEnabled();
        UserWallet wallet = ensureWallet(uid);
        if (wallet == null) {
            return new TransferAuthVO.Status(0, false, enabled, null);
        }
        if ("1".equals(wallet.getTransferAuthStatus())
                && wallet.getOutAuthorizationNo() != null
                && gateway.transferEnabled()) {
            try {
                WxPayGateway.TransferAuth auth =
                        gateway.queryTransferAuthorization(wallet.getOutAuthorizationNo());
                applyAuth(wallet.getOutAuthorizationNo(), auth);
                wallet = walletMapper.selectByUserId(uid);
            } catch (BizException e) {
                // 查询失败不影响给前端一个「授权中」，用户可点重置重新发起
                log.warn("授权状态查询失败 uid={} outAuthorizationNo={} msg={}",
                        uid, wallet.getOutAuthorizationNo(), e.getMessage());
            }
        }
        return toStatus(wallet, enabled);
    }

    /** 发起授权；已授权直接返回状态 2，不重复拉起微信 */
    public TransferAuthVO.Init init(Long uid) {
        User user = userMapper.selectById(uid);
        if (user == null || user.getOpenid() == null || user.getOpenid().isBlank()) {
            throw new BizException(ErrorCode.TRANSFER_AUTH_FAILED, "当前账号缺少微信标识，请重新进入小程序");
        }
        if (!gateway.transferEnabled()) {
            throw new BizException(ErrorCode.TRANSFER_AUTH_FAILED, "商家转账未开通或未配置转账场景");
        }
        UserWallet wallet = ensureWallet(uid);
        if (wallet != null && wallet.isAuthorized()) {
            return new TransferAuthVO.Init(wallet.getOutAuthorizationNo(), null, 2);
        }
        String outAuthorizationNo = newAuthorizationNo();
        walletMapper.markPending(uid, outAuthorizationNo);
        WxPayGateway.TransferAuth auth =
                gateway.createTransferAuthorization(outAuthorizationNo, user.getOpenid(), user.getNickname());
        if (auth.takingEffect() && auth.authorizationId() != null && !auth.authorizationId().isBlank()) {
            // 少数场景微信在申请应答里就带了 authorization_id，直接置为已授权
            walletMapper.markGranted(outAuthorizationNo, auth.authorizationId(), LocalDateTime.now());
            return new TransferAuthVO.Init(outAuthorizationNo, auth.packageInfo(), 2);
        }
        return new TransferAuthVO.Init(outAuthorizationNo, auth.packageInfo(), 1);
    }

    /** 重置卡住的「授权中」（已授权不允许重置，避免误撤销可用授权） */
    public TransferAuthVO.Reset reset(Long uid) {
        walletMapper.reset(uid);
        UserWallet wallet = walletMapper.selectByUserId(uid);
        return new TransferAuthVO.Reset(statusCode(wallet));
    }

    /**
     * 授权结果回调。
     *
     * @return {@code true} 表示本地没有这条授权记录，让微信重推（可能是本地事务未提交）
     */
    public boolean handleNotify(String serial, String nonce, String signature,
                                String signType, String timestamp, String body) {
        WxPayGateway.TransferAuthNotify notify =
                gateway.parseTransferAuthNotify(serial, nonce, signature, signType, timestamp, body);
        UserWallet wallet = walletMapper.selectByOutAuthorizationNo(notify.outAuthorizationNo());
        if (wallet == null) {
            log.error("授权回调找不到钱包 outAuthorizationNo={} state={}",
                    notify.outAuthorizationNo(), notify.state());
            return true;
        }
        applyNotify(wallet.getOutAuthorizationNo(), notify);
        return false;
    }

    /**
     * 发布前强门槛：未授权则拒绝发布（返回 3402，前端拉起授权）。
     *
     * <p>支付未启用（本地开发）时直接放行，否则没有商户配置的环境将无法发布商品。
     */
    public void requireAuthorized(Long uid) {
        if (!gateway.transferEnabled()) {
            return;
        }
        UserWallet wallet = walletMapper.selectByUserId(uid);
        if (wallet == null || !wallet.isAuthorized()) {
            throw new BizException(ErrorCode.TRANSFER_AUTH_REQUIRED);
        }
    }

    /** 已授权的钱包；未授权返回 null（结算据此选择免确认/需确认模式） */
    public UserWallet authorizedWallet(Long uid) {
        UserWallet wallet = walletMapper.selectByUserId(uid);
        return wallet != null && wallet.isAuthorized() ? wallet : null;
    }

    /** 免确认转账被微信拒绝时撤销本地授权，后续回落需确认模式 */
    public void revoke(Long uid, String reason) {
        String text = reason == null ? "" : (reason.length() <= 300 ? reason : reason.substring(0, 300));
        walletMapper.revoke(uid, text);
    }

    /** 记录最近一次免确认转账（审计/排查用）；写失败不影响转账主流程 */
    public void recordTransfer(Long uid, String outBillNo) {
        try {
            walletMapper.touchTransfer(uid, outBillNo, LocalDateTime.now());
        } catch (RuntimeException e) {
            log.warn("记录最近转账失败（忽略） uid={} outBillNo={}", uid, outBillNo, e);
        }
    }

    // ---------------------------------------------------------------- 内部

    private void applyAuth(String outAuthorizationNo, WxPayGateway.TransferAuth auth) {
        if (auth.takingEffect() && auth.authorizationId() != null && !auth.authorizationId().isBlank()) {
            walletMapper.markGranted(outAuthorizationNo, auth.authorizationId(), LocalDateTime.now());
            return;
        }
        String state = auth.state() == null ? "" : auth.state().trim().toUpperCase();
        if ("CANCELLED".equals(state) || "FAIL".equals(state)) {
            walletMapper.markDenied(outAuthorizationNo, "微信授权状态：" + state);
        }
    }

    private void applyNotify(String outAuthorizationNo, WxPayGateway.TransferAuthNotify notify) {
        if (notify.takingEffect()) {
            if (notify.authorizationId() == null || notify.authorizationId().isBlank()) {
                log.error("授权生效回调缺少 authorizationId outAuthorizationNo={}", outAuthorizationNo);
                return;
            }
            walletMapper.markGranted(outAuthorizationNo, notify.authorizationId(), LocalDateTime.now());
            log.info("收款授权生效 outAuthorizationNo={} authorizationId={}",
                    outAuthorizationNo, notify.authorizationId());
            return;
        }
        String state = notify.state() == null ? "" : notify.state().trim().toUpperCase();
        if ("CANCELLED".equals(state) || "FAIL".equals(state)) {
            walletMapper.markDenied(outAuthorizationNo,
                    "微信授权状态：" + state + (notify.failReason() == null ? "" : " " + notify.failReason()));
            log.info("收款授权取消/失败 outAuthorizationNo={} state={}", outAuthorizationNo, state);
        }
    }

    private UserWallet ensureWallet(Long uid) {
        UserWallet wallet = walletMapper.selectByUserId(uid);
        if (wallet != null) {
            return wallet;
        }
        User user = userMapper.selectById(uid);
        if (user == null || user.getOpenid() == null || user.getOpenid().isBlank()) {
            return null;
        }
        walletMapper.insertIgnore(uid, user.getOpenid());
        return walletMapper.selectByUserId(uid);
    }

    private static TransferAuthVO.Status toStatus(UserWallet wallet, boolean enabled) {
        if (wallet == null) {
            return new TransferAuthVO.Status(0, false, enabled, null);
        }
        int code = statusCode(wallet);
        return new TransferAuthVO.Status(code, code == 2, enabled, code == 2 ? wallet.getAuthorizationId() : null);
    }

    private static int statusCode(UserWallet wallet) {
        if (wallet == null) {
            return 0;
        }
        try {
            return Integer.parseInt(wallet.getTransferAuthStatus());
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /** AUTH + 时间戳 + 8 位 UUID，保证 ≤ 64 字符且全局唯一 */
    private static String newAuthorizationNo() {
        return "AUTH" + LocalDateTime.now().format(AUTH_TIME)
                + UUID.randomUUID().toString().replace("-", "").substring(0, 8).toUpperCase();
    }
}
