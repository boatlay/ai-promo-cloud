package com.boatlay.promo.sys.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.core.toolkit.StringUtils;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.boatlay.promo.common.core.exception.BizException;
import com.boatlay.promo.common.core.result.Code;
import com.boatlay.promo.common.core.result.PageResult;
import com.boatlay.promo.sys.dto.AssignMenusRequest;
import com.boatlay.promo.sys.dto.RoleCreateRequest;
import com.boatlay.promo.sys.dto.TenantCreateRequest;
import com.boatlay.promo.sys.dto.TenantPageQuery;
import com.boatlay.promo.sys.dto.TenantProvisionVO;
import com.boatlay.promo.sys.dto.TenantVO;
import com.boatlay.promo.sys.dto.UserCreateRequest;
import com.boatlay.promo.sys.entity.Menu;
import com.boatlay.promo.sys.entity.Tenant;
import com.boatlay.promo.sys.mapper.MenuMapper;
import com.boatlay.promo.sys.mapper.TenantMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;

/**
 * 租户开通：把原来那段手工 SQL 三步（开租户 → 建内置身份角色 → 建管理员账号）收敛成一个事务接口。
 *
 * <p>tenant 与 sys_user 都在 promo_auth、sys_role/menu/user_role/role_menu 都在 promo_sys，
 * 二者同实例同数据源，靠 schema 前缀跨库访问，故本方法一个 {@code @Transactional} 即覆盖全部写入，
 * 任一步失败整体回滚，不留"有租户没角色"或"有账号没权限"的孤立脏数据。
 *
 * <p>仅平台运营（默认租户）可调用；给新租户建的是一整套可用后台：
 * 一个挂商家菜单模板的租户管理员角色 + 供自助注册落地的 MERCHANT/BUYER 身份 + 管理员账号。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class TenantService {

    /** 平台运营内置账号所在租户：只有它能开通新租户、查看全平台租户列表 */
    private static final String BUILTIN_TENANT_ID = "tenant_default";

    /** 单页上限：与用户、角色列表一致，避免一次把租户表拉穿 */
    private static final int MAX_PAGE_SIZE = 100;

    /** 平台治理权限前缀：菜单字典全局共享，商家模板与租户角色都不含这一段 */
    private static final String GOVERNANCE_PERM_PREFIX = "sys:menu:";

    /**
     * 类目写权限：类目已改为平台级共享的一份检索维度，商家删改会影响所有租户，
     * 故这三项只留给平台管理员，克隆给租户管理员的商家模板必须排除；goods:category:list 仍保留给商家看。
     */
    private static final Set<String> MERCHANT_TEMPLATE_EXCLUDE_PERMS = Set.of(
            "goods:category:create", "goods:category:update", "goods:category:delete");

    /** 租户管理员角色：挂商家菜单模板，拥有本租户的用户/角色分发与全部业务能力 */
    private static final String ROLE_TENANT_ADMIN = "TENANT_ADMIN";
    private static final String ROLE_TENANT_ADMIN_NAME = "租户管理员";

    /** 自助注册可选身份：与原手工三步一致，缺了它们该租户的注册接口绑不上角色 */
    private static final String ROLE_MERCHANT = "MERCHANT";
    private static final String ROLE_MERCHANT_NAME = "商家";
    private static final String ROLE_BUYER = "BUYER";
    private static final String ROLE_BUYER_NAME = "买家";

    private final TenantMapper tenantMapper;

    private final MenuMapper menuMapper;

    private final RoleService roleService;

    private final UserService userService;

    /**
     * 开通租户：查重编码 → 落 tenant → 建三类角色 → 给管理员角色克隆商家菜单模板 → 建管理员账号并绑定。
     * 全程单事务，跨 promo_auth 与 promo_sys 两库的写入一起提交或一起回滚。
     */
    @Transactional
    public TenantProvisionVO provision(String operatorTenantId, TenantCreateRequest request) {
        // 开通租户是平台级动作：@RequiresPerms 已保证只有内置超管进得来，这里再按租户兜一道，
        // 免得将来给哪个租户误发了 sys:tenant:create 权限就能自我开租户
        if (!BUILTIN_TENANT_ID.equals(operatorTenantId)) {
            throw new BizException(Code.FORBIDDEN, "仅平台运营可开通租户");
        }

        String tenantCode = request.getTenantCode().trim();
        Long exists = tenantMapper.selectCount(new LambdaQueryWrapper<Tenant>()
                .eq(Tenant::getTenantCode, tenantCode));
        if (exists > 0) {
            throw new BizException(Code.PARAM_INVALID, "租户编码已存在");
        }

        // 先算模板：查不到可分配菜单就直接失败，别开出一个没有权限骨架的空壳租户
        List<Long> templateMenuIds = loadMerchantMenuTemplate();

        Tenant tenant = new Tenant();
        tenant.setTenantCode(tenantCode);
        tenant.setTenantName(request.getTenantName());
        tenant.setStatus(1);
        tenant.setCreatedAt(LocalDateTime.now());
        tenant.setUpdatedAt(LocalDateTime.now());
        tenantMapper.insert(tenant);

        Long adminRoleId = roleService.create(tenantCode,
                buildRole(ROLE_TENANT_ADMIN, ROLE_TENANT_ADMIN_NAME, "开通接口自动创建的租户管理员角色"));
        roleService.create(tenantCode, buildRole(ROLE_MERCHANT, ROLE_MERCHANT_NAME, "自助注册身份：商家"));
        roleService.create(tenantCode, buildRole(ROLE_BUYER, ROLE_BUYER_NAME, "自助注册身份：买家"));

        // 管理员角色按商家模板授权；模板已排除 sys:menu:*，天然通过角色侧的治理菜单守卫
        AssignMenusRequest assignMenus = new AssignMenusRequest();
        assignMenus.setMenuIds(templateMenuIds);
        roleService.assignMenus(tenantCode, adminRoleId, assignMenus);

        UserCreateRequest adminRequest = new UserCreateRequest();
        adminRequest.setUsername(request.getAdminUsername());
        adminRequest.setPassword(request.getAdminPassword());
        adminRequest.setNickname(StringUtils.isBlank(request.getAdminNickname())
                ? request.getAdminUsername() : request.getAdminNickname());
        adminRequest.setRoleIds(List.of(adminRoleId));
        Long adminUserId = userService.create(tenantCode, adminRequest);

        log.info("开通租户 tenantCode={} tenantId={} adminUserId={} adminRoleId={} menuCount={}",
                tenantCode, tenant.getId(), adminUserId, adminRoleId, templateMenuIds.size());

        TenantProvisionVO vo = new TenantProvisionVO();
        vo.setTenantId(tenant.getId());
        vo.setTenantCode(tenantCode);
        vo.setTenantName(request.getTenantName());
        vo.setAdminUserId(adminUserId);
        vo.setAdminRoleId(adminRoleId);
        vo.setAssignedMenuCount(templateMenuIds.size());
        return vo;
    }

    /**
     * 租户分页：全平台商户列表，按创建时间倒序。
     *
     * <p>与开通同一口径——只有平台运营（默认租户）能看全量：这份列表跨所有租户，
     * 放开给租户管理员等于把平台商户盘子摊开给单个商家。权限码已由 @RequiresPerms 把关，
     * 这里再按租户兜一道，避免将来给哪个租户误发了 sys:tenant:create 就能翻别人的牌。
     *
     * <p>keyword 同时模糊匹配编码与名称；编码是运营最常拿来对数据的字段，
     * 名称是给不熟编码的人用的，两个都开才不用先猜该搜哪个。
     */
    public PageResult<TenantVO> page(String operatorTenantId, TenantPageQuery query) {
        if (!BUILTIN_TENANT_ID.equals(operatorTenantId)) {
            throw new BizException(Code.FORBIDDEN, "仅平台运营可查看租户列表");
        }

        int pageNum = Math.max(query.getPageNum(), 1);
        int pageSize = Math.min(Math.max(query.getPageSize(), 1), MAX_PAGE_SIZE);

        String keyword = StringUtils.isBlank(query.getKeyword()) ? null : query.getKeyword().trim();
        LambdaQueryWrapper<Tenant> wrapper = new LambdaQueryWrapper<Tenant>()
                .and(keyword != null, w -> w
                        .like(Tenant::getTenantCode, keyword)
                        .or()
                        .like(Tenant::getTenantName, keyword))
                .eq(query.getStatus() != null, Tenant::getStatus, query.getStatus())
                .orderByDesc(Tenant::getCreatedAt)
                .orderByDesc(Tenant::getId);

        IPage<Tenant> page = tenantMapper.selectPage(new Page<>(pageNum, pageSize), wrapper);
        List<TenantVO> records = page.getRecords().stream().map(source -> {
            TenantVO vo = new TenantVO();
            vo.setTenantId(source.getId());
            vo.setTenantCode(source.getTenantCode());
            vo.setTenantName(source.getTenantName());
            vo.setStatus(source.getStatus());
            vo.setCreatedAt(source.getCreatedAt());
            return vo;
        }).toList();

        log.info("租户分页查询 pageNum={} pageSize={} total={}", pageNum, pageSize, page.getTotal());
        return new PageResult<>(records, page.getTotal(), pageNum, pageSize);
    }

    /**
     * 商家菜单模板：全部启用中、且不属于平台治理（sys:menu:*）与类目写权限的菜单。
     * 含目录节点（perms 为空，仅用于菜单树渲染），不含"菜单管理"子树——那是全局字典治理权，
     * 放给任何租户管理员都等于给了改写所有租户权限树的能力；同样排除 goods:category 的增删改，
     * 因为类目是平台级共享的一份，商家改动会波及全平台，只把 goods:category:list 留给商家看。
     */
    private List<Long> loadMerchantMenuTemplate() {
        List<Menu> menus = menuMapper.selectList(new LambdaQueryWrapper<Menu>()
                .eq(Menu::getStatus, 1));
        List<Long> ids = menus.stream()
                .filter(menu -> StringUtils.isBlank(menu.getPerms())
                        || (!menu.getPerms().startsWith(GOVERNANCE_PERM_PREFIX)
                        && !MERCHANT_TEMPLATE_EXCLUDE_PERMS.contains(menu.getPerms())))
                .map(Menu::getId)
                .toList();
        if (ids.isEmpty()) {
            throw new BizException(Code.SYSTEM_ERROR, "菜单模板为空，无法开通租户");
        }
        return ids;
    }

    private RoleCreateRequest buildRole(String roleCode, String roleName, String remark) {
        RoleCreateRequest request = new RoleCreateRequest();
        request.setRoleCode(roleCode);
        request.setRoleName(roleName);
        request.setRemark(remark);
        return request;
    }
}
