package com.campusmarket.app.web.auth;

import com.campusmarket.app.module.admin.AdminMapper;
import com.campusmarket.app.module.admin.AdminWithRole;
import com.campusmarket.app.web.admin.AdminContext;
import com.campusmarket.app.web.admin.AdminOnly;
import com.campusmarket.app.web.admin.RequirePerm;
import com.campusmarket.common.api.ErrorCode;
import com.campusmarket.common.exception.BizException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;

import java.util.HashSet;
import java.util.Set;

/**
 * 鉴权拦截器。<b>默认拦截一切</b>，只有标了 {@link PublicApi} 的才放行。
 *
 * <p>普通用户接口三种情况：
 * <ol>
 *   <li>有 token 且合法 → 身份写进 request attribute，注入 {@code @CurrentUser}</li>
 *   <li>有 token 但过期/被改 → <b>公共接口照常放行</b>（token 过期不该让「看学校列表」也失败），
 *       受保护接口抛 {@code 1002} + HTTP 401</li>
 *   <li>无 token → 公共接口放行，受保护接口抛 {@code 1002} + HTTP 401</li>
 * </ol>
 *
 * <p>管理端接口（标 {@link AdminOnly}）额外校验：
 * token 的 {@code scope=admin}（用户 token 打管理接口 401）、管理员存在且启用（停用立即失效）、
 * {@link RequirePerm} 权限码。通过后写 {@link AdminContext}。
 *
 * <p>为什么不返回 null 身份让 Controller 自己判：一旦允许「principal 可能为 null」，
 * 每个新接口都要写一遍判空，漏写就是越权。让拦截器统一兜住。
 */
@Component
public class AuthInterceptor implements HandlerInterceptor {

    private static final Logger log = LoggerFactory.getLogger(AuthInterceptor.class);

    /** request attribute 键，参数解析器按它取值 */
    public static final String PRINCIPAL_ATTR = "cm.auth.principal";

    private static final String HEADER = "Authorization";
    private static final String PREFIX = "Bearer ";

    private final JwtUtil jwtUtil;
    private final TokenBlacklist tokenBlacklist;
    private final AdminMapper adminMapper;
    private final ObjectMapper objectMapper;

    public AuthInterceptor(JwtUtil jwtUtil, TokenBlacklist tokenBlacklist,
                           AdminMapper adminMapper, ObjectMapper objectMapper) {
        this.jwtUtil = jwtUtil;
        this.tokenBlacklist = tokenBlacklist;
        this.adminMapper = adminMapper;
        this.objectMapper = objectMapper;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if (!(handler instanceof HandlerMethod handlerMethod)) {
            // 静态资源、错误页等，不归这里管
            return true;
        }
        boolean publicApi = isPublicApi(handlerMethod);
        boolean adminOnly = isAdminOnly(handlerMethod);
        String token = extractToken(request);

        if (token == null) {
            if (publicApi) {
                return true;
            }
            throw new BizException(ErrorCode.UNAUTHORIZED);
        }

        AuthPrincipal principal;
        try {
            principal = jwtUtil.parse(token);
            // 已退出登录的 token：签名仍然合法，必须靠黑名单拦住
            if (tokenBlacklist.isRevoked(principal.jti())) {
                throw new BizException(ErrorCode.UNAUTHORIZED);
            }
        } catch (BizException e) {
            if (publicApi) {
                // 公共接口不因 token 失效而失败：清了本地 token 的用户仍能浏览学校与分类
                log.debug("公共接口携带了无效 token，已忽略：{}", request.getRequestURI());
                return true;
            }
            throw e;
        }

        if (adminOnly) {
            checkAdmin(handlerMethod, principal, request);
        } else if (!publicApi && principal.isAdmin()) {
            // 用户端接口拒绝 admin token，防横向越权（admin scope 不许打用户端接口）
            throw new BizException(ErrorCode.UNAUTHORIZED, "请使用用户端账号登录");
        }

        request.setAttribute(PRINCIPAL_ATTR, principal);
        return true;
    }

    /** scope=admin + 账号启用 + 权限码校验，通过后写 AdminContext */
    private void checkAdmin(HandlerMethod handlerMethod, AuthPrincipal principal,
                            HttpServletRequest request) {
        if (!principal.isAdmin()) {
            throw new BizException(ErrorCode.UNAUTHORIZED, "请使用管理端账号登录");
        }
        // uid 即 ct_admin.id（AdminService 登录时以 adminId 作 uid 签发）
        AdminWithRole admin = adminMapper.selectById(principal.uid().intValue());
        if (admin == null || admin.getStatus() != 0) {
            // token 未过期但账号已停用：立即失效
            throw new BizException(ErrorCode.UNAUTHORIZED);
        }
        Set<String> perms = parsePerms(admin.getPermJson());
        AdminContext ctx = new AdminContext(admin.getId(), admin.getUsername(), admin.getRealName(),
                admin.getRoleCode(), admin.getSchoolId(), perms);
        request.setAttribute(AdminContext.ATTR, ctx);

        RequirePerm requirePerm = handlerMethod.getMethodAnnotation(RequirePerm.class);
        if (requirePerm == null) {
            requirePerm = handlerMethod.getBeanType().getAnnotation(RequirePerm.class);
        }
        if (requirePerm != null && !ctx.hasPerm(requirePerm.value())) {
            throw new BizException(ErrorCode.ADMIN_FORBIDDEN);
        }
    }

    /** 解析 {@code ct_role.perm_json}（JSON 数组字符串）；损坏数据按无权限处理 */
    private Set<String> parsePerms(String permJson) {
        Set<String> perms = new HashSet<>();
        if (permJson == null || permJson.isBlank()) {
            return perms;
        }
        try {
            JsonNode node = objectMapper.readTree(permJson);
            if (node.isArray()) {
                node.forEach(n -> {
                    if (n.isTextual()) {
                        perms.add(n.asText());
                    }
                });
            }
        } catch (Exception e) {
            log.error("角色权限 JSON 解析失败，按无权限处理：{}", permJson, e);
        }
        return perms;
    }

    private boolean isPublicApi(HandlerMethod handlerMethod) {
        return handlerMethod.getMethodAnnotation(PublicApi.class) != null
                || handlerMethod.getBeanType().isAnnotationPresent(PublicApi.class);
    }

    private boolean isAdminOnly(HandlerMethod handlerMethod) {
        return handlerMethod.getMethodAnnotation(AdminOnly.class) != null
                || handlerMethod.getBeanType().isAnnotationPresent(AdminOnly.class);
    }

    /** 只认 {@code Authorization: Bearer xxx}，其它位置（query、body）一律不认 */
    private String extractToken(HttpServletRequest request) {
        String header = request.getHeader(HEADER);
        if (header == null || header.isBlank()) {
            return null;
        }
        if (!header.startsWith(PREFIX)) {
            return null;
        }
        String token = header.substring(PREFIX.length()).trim();
        return token.isEmpty() ? null : token;
    }
}
