package com.boatlay.promo.sys.security;

import com.baomidou.mybatisplus.core.toolkit.StringUtils;
import com.boatlay.promo.common.core.exception.BizException;
import com.boatlay.promo.common.core.result.Code;
import com.boatlay.promo.sys.service.UserService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;

import java.util.Arrays;

/**
 * 接口权限拦截器：对标注 @RequiresPerms 的方法校验用户权限集合。
 * 身份取自网关透传的 X-User-Id，本服务只信 Header；未标注注解的接口直接放行，支持渐进式铺开。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class PermissionInterceptor implements HandlerInterceptor {

    private static final String HEADER_USER_ID = "X-User-Id";

    private final UserService userService;

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if (!(handler instanceof HandlerMethod handlerMethod)) {
            return true;
        }
        RequiresPerms requiresPerms = handlerMethod.getMethodAnnotation(RequiresPerms.class);
        if (requiresPerms == null) {
            return true;
        }

        String userIdHeader = request.getHeader(HEADER_USER_ID);
        if (StringUtils.isBlank(userIdHeader)) {
            throw new BizException(Code.UNAUTHORIZED, "缺少用户身份信息，请通过网关访问");
        }

        long userId;
        try {
            userId = Long.parseLong(userIdHeader);
        } catch (NumberFormatException e) {
            throw new BizException(Code.UNAUTHORIZED, "用户身份信息非法");
        }

        if (!userService.hasAnyPerms(userId, Arrays.asList(requiresPerms.value()))) {
            log.warn("权限校验未通过 userId={} path={} required={}", userId,
                    request.getRequestURI(), Arrays.toString(requiresPerms.value()));
            throw new BizException(Code.FORBIDDEN);
        }
        return true;
    }
}
