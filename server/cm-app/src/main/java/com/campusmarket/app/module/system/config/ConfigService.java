package com.campusmarket.app.module.system.config;

import com.campusmarket.common.api.ErrorCode;
import com.campusmarket.common.exception.BizException;
import com.campusmarket.common.money.PlatformFeeCalculator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.Collections;

/**
 * 系统参数读取（ct_config）。
 *
 * <p><b>60 秒本地缓存，不做 Redis 缓存</b>：参数是「几乎不变、每次下单都要读」的数据，
 * 放 Redis 只是把进程内的一次哈希查找换成一次网络往返。60 秒的延迟对运营改配置完全可接受
 * （改完页面上会提示「1 分钟内生效」）。
 *
 * <p><b>禁止新增键</b>：{@link ConfigMapper#updateValue} 只做 UPDATE。代码里读的键必须在
 * {@code sql/data.sql} 里存在，否则启动校验直接失败——这正是上一代项目「后台建了键、
 * 代码读不到、改配置全不生效」的根因。
 */
@Service
public class ConfigService {

    private static final Logger log = LoggerFactory.getLogger(ConfigService.class);

    /** 缓存有效期：60 秒 */
    private static final long TTL_MS = 60_000L;

    /**
     * 启动时必须存在的键。缺一个就不许启动。
     *
     * <p>只列资金与计费相关的键——这些键缺了会导致**算错钱**，
     * 其他展示类键缺了最多是文案不对，不值得阻塞启动。
     */
    private static final Set<String> REQUIRED_KEYS = Set.of(
            "mk.fee.rate",
            "mk.fee.min",
            "mk.order.pay.timeout.minutes",
            "mk.order.auto.confirm.hours",
            "mk.site.agreement.version"
    );

    private final ConfigMapper configMapper;

    private volatile Map<String, SysConfig> cache = Collections.emptyMap();
    private volatile long expireAt = 0L;
    private final Object refreshLock = new Object();

    public ConfigService(ConfigMapper configMapper) {
        this.configMapper = configMapper;
    }

    // ------------------------------------------------------------------ 读取

    public Map<String, SysConfig> snapshot() {
        if (cache.isEmpty() || System.currentTimeMillis() > expireAt) {
            refresh();
        }
        return cache;
    }

    /** 后台改完配置后立即调用，避免运营看到「改了没生效」 */
    public void evict() {
        expireAt = 0L;
    }

    public void refresh() {
        synchronized (refreshLock) {
            if (System.currentTimeMillis() <= expireAt && !cache.isEmpty()) {
                return;
            }
            try {
                List<SysConfig> rows = configMapper.selectAll();
                Map<String, SysConfig> map = new LinkedHashMap<>(rows.size() * 2);
                for (SysConfig row : rows) {
                    map.put(row.getConfigKey(), row);
                }
                cache = Collections.unmodifiableMap(map);
                expireAt = System.currentTimeMillis() + TTL_MS;
            } catch (RuntimeException e) {
                // 读库失败：沿用旧快照（可能是空），但不把异常抛给下单链路
                log.error("读取 ct_config 失败，继续使用旧快照（size={}）", cache.size(), e);
                if (cache.isEmpty()) {
                    throw e;
                }
                expireAt = System.currentTimeMillis() + 5_000L;
            }
        }
    }

    public String getString(String key, String defaultValue) {
        SysConfig row = snapshot().get(key);
        return row == null || row.getConfigValue() == null ? defaultValue : row.getConfigValue();
    }

    public int getInt(String key, int defaultValue) {
        String raw = getString(key, null);
        if (raw == null || raw.isBlank()) {
            return defaultValue;
        }
        try {
            return Integer.parseInt(raw.trim());
        } catch (NumberFormatException e) {
            log.warn("参数 {} 的值 '{}' 不是合法整数，回退默认值 {}", key, raw, defaultValue);
            return defaultValue;
        }
    }

    public BigDecimal getDecimal(String key, BigDecimal defaultValue) {
        String raw = getString(key, null);
        if (raw == null || raw.isBlank()) {
            return defaultValue;
        }
        try {
            return new BigDecimal(raw.trim());
        } catch (NumberFormatException e) {
            log.warn("参数 {} 的值 '{}' 不是合法小数，回退默认值 {}", key, raw, defaultValue);
            return defaultValue;
        }
    }

    public boolean getBool(String key, boolean defaultValue) {
        String raw = getString(key, null);
        if (raw == null || raw.isBlank()) {
            return defaultValue;
        }
        String v = raw.trim();
        return "1".equals(v) || "true".equalsIgnoreCase(v);
    }

    /** 不存在直接抛——调用方要求「这个键必须在」，缺了就是部署问题，不能静默走默认 */
    public String getRequired(String key) {
        SysConfig row = snapshot().get(key);
        if (row == null) {
            throw new BizException(ErrorCode.CONFIG_KEY_NOT_FOUND, "参数 " + key + " 不存在，请检查 sql/data.sql 是否已执行");
        }
        return row.getConfigValue();
    }

    // -------------------------------------------------------------- 资金口径

    /** 服务费率，如 0.02。缺键视为 0（免服务费）——宁可少收，不可错收 */
    public BigDecimal feeRate() {
        return getDecimal("mk.fee.rate", BigDecimal.ZERO);
    }

    /** 最低服务费，如 0.50 */
    public BigDecimal feeMin() {
        return getDecimal("mk.fee.min", BigDecimal.ZERO);
    }

    /** 当前配置下的最低可售价（发布/改价/上架/下单四个入口都要比这个值） */
    public BigDecimal minProductPrice() {
        return PlatformFeeCalculator.minProductPrice(feeRate(), feeMin());
    }

    // ---------------------------------------------------------- 启动期完整性校验

    /**
     * 开机自检：资金相关键必须存在。
     *
     * <p>为什么放在启动而不是第一次下单：第一次下单才发现，用户已经看到报错了。
     * 启动失败 → docker 不会把新版本切上去 → 上一个可用版本继续服务。
     */
    public void validateRequiredKeys() {
        Map<String, SysConfig> all = snapshot();
        List<String> missing = REQUIRED_KEYS.stream().filter(k -> !all.containsKey(k)).sorted().toList();
        if (!missing.isEmpty()) {
            throw new IllegalStateException(
                    "ct_config 缺少必需参数：" + missing + "。请先执行 sql/data.sql（或 sql/migrate/ 下的增量脚本）");
        }
        log.info("参数自检通过：共 {} 个键，费率={} 最低服务费={} 最低可售价={}",
                all.size(), feeRate(), feeMin(), minProductPrice());
    }
}
