package com.boatlay.promo.common.core.config;

import com.alibaba.csp.sentinel.adapter.spring.webmvc.callback.BlockExceptionHandler;
import com.alibaba.csp.sentinel.slots.block.BlockException;
import com.boatlay.promo.common.core.result.Code;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.stereotype.Component;

/**
 * 服务侧限流兜底：接口被 Sentinel 拦下时返回与网关一致的 429 JSON。
 *
 * <p>不注册的话会走 Sentinel 默认处理，直接往响应流写一串错误文本，
 * 前端拿到的不是业务错误结构，解析失败会误报成系统异常。
 * 响应体与网关的兜底保持同一结构，调用方按 {@code code} 分支即可兼容两层限流。
 */
@Slf4j
@Component
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
public class SentinelBlockExceptionHandler implements BlockExceptionHandler {

    @Override
    public void handle(HttpServletRequest request, HttpServletResponse response,
                       BlockException cause) throws Exception {
        log.warn("接口触发限流: {} {}, rule={}", request.getMethod(), request.getRequestURI(),
                cause.getRule() == null ? "-" : cause.getRule().getClass().getSimpleName());
        response.setStatus(Code.TOO_MANY_REQUESTS.getCode());
        response.setContentType("application/json;charset=UTF-8");
        response.getWriter().write("{\"code\":429,\"message\":\"系统繁忙，请稍后重试\"}");
    }
}
