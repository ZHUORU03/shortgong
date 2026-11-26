package com.campusmarket.app.module.admin;

import com.campusmarket.app.web.admin.AdminContext;
import com.campusmarket.app.web.auth.JwtUtil;
import com.campusmarket.app.web.auth.TokenBlacklist;
import com.campusmarket.common.api.ErrorCode;
import com.campusmarket.common.exception.BizException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 管理端登录与身份（AD01~AD03）。
 *
 * <p><b>登录失败 5 次锁 15 分钟</b>：Redis 计数（{@code mk:admin:fail:{username}}），
 * 首次失败设 15 分钟 TTL，第 5 次失败抛 9002。Redis 挂了**不锁定**（fail-open）——
 * 锁定是防暴力破解，Redis 故障时不该把真实管理员也锁在门外；BCrypt 本身就是第一道防线（慢哈希）。
 *
 * <p><b>管理员 token 与用户 token 完全隔离</b>：scope=admin，uid 放 ct_admin.id。
 * 用户端接口在拦截器拒绝 admin token，管理端接口拒绝 user token。
 */
@Service
public class AdminService {

    private static final Logger log = LoggerFactory.getLogger(AdminService.class);

    private static final int MAX_FAIL = 5;
    private static final Duration LOCK_TTL = Duration.ofMinutes(15);
    private static final String FAIL_KEY = "mk:admin:fail:";

    /** 登录失败计数：INCR + 首次 EXPIRE 一个 Lua 脚本完成（避免两步留下永不过期的键） */
    private static final RedisScript<Long> INCR_WITH_TTL = new DefaultRedisScript<>("""
            local n = redis.call('INCR', KEYS[1])
            if n == 1 then redis.call('EXPIRE', KEYS[1], ARGV[1]) end
            return n
            """, Long.class);

    private final AdminMapper adminMapper;
    private final RoleMapper roleMapper;
    private final JwtUtil jwtUtil;
    private final TokenBlacklist tokenBlacklist;
    private final StringRedisTemplate redis;
    private final ObjectMapper objectMapper;
    private final AdminLogMapper adminLogMapper;
    private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder();

    public AdminService(AdminMapper adminMapper, RoleMapper roleMapper, JwtUtil jwtUtil,
                        TokenBlacklist tokenBlacklist, StringRedisTemplate redis,
                        ObjectMapper objectMapper, AdminLogMapper adminLogMapper) {
        this.adminMapper = adminMapper;
        this.roleMapper = roleMapper;
        this.jwtUtil = jwtUtil;
        this.tokenBlacklist = tokenBlacklist;
        this.redis = redis;
        this.objectMapper = objectMapper;
        this.adminLogMapper = adminLogMapper;
    }

    // ---------------------------------------------------------------- AD01 登录

    public AdminVO.LoginResult login(String username, String password, String ip) {
        String key = FAIL_KEY + username;
        // 先查锁定：连续失败未释放时，哪怕密码对了也拒（防「锁定期间爆破正确密码」）
        try {
            String failRaw = redis.opsForValue().get(key);
            if (failRaw != null && Integer.parseInt(failRaw) >= MAX_FAIL) {
                throw new BizException(ErrorCode.ADMIN_LOCKED);
            }
        } catch (BizException e) {
            throw e;
        } catch (Exception e) {
            log.warn("查询登录失败计数失败（不锁定） username={}", username, e);
        }

        AdminWithRole admin = adminMapper.selectByUsername(username);
        if (admin == null || !encoder.matches(password == null ? "" : password, admin.getPassword())) {
            recordFailure(key);
            throw new BizException(ErrorCode.ADMIN_LOGIN_FAILED);
        }
        if (admin.getStatus() != 0) {
            throw new BizException(ErrorCode.ADMIN_LOGIN_FAILED, "账号已停用");
        }

        // 登录成功清零失败计数
        try {
            redis.delete(key);
        } catch (Exception e) {
            log.warn("清除登录失败计数失败（忽略） username={}", username, e);
        }
        adminMapper.touchLogin(admin.getId(), ip);

        String token = jwtUtil.issue(admin.getId(), admin.getSchoolId(), JwtUtil.SCOPE_ADMIN);
        log.info("管理员登录 id={} username={} ip={}", admin.getId(), username, ip);
        return new AdminVO.LoginResult(token, jwtUtil.ttlSeconds(),
                new AdminVO.AdminInfo(String.valueOf(admin.getId()), admin.getUsername(),
                        admin.getRealName(), admin.getRoleCode(),
                        admin.getSchoolId() == null ? null : String.valueOf(admin.getSchoolId()),
                        parsePerms(admin.getPermJson())));
    }

