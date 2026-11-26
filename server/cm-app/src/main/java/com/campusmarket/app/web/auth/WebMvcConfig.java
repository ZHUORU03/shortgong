package com.campusmarket.app.web.auth;

import com.campusmarket.app.web.admin.AdminContextArgumentResolver;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.util.List;

/**
 * 鉴权拦截器与参数解析器的注册点。
 *
 * <p>排除项都是「不是业务接口」的路径：
 * <ul>
 *   <li>{@code /actuator/**}：容器健康检查，不能要求 token（要 token 就成了「依赖应用正常才健康」）</li>
 *   <li>{@code /v3/api-docs/**}、{@code /swagger-ui/**}：只在 dev/test 暴露</li>
 *   <li>{@code /error}：Spring 的错误转发路径，拦它会把 404 变成 401</li>
 * </ul>
 */
@Configuration
public class WebMvcConfig implements WebMvcConfigurer {

    private final AuthInterceptor authInterceptor;

    public WebMvcConfig(AuthInterceptor authInterceptor) {
        this.authInterceptor = authInterceptor;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(authInterceptor)
                .addPathPatterns("/**")
                .excludePathPatterns(
                        "/actuator/**",
                        "/v3/api-docs/**",
                        "/swagger-ui/**",
                        "/swagger-ui.html",
                        "/error"
                );
    }

    @Override
    public void addArgumentResolvers(List<HandlerMethodArgumentResolver> resolvers) {
        resolvers.add(new CurrentUserArgumentResolver());
        resolvers.add(new AdminContextArgumentResolver());
    }
}
