package com.boatlay.promo.auth.controller;

import com.boatlay.promo.auth.dto.LoginRequest;
import com.boatlay.promo.auth.dto.LoginVO;
import com.boatlay.promo.auth.dto.RegisterRequest;
import com.boatlay.promo.auth.dto.TenantBriefVO;
import com.boatlay.promo.auth.service.AuthService;
import com.boatlay.promo.common.core.result.Result;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpHeaders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 认证接口：登录签发 token、注册、刷新。
 * 路径以 /auth 开头，与网关白名单前缀保持一致。
 */
@Slf4j
@RestController
@RequestMapping("/auth")
@RequiredArgsConstructor
public class AuthController {

    private final AuthService authService;

    /**
     * 登录：校验用户名密码，成功返回访问凭证与当前身份。
     * 200    成功，data 为 { token, userId, username, nickname, tenantId }
     * 401    账号或密码错误
     */
    @PostMapping("/login")
    public Result<LoginVO> login(@Valid @RequestBody LoginRequest request) {
        return Result.ok(authService.login(request));
    }

    /**
     * 续期：旧 token（未过期）换发新 token。
     * 200    成功，data 为新 token
     * 401    旧 token 无效或已过期
     */
    @PostMapping("/refresh")
    public Result<String> refresh(
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization) {
        if (authorization == null || !authorization.startsWith("Bearer ")) {
            return Result.fail(401, "未登录或登录已过期");
        }
        return Result.ok(authService.refresh(authorization.substring(7)));
    }

    /**
     * 登出：无状态架构，服务端无会话可销毁，客户端清除本地 token 即生效。
     * 200    成功
     */
    @PostMapping("/logout")
    public Result<Void> logout() {
        authService.logout();
        return Result.ok();
    }

    /**
     * 注册：当前开放注册到默认租户，生产环境需加邀请码/审核。
     * 入参 roleCode 可选，只接受 BUYER / MERCHANT，缺省按 BUYER 绑定。
     * 200    成功，data 为新用户 ID（雪花 ID，序列化为字符串）
     * 400    参数非法或用户名已存在
     */
    @PostMapping("/register")
    public Result<Long> register(@Valid @RequestBody RegisterRequest request) {
        return Result.ok(authService.register(request));
    }

    /**
     * 批量查商家名：C 端按商品/活动上的 tenantId 换取"某某商家"，只回编码、名称、状态。
     * codes 为逗号分隔的租户编码，登录即可访问（本前缀在网关白名单内，招牌信息不敏感）。
     * 200    成功，data 为商家名数组；查不到的编码不在结果里
     */
    @GetMapping("/tenants")
    public Result<List<TenantBriefVO>> tenants(@RequestParam(required = false) String codes) {
        return Result.ok(authService.listTenantBrief(codes));
    }
}
