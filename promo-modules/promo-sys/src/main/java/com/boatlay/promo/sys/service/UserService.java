package com.boatlay.promo.sys.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.core.toolkit.StringUtils;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.boatlay.promo.common.core.exception.BizException;
import com.boatlay.promo.common.core.result.Code;
import com.boatlay.promo.common.core.result.PageResult;
import com.boatlay.promo.common.security.perm.PermChecker;
import com.boatlay.promo.sys.cache.PermCacheService;
import com.boatlay.promo.sys.dto.AssignRolesRequest;
import com.boatlay.promo.sys.dto.MenuTreeNodeVO;
import com.boatlay.promo.sys.dto.RoleVO;
import com.boatlay.promo.sys.dto.UserCreateRequest;
import com.boatlay.promo.sys.dto.UserPageQuery;
import com.boatlay.promo.sys.dto.UserUpdateRequest;
import com.boatlay.promo.sys.dto.UserVO;
import com.boatlay.promo.sys.entity.Menu;
import com.boatlay.promo.sys.entity.Role;
import com.boatlay.promo.sys.entity.RoleMenu;
import com.boatlay.promo.sys.entity.SysUser;
import com.boatlay.promo.sys.entity.UserRole;
import com.boatlay.promo.sys.mapper.MenuMapper;
import com.boatlay.promo.sys.mapper.RoleMapper;
import com.boatlay.promo.sys.mapper.RoleMenuMapper;
import com.boatlay.promo.sys.mapper.UserMapper;
import com.boatlay.promo.sys.mapper.UserRoleMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.BeanUtils;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 用户管理：系统用户（平台运营与各租户管理员）的增删改查与角色分配。
 * sys_user 带 tenant_id：管理端接口一律按 X-Tenant-Id 圈定，一个租户只管自己的用户，
 * 跨租户的用户与其绑定的角色都按"不存在/无效"处理；用户名保持全局唯一（登录身份跨平台唯一）。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class UserService implements PermChecker {

    /** 单页上限：防止调用方传超大 pageSize 变相拉全表 */
    private static final int MAX_PAGE_SIZE = 100;

    /** 内置管理员用户ID，禁止删除 */
    private static final long ADMIN_USER_ID = 1L;

    /** 内置超管角色编码：平台运营短路标识，仅默认租户下的该编码生效，且禁止经接口新建 */
    private static final String SUPER_ADMIN_ROLE_CODE = "SUPER_ADMIN";

    /** 平台运营内置账号所在租户：只有这里的 SUPER_ADMIN 才吃 "*" 短路 */
    private static final String BUILTIN_TENANT_ID = "tenant_default";

    private final UserMapper userMapper;

    private final RoleMapper roleMapper;

    private final UserRoleMapper userRoleMapper;

    private final RoleMenuMapper roleMenuMapper;

    private final MenuMapper menuMapper;

    private final MenuService menuService;

    private final PermCacheService permCacheService;

    /** BCrypt 每次加盐哈希，同类密文必不相同，比对靠算法不靠字符串相等 */
    private final PasswordEncoder passwordEncoder = new BCryptPasswordEncoder();

    public PageResult<UserVO> page(String tenantId, UserPageQuery query) {
        int pageNum = Math.max(query.getPageNum(), 1);
        int pageSize = Math.min(Math.max(query.getPageSize(), 1), MAX_PAGE_SIZE);

        LambdaQueryWrapper<SysUser> wrapper = new LambdaQueryWrapper<SysUser>()
                // select 显式排除 password 列：密码哈希不出库，VO 里也没有该字段，双保险
                .select(SysUser.class, f -> !"password".equals(f.getColumn()))
                .eq(SysUser::getTenantId, tenantId)
                .like(StringUtils.isNotBlank(query.getUsername()),
                        SysUser::getUsername, query.getUsername())
                .eq(query.getStatus() != null, SysUser::getStatus, query.getStatus())
                .orderByDesc(SysUser::getCreatedAt);

        IPage<SysUser> page = userMapper.selectPage(new Page<>(pageNum, pageSize), wrapper);
        List<UserVO> records = page.getRecords().stream().map(source -> {
            UserVO vo = new UserVO();
            BeanUtils.copyProperties(source, vo);
            return vo;
        }).toList();

        log.info("用户分页查询 pageNum={} pageSize={} total={}", pageNum, pageSize, page.getTotal());
        return new PageResult<>(records, page.getTotal(), pageNum, pageSize);
    }

    /** 创建用户：用户名查重后落库到 X-Tenant-Id 指定租户，密码 BCrypt 哈希，可同时分配初始角色。 */
    @Transactional
    public Long create(String tenantId, UserCreateRequest request) {
        Long exists = userMapper.selectCount(new LambdaQueryWrapper<SysUser>()
                .eq(SysUser::getUsername, request.getUsername()));
        if (exists > 0) {
            throw new BizException(Code.PARAM_INVALID, "用户名已存在");
        }
        // 初始角色先校验归属：否则可以给本租户新建的用户直接挂上别的租户、甚至内置 SUPER_ADMIN 角色
        validateRolesAssignable(tenantId, request.getRoleIds());

        SysUser user = new SysUser();
        user.setTenantId(tenantId);
        user.setUsername(request.getUsername());
        user.setPassword(passwordEncoder.encode(request.getPassword()));
        user.setNickname(StringUtils.isBlank(request.getNickname())
                ? request.getUsername() : request.getNickname());
        user.setStatus(1);
        user.setCreatedAt(LocalDateTime.now());
        user.setUpdatedAt(LocalDateTime.now());
        userMapper.insert(user);

        replaceRoles(user.getId(), request.getRoleIds());

        log.info("创建用户 userId={} username={}", user.getId(), user.getUsername());
        return user.getId();
    }

    /** 修改用户：只更新昵称与状态，密码不在此流程内；只动本租户的用户。 */
    public void update(String tenantId, Long id, UserUpdateRequest request) {
        SysUser user = requireUser(id, tenantId);
        user.setNickname(request.getNickname());
        user.setStatus(Integer.valueOf(request.getStatus()));
        user.setUpdatedAt(LocalDateTime.now());
        userMapper.updateById(user);

        log.info("修改用户 userId={} status={}", id, request.getStatus());
    }

    /** 删除用户：连带清理角色关联，内置管理员禁止删除；只删本租户的用户。 */
    @Transactional
    public void delete(String tenantId, Long id) {
        if (id == ADMIN_USER_ID) {
            throw new BizException(Code.FORBIDDEN, "内置管理员不可删除");
        }
        SysUser user = requireUser(id, tenantId);

        userMapper.deleteById(id);
        userRoleMapper.delete(new LambdaQueryWrapper<UserRole>()
                .eq(UserRole::getUserId, id));
        // 清除缓存残留：用户已删除不会再回源，只可能留下旧 key 占存
        permCacheService.evictByUserId(id);

        log.info("删除用户 userId={} username={}", id, user.getUsername());
    }

    /**
     * 分配角色：全量覆盖式，先校验目标角色均存在、未停用且属于本租户，
     * 再删旧关联插新关联，两步在同一事务内保证一致性。
     * 限定租户是防越权的关键：否则能给本租户用户绑上内置 SUPER_ADMIN 等平台级角色。
     */
    @Transactional
    public void assignRoles(String tenantId, Long userId, AssignRolesRequest request) {
        requireUser(userId, tenantId);
        List<Long> roleIds = request.getRoleIds();

        validateRolesAssignable(tenantId, roleIds);

        replaceRoles(userId, roleIds);
        // 授权变更即时生效：清掉旧权限缓存，避免在 TTL 内继续放行
        permCacheService.evictByUserId(userId);
        log.info("分配角色 userId={} roleIds={}", userId, roleIds);
    }

    /** 查询用户已分配的角色列表；只查本租户的用户。 */
    public List<RoleVO> listUserRoles(String tenantId, Long userId) {
        requireUser(userId, tenantId);

        List<Long> roleIds = userRoleMapper.selectList(new LambdaQueryWrapper<UserRole>()
                        .eq(UserRole::getUserId, userId)).stream()
                .map(UserRole::getRoleId)
                .toList();
        if (roleIds.isEmpty()) {
            return List.of();
        }

        return roleMapper.selectBatchIds(roleIds).stream().map(role -> {
            RoleVO vo = new RoleVO();
            BeanUtils.copyProperties(role, vo);
            return vo;
        }).toList();
    }

    /**
     * 查询用户菜单树：取正常角色的菜单并集去重后组装，
     * 停用角色与停用菜单不参与，保证"停用即失效"；只查本租户的用户。
     */
    public List<MenuTreeNodeVO> listUserMenus(String tenantId, Long userId) {
        return menuService.assembleTree(loadUserMenus(tenantId, userId));
    }

    /**
     * 查询用户权限标识集合，供前端按钮级控制。
     *
     * <p>与接口鉴权、内部权限接口同一口径：走缓存、超管返回哨兵集合。
     * 只从菜单授权里捞 perms 看着更"准"，实则与鉴权脱节——鉴权侧对超管是哨兵短路，
     * 一旦新加的菜单忘了补授权，就会出现接口能调、页面上的按钮却全被藏起来。
     * 排序是为了让前端拿到的数组稳定，缓存未命中回源时集合本身无序。
     */
    public List<String> listUserPerms(String tenantId, Long userId) {
        requireUser(userId, tenantId);
        return resolvePerms(userId).stream().sorted().toList();
    }

    /**
     * 判断用户是否拥有任一指定权限：供接口鉴权调用。
     * 权限集合走 Redis 缓存（未命中回源并回填），命中后内存内完成比对；
     * 用户不存在或无权限统一不通过，不暴露具体原因。
     */
    @Override
    public boolean hasAnyPerms(Long userId, Collection<String> requiredPerms) {
        return PermChecker.matches(resolvePerms(userId), requiredPerms);
    }

    /**
     * 解析用户权限集合：缓存优先，未命中回源并回填；超管返回哨兵集合。
     * 本服务鉴权与内部权限接口共用同一口径。
     */
    public Set<String> resolvePerms(Long userId) {
        return permCacheService.getOrLoad(userId, () -> loadPerms(userId));
    }

    /**
     * 权限回源查询：用户 → 正常角色 → 菜单授权 → 正常菜单的 perms 去重；
     * 平台运营内置账号（默认租户下的 SUPER_ADMIN）返回哨兵集合，不依赖授权数据。
     */
    private Set<String> loadPerms(Long userId) {
        List<Long> roleIds = userRoleMapper.selectList(new LambdaQueryWrapper<UserRole>()
                        .eq(UserRole::getUserId, userId)).stream()
                .map(UserRole::getRoleId)
                .toList();
        if (roleIds.isEmpty()) {
            return Set.of();
        }

        List<Role> roles = roleMapper.selectList(new LambdaQueryWrapper<Role>()
                .in(Role::getId, roleIds)
                .eq(Role::getStatus, 1));
        if (roles.isEmpty()) {
            return Set.of();
        }
        // 超级短路只留给平台运营内置账号：限定默认租户下的 SUPER_ADMIN。
        // 租户管理员一律走下面的显式菜单授权，避免给某租户发一个 SUPER_ADMIN 就把它抬成全平台越权账号
        if (roles.stream().anyMatch(role -> SUPER_ADMIN_ROLE_CODE.equals(role.getRoleCode())
                && BUILTIN_TENANT_ID.equals(role.getTenantId()))) {
            return Set.of(PermChecker.ALL_PERMS);
        }

        List<Long> menuIds = roleMenuMapper.selectList(new LambdaQueryWrapper<RoleMenu>()
                        .in(RoleMenu::getRoleId, roles.stream().map(Role::getId).toList())).stream()
                .map(RoleMenu::getMenuId)
                .distinct()
                .toList();
        if (menuIds.isEmpty()) {
            return Set.of();
        }

        return menuMapper.selectList(new LambdaQueryWrapper<Menu>()
                        .in(Menu::getId, menuIds)
                        .eq(Menu::getStatus, 1)).stream()
                .map(Menu::getPerms)
                .filter(StringUtils::isNotBlank)
                .collect(Collectors.toSet());
    }

    /** 加载用户的正常菜单：用户 → 正常角色 → 菜单授权 → 正常菜单，按同级排序返回。 */
    private List<Menu> loadUserMenus(String tenantId, Long userId) {
        requireUser(userId, tenantId);

        List<Long> roleIds = userRoleMapper.selectList(new LambdaQueryWrapper<UserRole>()
                        .eq(UserRole::getUserId, userId)).stream()
                .map(UserRole::getRoleId)
                .toList();
        if (roleIds.isEmpty()) {
            return List.of();
        }

        List<Long> validRoleIds = roleMapper.selectList(new LambdaQueryWrapper<Role>()
                        .in(Role::getId, roleIds)
                        .eq(Role::getStatus, 1)).stream()
                .map(Role::getId)
                .toList();
        if (validRoleIds.isEmpty()) {
            return List.of();
        }

        List<Long> menuIds = roleMenuMapper.selectList(new LambdaQueryWrapper<RoleMenu>()
                        .in(RoleMenu::getRoleId, validRoleIds)).stream()
                .map(RoleMenu::getMenuId)
                .distinct()
                .toList();
        if (menuIds.isEmpty()) {
            return List.of();
        }

        return menuMapper.selectList(new LambdaQueryWrapper<Menu>()
                .in(Menu::getId, menuIds)
                .eq(Menu::getStatus, 1)
                .orderByAsc(Menu::getSort)
                .orderByAsc(Menu::getId));
    }

    /** 角色关联全量替换：先清空旧关联，再逐条插入新关联（去重防联合主键冲突）。 */
    private void replaceRoles(Long userId, List<Long> roleIds) {
        userRoleMapper.delete(new LambdaQueryWrapper<UserRole>()
                .eq(UserRole::getUserId, userId));
        if (roleIds == null || roleIds.isEmpty()) {
            return;
        }

        new LinkedHashSet<>(roleIds).forEach(roleId -> {
            UserRole userRole = new UserRole();
            userRole.setUserId(userId);
            userRole.setRoleId(roleId);
            userRoleMapper.insert(userRole);
        });
    }

    /**
     * 用户存在性校验：后续操作的前置条件，不存在直接抛 400。
     * 别的租户的用户同样答"用户不存在"，与商品、类目、角色同一口径，不开放跨租户存在性探测。
     */
    private SysUser requireUser(Long id, String tenantId) {
        SysUser user = userMapper.selectById(id);
        if (user == null || !Objects.equals(user.getTenantId(), tenantId)) {
            throw new BizException(Code.PARAM_INVALID, "用户不存在");
        }
        return user;
    }

    /**
     * 可分配角色校验：非空时逐条核对角色存在、未停用且属于本租户。
     * 跨租户的角色不计数，会因数量对不上被拒，堵死把别的租户（尤其内置 SUPER_ADMIN）角色绑给自己用户的口子。
     */
    private void validateRolesAssignable(String tenantId, List<Long> roleIds) {
        if (roleIds == null || roleIds.isEmpty()) {
            return;
        }
        Set<Long> distinctIds = new LinkedHashSet<>(roleIds);
        Long validCount = roleMapper.selectCount(new LambdaQueryWrapper<Role>()
                .in(Role::getId, distinctIds)
                .eq(Role::getStatus, 1)
                .eq(Role::getTenantId, tenantId));
        if (validCount != distinctIds.size()) {
            throw new BizException(Code.PARAM_INVALID, "存在无效或已停用的角色");
        }
    }
}
