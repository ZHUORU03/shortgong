package com.campusmarket.app.web;

import com.campusmarket.common.api.TraceContext;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.UUID;

/**
 * 全链路 traceId 注入。
 *
 * <p>为什么必须有：用户报障只会说「我付不了钱」，没有 traceId 时要在几千行日志里靠时间猜。
 * 有了它，用户截屏里的 {@code traceId} 直接 grep 到那一次请求的全部日志。
 *
 * <p>落在三个地方：MDC（日志模板 {@code %X{traceId}}）、响应头 {@code X-Trace-Id}、
 * 响应体 {@code Result.traceId}。
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class TraceIdFilter extends OncePerRequestFilter {

    public static final String HEADER = "X-Trace-Id";
    public static final String MDC_KEY = "traceId";

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        // 上游（nginx / 网关）已带就沿用，便于跨服务串联
        String traceId = request.getHeader(HEADER);
        if (traceId == null || traceId.isBlank() || traceId.length() > 64) {
            traceId = UUID.randomUUID().toString().replace("-", "").substring(0, 16);
        }
        TraceContext.set(traceId);
        MDC.put(MDC_KEY, traceId);
        response.setHeader(HEADER, traceId);
        try {
            chain.doFilter(request, response);
        } finally {
            // 线程池复用，必须清理，否则下一个请求会串到上一个的 traceId
            MDC.remove(MDC_KEY);
            TraceContext.clear();
        }
    }
}
