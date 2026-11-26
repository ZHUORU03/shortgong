package com.campusmarket.app.web.auth;

import com.campusmarket.common.api.ErrorCode;
import com.campusmarket.common.exception.BizException;
import org.springframework.core.MethodParameter;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.method.support.ModelAndViewContainer;

import jakarta.servlet.http.HttpServletRequest;

/**
 * {@code @CurrentUser} 参数解析：从 request attribute 取 {@link AuthInterceptor} 放进去的身份。
 *
 * <p>取不到就抛 {@code 1002}——能走到这里说明拦截器已经放行，取不到只可能是
 * 「方法标了 {@link PublicApi} 却声明了 {@code @CurrentUser}」，这是编码错误，
 * 与其返回 null 让下游 NPE，不如立刻 401 暴露出来。
 */
public class CurrentUserArgumentResolver implements HandlerMethodArgumentResolver {

    @Override
    public boolean supportsParameter(MethodParameter parameter) {
        return parameter.hasParameterAnnotation(CurrentUser.class)
                && AuthPrincipal.class.equals(parameter.getParameterType());
    }

    @Override
    public Object resolveArgument(MethodParameter parameter,
                                  ModelAndViewContainer mavContainer,
                                  NativeWebRequest webRequest,
                                  WebDataBinderFactory binderFactory) {
        HttpServletRequest request = webRequest.getNativeRequest(HttpServletRequest.class);
        Object principal = request == null ? null : request.getAttribute(AuthInterceptor.PRINCIPAL_ATTR);
        if (principal instanceof AuthPrincipal authPrincipal) {
            return authPrincipal;
        }
        CurrentUser annotation = parameter.getParameterAnnotation(CurrentUser.class);
        if (annotation != null && !annotation.required()) {
            // 免鉴权接口的匿名访问，注入 null 是明确的契约（不是漏判）
            return null;
        }
        throw new BizException(ErrorCode.UNAUTHORIZED);
    }
}
