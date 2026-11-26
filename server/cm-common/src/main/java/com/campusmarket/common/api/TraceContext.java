package com.campusmarket.common.api;

/**
 * 全链路 traceId 持有者（MDC 的薄封装）。
 *
 * <p>放在 common 而不放 web 层，是为了让 Service 打日志时也能带上 traceId，
 * 又不必让 Service 依赖 Servlet API。真正的填充在 {@code TraceIdFilter}（cm-app）。
 */
public final class TraceContext {

    private static final ThreadLocal<String> HOLDER = new ThreadLocal<>();

    private TraceContext() {
    }

    public static String current() {
        return HOLDER.get();
    }

    /** 仅在未设置时写入，避免过滤器链里被后续环节覆盖 */
    public static void setIfAbsent(String traceId) {
        if (HOLDER.get() == null) {
            HOLDER.set(traceId);
        }
    }

    public static void set(String traceId) {
        HOLDER.set(traceId);
    }

    public static void clear() {
        HOLDER.remove();
    }
}