    // ---------------------------------------------------------------- AD02 退出

    public void logout(com.campusmarket.app.web.auth.AuthPrincipal principal) {
        tokenBlacklist.revoke(principal);
    }

    // ---------------------------------------------------------------- AD03 我的信息

    public AdminVO.AdminInfo me(Integer adminId) {
        AdminWithRole admin = adminMapper.selectById(adminId);
        if (admin == null) {
            throw new BizException(ErrorCode.UNAUTHORIZED);
        }
        return new AdminVO.AdminInfo(String.valueOf(admin.getId()), admin.getUsername(),
                admin.getRealName(), admin.getRoleCode(),
                admin.getSchoolId() == null ? null : String.valueOf(admin.getSchoolId()),
                parsePerms(admin.getPermJson()));
    }

    // ---------------------------------------------------------------- 权限与留痕

    /** 解析角色 perm_json；损坏按空集（无权限）处理 */
    public Set<String> parsePerms(String permJson) {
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

    /** 管理端角色菜单（按角色码映射；前端按 perms 控制按钮，menus 是导航结构） */
    public List<AdminVO.MenuItem> menus(String roleCode) {
        List<AdminVO.MenuItem> menus = new ArrayList<>();
        menus.add(new AdminVO.MenuItem("dashboard", "工作台", "/dashboard"));
        menus.add(new AdminVO.MenuItem("school", "学校管理", "/schools"));
        menus.add(new AdminVO.MenuItem("category", "分类管理", "/categories"));
        menus.add(new AdminVO.MenuItem("product", "商品审核", "/products"));
        menus.add(new AdminVO.MenuItem("order", "订单管理", "/orders"));
        menus.add(new AdminVO.MenuItem("refund", "退款仲裁", "/refunds"));
        menus.add(new AdminVO.MenuItem("settlement", "结算管理", "/settlements"));
        menus.add(new AdminVO.MenuItem("wanted", "求购管理", "/wanted"));
        menus.add(new AdminVO.MenuItem("config", "参数配置", "/configs"));
        menus.add(new AdminVO.MenuItem("log", "操作日志", "/logs"));
        if ("SUPER_ADMIN".equals(roleCode)) {
            menus.add(new AdminVO.MenuItem("admin", "管理员", "/admins"));
            menus.add(new AdminVO.MenuItem("role", "角色权限", "/roles"));
        }
        return menus;
    }

    /**
     * 写操作留痕（FR-710）。失败只 ERROR 不抛——业务动作已生效，回滚日志反而制造状态不一致。
     */
    public void log(AdminContext admin, String action, String targetType, Long targetId,
                    Object before, Object after, String ip, String ua) {
        try {
            adminLogMapper.insert(admin.adminId(), action, targetType, targetId,
                    toJson(before), toJson(after), ip, ua);
        } catch (Exception e) {
            log.error("后台操作留痕失败（业务已生效，须人工补查）admin={} action={} target={}/{}/{}",
                    admin.adminId(), action, targetType, targetId, e.getMessage(), e);
        }
    }

    private void recordFailure(String key) {
        try {
            Long fails = redis.execute(INCR_WITH_TTL, List.of(key), String.valueOf(LOCK_TTL.toSeconds()));
            if (fails != null && fails >= MAX_FAIL) {
                log.warn("管理员登录连错 {} 次，锁定 username={}", fails, key);
            }
        } catch (Exception e) {
            log.warn("记录登录失败失败（不锁定） key={}", key, e);
        }
    }

    private String toJson(Object value) {
        if (value == null) {
            return null;
        }
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception e) {
            return null;
        }
    }
}
