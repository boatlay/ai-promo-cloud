package com.boatlay.promo.sys.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.core.toolkit.StringUtils;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.boatlay.promo.common.core.exception.BizException;
import com.boatlay.promo.common.core.result.Code;
import com.boatlay.promo.common.core.result.PageResult;
import com.boatlay.promo.sys.cache.PermCacheService;
import com.boatlay.promo.sys.dto.AssignMenusRequest;
import com.boatlay.promo.sys.dto.RoleCreateRequest;
import com.boatlay.promo.sys.dto.RolePageQuery;
import com.boatlay.promo.sys.dto.RoleUpdateRequest;
import com.boatlay.promo.sys.dto.RoleVO;
import com.boatlay.promo.sys.entity.Menu;
import com.boatlay.promo.sys.entity.Role;
import com.boatlay.promo.sys.entity.RoleMenu;
import com.boatlay.promo.sys.entity.UserRole;
import com.boatlay.promo.sys.mapper.MenuMapper;
import com.boatlay.promo.sys.mapper.RoleMapper;
import com.boatlay.promo.sys.mapper.RoleMenuMapper;
import com.boatlay.promo.sys.mapper.UserRoleMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.BeanUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 角色管理：RBAC 中枢，上连用户（sys_user_role），下连菜单（sys_role_menu）。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RoleService {

    /** 单页上限：与用户列表保持同一约定 */
    private static final int MAX_PAGE_SIZE = 100;

    /** 内置超级管理员角色ID，禁止删除 */
    private static final long BUILTIN_ROLE_ID = 1L;

    /** 多租户尚未开放注册流程，当前只存在默认租户，与用户管理保持同一取值 */
    private static final String DEFAULT_TENANT_ID = "tenant_default";

    private final RoleMapper roleMapper;

    private final UserRoleMapper userRoleMapper;

    private final RoleMenuMapper roleMenuMapper;

    private final MenuMapper menuMapper;

    private final PermCacheService permCacheService;

    public PageResult<RoleVO> page(RolePageQuery query) {
        int pageNum = Math.max(query.getPageNum(), 1);
        int pageSize = Math.min(Math.max(query.getPageSize(), 1), MAX_PAGE_SIZE);

        LambdaQueryWrapper<Role> wrapper = new LambdaQueryWrapper<Role>()
                .like(StringUtils.isNotBlank(query.getRoleName()),
                        Role::getRoleName, query.getRoleName())
                .eq(query.getStatus() != null, Role::getStatus, query.getStatus())
                .orderByDesc(Role::getCreatedAt);

        IPage<Role> page = roleMapper.selectPage(new Page<>(pageNum, pageSize), wrapper);
        List<RoleVO> records = page.getRecords().stream().map(this::toVO).toList();

        log.info("角色分页查询 pageNum={} pageSize={} total={}", pageNum, pageSize, page.getTotal());
        return new PageResult<>(records, page.getTotal(), pageNum, pageSize);
    }

    /** 创建角色：编码按 (tenant, role_code) 唯一性查重后落库。 */
    public Long create(RoleCreateRequest request) {
        Long exists = roleMapper.selectCount(new LambdaQueryWrapper<Role>()
                .eq(Role::getTenantId, DEFAULT_TENANT_ID)
                .eq(Role::getRoleCode, request.getRoleCode()));
        if (exists > 0) {
            throw new BizException(Code.PARAM_INVALID, "角色编码已存在");
        }

        Role role = new Role();
        role.setTenantId(DEFAULT_TENANT_ID);
        role.setRoleCode(request.getRoleCode());
        role.setRoleName(request.getRoleName());
        role.setRemark(request.getRemark());
        role.setStatus(1);
        role.setCreatedAt(LocalDateTime.now());
        role.setUpdatedAt(LocalDateTime.now());
        roleMapper.insert(role);

        log.info("创建角色 roleId={} roleCode={}", role.getId(), role.getRoleCode());
        return role.getId();
    }

    /** 修改角色：编码建后不可变，只更新名称、备注与状态。 */
    public void update(Long id, RoleUpdateRequest request) {
        Role role = requireRole(id);
        role.setRoleName(request.getRoleName());
        role.setRemark(request.getRemark());
        role.setStatus(Integer.valueOf(request.getStatus()));
        role.setUpdatedAt(LocalDateTime.now());
        roleMapper.updateById(role);
        // 状态变更直接影响权限判定（停用即失效），清掉绑定该角色的用户缓存
        permCacheService.evictByRoleId(id);

        log.info("修改角色 roleId={} status={}", id, request.getStatus());
    }

    /**
     * 删除角色：内置角色禁止删除；仍有用户绑定时拒删，
     * 避免用户侧出现指向不存在角色的脏关联；菜单授权随角色一并清理。
     */
    @Transactional
    public void delete(Long id) {
        if (id == BUILTIN_ROLE_ID) {
            throw new BizException(Code.FORBIDDEN, "内置角色不可删除");
        }
        Role role = requireRole(id);

        Long boundUsers = userRoleMapper.selectCount(new LambdaQueryWrapper<UserRole>()
                .eq(UserRole::getRoleId, id));
        if (boundUsers > 0) {
            throw new BizException(Code.FORBIDDEN, "该角色已分配给用户，请先解绑");
        }

        // 前置校验保证无绑定用户：清理的只是授权关联，不存在需要失效的用户缓存
        roleMapper.deleteById(id);
        roleMenuMapper.delete(new LambdaQueryWrapper<RoleMenu>()
                .eq(RoleMenu::getRoleId, id));

        log.info("删除角色 roleId={} roleCode={}", id, role.getRoleCode());
    }

    /**
     * 分配菜单：全量覆盖式，先校验目标菜单均存在且未停用，
     * 再删旧关联插新关联，两步在同一事务内保证一致性。
     */
    @Transactional
    public void assignMenus(Long roleId, AssignMenusRequest request) {
        requireRole(roleId);
        List<Long> menuIds = request.getMenuIds();

        if (menuIds != null && !menuIds.isEmpty()) {
            Set<Long> distinctIds = new LinkedHashSet<>(menuIds);
            Long validCount = menuMapper.selectCount(new LambdaQueryWrapper<Menu>()
                    .in(Menu::getId, distinctIds)
                    .eq(Menu::getStatus, 1));
            if (validCount != distinctIds.size()) {
                throw new BizException(Code.PARAM_INVALID, "存在无效或已停用的菜单");
            }
        }

        replaceMenus(roleId, menuIds);
        // 授权变更即时生效：清掉绑定该角色的所有用户缓存
        permCacheService.evictByRoleId(roleId);
        log.info("分配菜单 roleId={} menuIds={}", roleId, menuIds);
    }

    /** 查询角色已授权的菜单ID列表，授权界面据此回显勾选状态。 */
    public List<Long> listRoleMenus(Long roleId) {
        requireRole(roleId);

        return roleMenuMapper.selectList(new LambdaQueryWrapper<RoleMenu>()
                        .eq(RoleMenu::getRoleId, roleId)).stream()
                .map(RoleMenu::getMenuId)
                .toList();
    }

    /** 菜单授权全量替换：先清空旧关联，再逐条插入新关联（去重防联合主键冲突）。 */
    private void replaceMenus(Long roleId, List<Long> menuIds) {
        roleMenuMapper.delete(new LambdaQueryWrapper<RoleMenu>()
                .eq(RoleMenu::getRoleId, roleId));
        if (menuIds == null || menuIds.isEmpty()) {
            return;
        }

        new LinkedHashSet<>(menuIds).forEach(menuId -> {
            RoleMenu roleMenu = new RoleMenu();
            roleMenu.setRoleId(roleId);
            roleMenu.setMenuId(menuId);
            roleMenuMapper.insert(roleMenu);
        });
    }

    /** 角色存在性校验：后续操作的前置条件，不存在直接抛 400。 */
    private Role requireRole(Long id) {
        Role role = roleMapper.selectById(id);
        if (role == null) {
            throw new BizException(Code.PARAM_INVALID, "角色不存在");
        }
        return role;
    }

    private RoleVO toVO(Role source) {
        RoleVO vo = new RoleVO();
        BeanUtils.copyProperties(source, vo);
        return vo;
    }
}
