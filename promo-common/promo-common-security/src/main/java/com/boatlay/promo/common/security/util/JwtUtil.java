package com.boatlay.promo.common.security.util;

import com.boatlay.promo.common.core.exception.BizException;
import com.boatlay.promo.common.core.result.Code;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.ExpiredJwtException;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;

import java.nio.charset.StandardCharsets;
import java.util.Date;

/**
 * JWT 签发与解析工具。
 *
 * 职责边界：只做"签名 -> 字符串"与"字符串 -> Claims"两件事，
 * 不涉及 Spring 上下文，便于单元测试；由业务侧（promo-auth）负责装配与配置注入。
 *
 * 安全约定：HS256 对称签名，密钥至少 32 字节；任何解析失败统一抛
 * BizException(UNAUTHORIZED)，不向调用方泄露内部原因（防签名算法被探测）。
 */
public class JwtUtil {

    /** 签发者标识，防止别的服务签发的 token 被本系统接受 */
    private static final String ISSUER = "ai-promo-cloud";

    private final javax.crypto.SecretKey key;

    private final long ttlMillis;

    /**
     * @param secret    签名密钥，HS256 要求至少 32 字节（256 位）
     * @param ttlSeconds token 有效期（秒）
     */
    public JwtUtil(String secret, long ttlSeconds) {
        byte[] keyBytes = secret.getBytes(StandardCharsets.UTF_8);
        if (keyBytes.length < 32) {
            throw new IllegalArgumentException("JWT 密钥至少 32 字节，HS256 要求 256 位强度");
        }
        this.key = Keys.hmacShaKeyFor(keyBytes);
        this.ttlMillis = ttlSeconds * 1000L;
    }

    /**
     * 签发 token：userId 放 subject（标准声明），tenantId 放自定义 claim（多租户隔离用）。
     */
    public String generate(String userId, String tenantId) {
        long now = System.currentTimeMillis();
        return Jwts.builder()
                .subject(userId)
                .claim("tenantId", tenantId)
                .issuer(ISSUER)
                .issuedAt(new Date(now))
                .expiration(new Date(now + ttlMillis))
                .signWith(key)
                .compact();
    }

    /**
     * 解析并校验 token（签名、签发者、有效期），失败统一抛 BizException(UNAUTHORIZED)。
     */
    public Claims parse(String token) {
        try {
            return Jwts.parser()
                    .verifyWith(key)
                    .requireIssuer(ISSUER)
                    .build()
                    .parseSignedClaims(token)
                    .getPayload();
        } catch (ExpiredJwtException e) {
            throw new BizException(Code.UNAUTHORIZED, "登录已过期，请重新登录");
        } catch (JwtException | IllegalArgumentException e) {
            // 含签名不匹配、格式损坏、签发者不符等，不透传细节
            throw new BizException(Code.UNAUTHORIZED, "无效的登录凭证");
        }
    }

    /** 从 token 取用户 ID（会先做完整校验） */
    public String getUserId(String token) {
        return parse(token).getSubject();
    }

    /** 从 token 取租户 ID，多租户数据隔离的入口 */
    public String getTenantId(String token) {
        return parse(token).get("tenantId", String.class);
    }
}
