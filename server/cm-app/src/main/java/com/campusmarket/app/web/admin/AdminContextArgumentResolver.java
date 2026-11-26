package com.campusmarket.app.web.admin;

import org.springframework.core.MethodParameter;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.method.support.ModelAndViewContainer;

import jakarta.servlet.http.HttpServletRequest;

/**
 * {@code @AdminContext} 参数解析器：管理端 Controller 直接声明
 * {@code list(@AdminContext AdminContext admin, ...)} 拿到管理员上下文。
 *
 * <p>必须搭配 {@code @AdminOnly} 使用（拦截器先跑、写入 attribute，这里才取得到）。
 */
public class AdminContextArgumentResolver implements HandlerMethodArgumentResolver {

    @Override
    public boolean supportsParameter(MethodParameter parameter) {
        return parameter.hasParameterAnnotation(AdminContextResolver.class)
                && parameter.getParameterType().equals(AdminContext.class);
    }

    @Override
    public Object resolveArgument(MethodParameter parameter, ModelAndViewContainer mavContainer,
                                  NativeWebRequest webRequest, WebDataBinderFactory binderFactory) {
        HttpServletRequest request = webRequest.getNativeRequest(HttpServletRequest.class);
        Object ctx = request == null ? null : request.getAttribute(AdminContext.ATTR);
        if (ctx == null) {
            // 拦截器没写入说明没过管理端校验；这里抛错兜底，绝不允许 null 走进业务
            throw new com.campusmarket.common.exception.BizException(
                    com.campusmarket.common.api.ErrorCode.UNAUTHORIZED);
        }
        return ctx;
    }
}
