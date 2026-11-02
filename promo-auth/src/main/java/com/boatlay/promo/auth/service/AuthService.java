package com.boatlay.promo.auth.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.boatlay.promo.auth.dto.LoginRequest;
import com.boatlay.promo.auth.dto.LoginVO;
import com.boatlay.promo.auth.dto.RegisterRequest;
import com.boatlay.promo.auth.entity.SysUser;
import com.boatlay.promo.auth.mapper.UserMapper;
import com.boatlay.promo.common.core.exception.BizException;
import com.boatlay.promo.common.core.result.Code;
import com.boatlay.promo.common.security.util.JwtUtil;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import io.jsonwebtoken.Claims;

import java.time.LocalDateTime;

/**
 * 登录认证：查用户 -> 比对密码 -> 签发 JWT。
 * 密码只做 BCrypt 单向比对，任何环节失败统一 401，不泄露"用户不存在"与"密码错误"的差别。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AuthService {

    private final UserMapper userMapper;

    /** 经 JwtConfig 注入的单例，签发与解析共用 */
    private final JwtUtil jwtUtil;

    /** BCrypt 每次加盐哈希，同类密文必不相同，比对靠算法不靠字符串相等 */
    private final PasswordEncoder passwordEncoder = new BCryptPasswordEncoder();

    public LoginVO login(LoginRequest request) {
        SysUser user = userMapper.selectOne(new LambdaQueryWrapper<SysUser>()
                .eq(SysUser::getUsername, request.getUsername()));

        if (user == null || !passwordEncoder.matches(request.getPassword(), user.getPassword())) {
            // 不区分两种失败，就是微课攻击者无法据此探测哪些用户名存在
            throw new BizException(Code.UNAUTHORIZED, "账号或密码错误");
        }
        if (user.getStatus() != 1) {
            throw new BizException(Code.FORBIDDEN, "账号已停用，请联系管理员");
        }

        // 与网关 AuthGlobalFilter 使用同一密钥、同一 issuer，两端才能互认
        String token = jwtUtil.generate(String.valueOf(user.getId()), user.getTenantId());

        log.info("登录成功 userId={} tenantId={}", user.getId(), user.getTenantId());

        LoginVO vo = new LoginVO();
        vo.setToken(token);
        vo.setUserId(user.getId());
        vo.setUsername(user.getUsername());
        vo.setNickname(user.getNickname());
        vo.setTenantId(user.getTenantId());
        return vo;
    }

    /**
     * 滑动续期：旧 token 验签通过（未过期）即换发新 token，同 userId/tenantId。
     * 简化版双 token：不存储 refreshToken，代价是旧 token 在原 TTL 内仍有效。
     */
    public String refresh(String token) {
        Claims claims = jwtUtil.parse(token);
        String newToken = jwtUtil.generate(
                claims.getSubject(), claims.get("tenantId", String.class));
        log.info("token 已续期 userId={}", claims.getSubject());
        return newToken;
    }

    /**
     * 登出：无状态架构下服务端无会话可销毁，token 依赖 TTL 自然失效，
     * 调用方（前端/客户端）清除本地 token 即完成登出。
     */
    public void logout() {
        log.info("登出请求，token 靠 TTL 自然过期");
    }

    /** 注册：用户名查重后落库，密码 BCrypt 哈希存储。 */
    public void register(RegisterRequest request) {
        Long exists = userMapper.selectCount(new LambdaQueryWrapper<SysUser>()
                .eq(SysUser::getUsername, request.getUsername()));
        if (exists > 0) {
            throw new BizException(Code.PARAM_INVALID, "用户名已存在");
        }

        SysUser user = new SysUser();
        user.setTenantId("tenant_default");
        user.setUsername(request.getUsername());
        user.setPassword(passwordEncoder.encode(request.getPassword()));
        user.setNickname(request.getNickname() == null
                ? request.getUsername() : request.getNickname());
        user.setStatus(1);
        user.setCreatedAt(LocalDateTime.now());
        user.setUpdatedAt(LocalDateTime.now());
        userMapper.insert(user);

        log.info("注册成功 userId={} username={}", user.getId(), user.getUsername());
    }
}
