package com.boatlay.promo.gateway.filter;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.http.server.reactive.ServerHttpResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * 网关鉴权过滤器：校验 Bearer Token，通过后把用户身份透传给下游服务。
 *
 * WebFlux 响应式约束：filter 全程返回 Mono，不做任何阻塞 IO；
 * token 解析是纯 CPU 瞬时操作，直接内联执行。
 * 本模块不能依赖 promo-common-security（Servlet 栈冲突），故裸用 JJWT。
 */
@Component
public class AuthGlobalFilter implements GlobalFilter, Ordered {

    /**
     * 免登录白名单：前缀匹配。
     * /order/pay/notify 是支付平台外部发起的回调，平台不会持有本系统的 token，
     * 放行后由订单服务自己验签——白名单只免网关这一层，不免认证本身。
     */
    private static final List<String> WHITE_LIST = List.of("/auth/", "/order/pay/notify");

    /** 透传给下游的身份头：下游服务只信网关，绝不信任客户端自传的用户 ID */
    private static final String HEADER_USER_ID = "X-User-Id";
    private static final String HEADER_TENANT_ID = "X-Tenant-Id";

    private static final String UNAUTHORIZED_BODY =
            "{\"code\":401,\"message\":\"未登录或登录已过期\"}";

    private final SecretKey key;

    public AuthGlobalFilter(@Value("${promo.security.jwt-secret}") String secret) {
        this.key = Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        ServerHttpRequest request = exchange.getRequest();

        // CORS 预检请求没有 Authorization 头，直接放行
        if (request.getMethod() == HttpMethod.OPTIONS) {
            return chain.filter(exchange);
        }

        String path = request.getPath().value();
        if (WHITE_LIST.stream().anyMatch(path::startsWith)) {
            return chain.filter(exchange);
        }

        String authorization = request.getHeaders().getFirst(HttpHeaders.AUTHORIZATION);
        if (authorization == null || !authorization.startsWith("Bearer ")) {
            return unauthorized(exchange);
        }

        try {
            Claims claims = Jwts.parser()
                    .verifyWith(key)
                    .requireIssuer("ai-promo-cloud")
                    .build()
                    .parseSignedClaims(authorization.substring(7))
                    .getPayload();

            ServerHttpRequest mutated = request.mutate()
                    .header(HEADER_USER_ID, claims.getSubject())
                    .header(HEADER_TENANT_ID, claims.get("tenantId", String.class))
                    .build();
            return chain.filter(exchange.mutate().request(mutated).build());
        } catch (JwtException | IllegalArgumentException e) {
            return unauthorized(exchange);
        }
    }

    /** 校验失败：以流式方式写出与 Result 结构一致的 401 JSON */
    private Mono<Void> unauthorized(ServerWebExchange exchange) {
        ServerHttpResponse response = exchange.getResponse();
        response.setStatusCode(HttpStatus.UNAUTHORIZED);
        response.getHeaders().setContentType(MediaType.APPLICATION_JSON);
        byte[] bytes = UNAUTHORIZED_BODY.getBytes(StandardCharsets.UTF_8);
        return response.writeWith(Mono.just(response.bufferFactory().wrap(bytes)));
    }

    @Override
    public int getOrder() {
        // 优先级最高
        return -100;
    }
}
