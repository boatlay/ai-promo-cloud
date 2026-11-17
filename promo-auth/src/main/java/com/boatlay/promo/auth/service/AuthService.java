package com.boatlay.promo.auth.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.boatlay.promo.auth.dto.LoginRequest;
import com.boatlay.promo.auth.dto.LoginVO;
import com.boatlay.promo.auth.dto.RegisterRequest;
import com.boatlay.promo.auth.dto.TenantBriefVO;
import com.boatlay.promo.auth.entity.SysUser;
import com.boatlay.promo.auth.entity.Tenant;
import com.boatlay.promo.auth.mapper.RegisterRoleMapper;
import com.boatlay.promo.auth.mapper.TenantMapper;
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
import java.util.Arrays;
import java.util.List;
import java.util.Set;

/**
 * 登录认证：查用户 -> 比对密码 -> 签发 JWT。
 * 密码只做 BCrypt 单向比对，任何环节失败统一 401，不泄露"用户不存在"与"密码错误"的差别。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AuthService {

    /** 缺省租户：注册不传 tenantCode 时落这里，与存量账号、初始化 SQL 同一取值 */
    private static final String DEFAULT_TENANT_ID = "tenant_default";

    /** 自助注册允许选择的身份，其余角色一律不允许由注册接口发放 */
    private static final String ROLE_BUYER = "BUYER";
    private static final String ROLE_MERCHANT = "MERCHANT";
    private static final Set<String> SELF_SERVICE_ROLES = Set.of(ROLE_BUYER, ROLE_MERCHANT);

    private final UserMapper userMapper;

    private final TenantMapper tenantMapper;

    private final RegisterRoleMapper registerRoleMapper;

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

    /** 注册：先定租户、再查用户名是否重复，密码 BCrypt 哈希存储，并按所选身份绑定角色。 */
    public Long register(RegisterRequest request) {
        String tenantId = resolveTenantId(request.getTenantCode());

        Long exists = userMapper.selectCount(new LambdaQueryWrapper<SysUser>()
                .eq(SysUser::getUsername, request.getUsername()));
        if (exists > 0) {
            throw new BizException(Code.PARAM_INVALID, "用户名已存在");
        }

        SysUser user = new SysUser();
        user.setTenantId(tenantId);
        user.setUsername(request.getUsername());
        user.setPassword(passwordEncoder.encode(request.getPassword()));
        user.setNickname(request.getNickname() == null
                ? request.getUsername() : request.getNickname());
        user.setStatus(1);
        user.setCreatedAt(LocalDateTime.now());
        user.setUpdatedAt(LocalDateTime.now());
        userMapper.insert(user);

        bindSelfServiceRole(user, request.getRoleCode());

        log.info("注册成功 userId={} username={} tenantId={}", user.getId(), user.getUsername(), tenantId);
        return user.getId();
    }

    /**
     * 定租户：注册页传了 tenantCode 就要对上一个开通中的租户，空串同样按缺省处理。
     *
     * 不存在与已停用合成一句应答：分开回等于拿注册接口探测哪些租户开通过。
     * 这里不给自动建租户，开通是运营动作（要同时初始化角色和管理账号），
     * 让一个注册请求顺带开出孤立租户，反而留下比硬编码更难收拾的脏数据。
     */
    private String resolveTenantId(String tenantCode) {
        if (tenantCode == null || tenantCode.isBlank()) {
            return DEFAULT_TENANT_ID;
        }
        String normalized = tenantCode.trim();

        Long active = tenantMapper.selectCount(new LambdaQueryWrapper<Tenant>()
                .eq(Tenant::getTenantCode, normalized)
                .eq(Tenant::getStatus, 1));
        if (active == 0) {
            throw new BizException(Code.PARAM_INVALID, "租户不存在或已停用");
        }
        return normalized;
    }

    /**
     * 给新账号绑上自助身份。
     *
     * 白名单只有买家和商家：管理员、平台运营这类角色必须由后台分配，
     * 不能靠注册接口的入参拿到。传了白名单外的值一律降级为买家，
     * 而不是报错——注册成功但身份不生效比直接失败更难排查。
     */
    private void bindSelfServiceRole(SysUser user, String requestedRoleCode) {
        String normalized = requestedRoleCode == null ? "" : requestedRoleCode.trim().toUpperCase();
        String roleCode = SELF_SERVICE_ROLES.contains(normalized) ? normalized : ROLE_BUYER;

        Long roleId = registerRoleMapper.findRoleId(user.getTenantId(), roleCode);
        if (roleId == null) {
            // 角色表没初始化或该角色被停用，此时注册仍算成功，只是不带任何权限
            log.warn("注册绑角色失败：租户 {} 下没有启用中的角色 {}，userId={}",
                    user.getTenantId(), roleCode, user.getId());
            return;
        }
        registerRoleMapper.bindRole(user.getId(), roleId);
        log.info("注册已绑定身份 userId={} roleCode={} roleId={}", user.getId(), roleCode, roleId);
    }

    /**
     * 批量查商家名：给 C 端把商品/活动上的 tenantId 显示成"某某商家"。
     * 商品服务不该跨库读 promo_auth.tenant，商家名的归属就在本服务，这里只按编码回招牌信息。
     *
     * <p>入参是逗号分隔的租户编码，去空去重后一次 in 查回。查不到的编码自然不出现在结果里，
     * 前端按 tenantId 对不上就不显示，不必为"某个商家名没查到"专门报错。
     * 只回编码、名称、状态三项，账号相关的字段一概不带。
     */
    public List<TenantBriefVO> listTenantBrief(String codes) {
        if (codes == null || codes.isBlank()) {
            return List.of();
        }
        List<String> codeList = Arrays.stream(codes.split(","))
                .map(String::trim).filter(code -> !code.isEmpty()).distinct().toList();
        if (codeList.isEmpty()) {
            return List.of();
        }

        return tenantMapper.selectList(new LambdaQueryWrapper<Tenant>()
                        .in(Tenant::getTenantCode, codeList))
                .stream().map(tenant -> {
                    TenantBriefVO vo = new TenantBriefVO();
                    vo.setTenantCode(tenant.getTenantCode());
                    vo.setTenantName(tenant.getTenantName());
                    vo.setStatus(tenant.getStatus());
                    return vo;
                }).toList();
    }
}
