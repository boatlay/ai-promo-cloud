package com.boatlay.promo.sys.controller;

import com.baomidou.mybatisplus.core.toolkit.StringUtils;
import com.boatlay.promo.sys.dto.AssignRolesRequest;
import com.boatlay.promo.sys.dto.MenuTreeNodeVO;
import com.boatlay.promo.sys.dto.RoleVO;
import com.boatlay.promo.sys.dto.UserCreateRequest;
import com.boatlay.promo.sys.dto.UserPageQuery;
import com.boatlay.promo.sys.dto.UserUpdateRequest;
import com.boatlay.promo.sys.dto.UserVO;
import com.boatlay.promo.common.core.exception.BizException;
import com.boatlay.promo.common.core.result.Code;
import com.boatlay.promo.common.security.perm.RequiresPerms;
import com.boatlay.promo.sys.service.UserService;
import com.boatlay.promo.common.core.result.PageResult;
import com.boatlay.promo.common.core.result.Result;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 用户管理接口：路径以 /sys 开头，与网关路由前缀保持一致。
 * 身份由网关解析 token 后经 X-User-Id / X-Tenant-Id 透传，本服务只信 Header。
 * 用户按 X-Tenant-Id 隔离：管理端只管本租户的用户，跨租户的用户一律按"不存在"返回。
 */
@Slf4j
@RestController
@RequestMapping("/sys")
@RequiredArgsConstructor
public class UserController {

    private final UserService userService;

    /**
     * 用户分页列表：只返本租户的用户，支持用户名模糊、状态过滤。
     * 200    成功，data 为 { records, total, pageNum, pageSize }
     * 400    参数非法
     * 401    缺少身份信息 Header
     */
    @RequiresPerms("sys:user:list")
    @GetMapping("/users")
    public Result<PageResult<UserVO>> page(
            @RequestHeader(value = "X-Tenant-Id", required = false) String tenantId,
            @ModelAttribute UserPageQuery query) {
        requireTenant(tenantId);
        return Result.ok(userService.page(tenantId, query));
    }

    /**
     * 创建用户：落进 X-Tenant-Id 指定的租户，可同时分配初始角色（角色须属本租户）。
     * 200    成功，data 为新用户 ID
     * 400    参数非法或用户名已存在 / 存在无效或已停用的角色
     * 401    缺少身份信息 Header
     */
    @RequiresPerms("sys:user:create")
    @PostMapping("/users")
    public Result<Long> create(@RequestHeader(value = "X-Tenant-Id", required = false) String tenantId,
                               @Valid @RequestBody UserCreateRequest request) {
        requireTenant(tenantId);
        return Result.ok(userService.create(tenantId, request));
    }

    /**
     * 修改用户：昵称与状态；只动本租户的用户。
     * 200    成功
     * 400    参数非法或用户不存在（含其它租户的用户）
     * 401    缺少身份信息 Header
     */
    @RequiresPerms("sys:user:update")
    @PutMapping("/users/{id}")
    public Result<Void> update(@RequestHeader(value = "X-Tenant-Id", required = false) String tenantId,
                               @PathVariable Long id,
                               @Valid @RequestBody UserUpdateRequest request) {
        requireTenant(tenantId);
        userService.update(tenantId, id, request);
        return Result.ok();
    }

    /**
     * 删除用户：连带清理角色关联，内置管理员不可删；只删本租户的用户。
     * 200    成功
     * 400    用户不存在（含其它租户的用户）
     * 401    缺少身份信息 Header
     * 403    试图删除内置管理员
     */
    @RequiresPerms("sys:user:delete")
    @DeleteMapping("/users/{id}")
    public Result<Void> delete(@RequestHeader(value = "X-Tenant-Id", required = false) String tenantId,
                               @PathVariable Long id) {
        requireTenant(tenantId);
        userService.delete(tenantId, id);
        return Result.ok();
    }

    /**
     * 分配角色：全量覆盖，传入用户最终应拥有的角色 ID 集合；角色须属本租户。
     * 200    成功
     * 400    用户不存在（含其它租户的用户），或存在无效/已停用/其它租户的角色
     * 401    缺少身份信息 Header
     */
    @RequiresPerms("sys:user:assign")
    @PutMapping("/users/{id}/roles")
    public Result<Void> assignRoles(@RequestHeader(value = "X-Tenant-Id", required = false) String tenantId,
                                    @PathVariable Long id,
                                    @RequestBody AssignRolesRequest request) {
        requireTenant(tenantId);
        userService.assignRoles(tenantId, id, request);
        return Result.ok();
    }

    /**
     * 查询用户已分配的角色列表；只查本租户的用户。
     * 200    成功，data 为角色数组
     * 400    用户不存在（含其它租户的用户）
     * 401    缺少身份信息 Header
     */
    @RequiresPerms("sys:user:list")
    @GetMapping("/users/{id}/roles")
    public Result<List<RoleVO>> listRoles(
            @RequestHeader(value = "X-Tenant-Id", required = false) String tenantId,
            @PathVariable Long id) {
        requireTenant(tenantId);
        return Result.ok(userService.listUserRoles(tenantId, id));
    }

    /**
     * 查询用户菜单树：正常角色菜单并集去重后组装，停用角色/菜单自动失效；只查本租户的用户。
     * 200    成功，data 为树形数组
     * 400    用户不存在（含其它租户的用户）
     * 401    缺少身份信息 Header
     */
    @RequiresPerms("sys:user:list")
    @GetMapping("/users/{id}/menus")
    public Result<List<MenuTreeNodeVO>> listMenus(
            @RequestHeader(value = "X-Tenant-Id", required = false) String tenantId,
            @PathVariable Long id) {
        requireTenant(tenantId);
        return Result.ok(userService.listUserMenus(tenantId, id));
    }

    /**
     * 查询用户权限标识集合：菜单 perms 去重，供前端按钮级控制；只查本租户的用户。
     * 200    成功，data 为权限标识数组
     * 400    用户不存在（含其它租户的用户）
     * 401    缺少身份信息 Header
     */
    @RequiresPerms("sys:user:list")
    @GetMapping("/users/{id}/perms")
    public Result<List<String>> listPerms(
            @RequestHeader(value = "X-Tenant-Id", required = false) String tenantId,
            @PathVariable Long id) {
        requireTenant(tenantId);
        return Result.ok(userService.listUserPerms(tenantId, id));
    }

    /**
     * 当前登录人的菜单树：前端据此渲染侧边栏，身份取网关注入的 X-User-Id。
     * 与 /users/{id}/menus 的区别是不挂权限码——登录即可查自己，也不存在查别人的入口。
     * 路径中的字面量段 me 优先于上方的 {id} 段匹配，两者互不影响。
     * 200    成功，data 为树形数组
     * 401    缺少身份信息 Header
     */
    @GetMapping("/users/me/menus")
    public Result<List<MenuTreeNodeVO>> myMenus(
            @RequestHeader(value = "X-User-Id", required = false) Long userId,
            @RequestHeader(value = "X-Tenant-Id", required = false) String tenantId) {
        requireTenant(tenantId);
        return Result.ok(userService.listUserMenus(tenantId, requireUserId(userId)));
    }

    /**
     * 当前登录人的权限标识集合：前端据此做按钮级控制，身份取网关注入的 X-User-Id。
     * 与接口鉴权同一口径，超管直接给哨兵 ["*"]，前端见到它即全部放行。
     * 200    成功，data 为权限标识数组
     * 401    缺少身份信息 Header
     */
    @GetMapping("/users/me/perms")
    public Result<List<String>> myPerms(
            @RequestHeader(value = "X-User-Id", required = false) Long userId,
            @RequestHeader(value = "X-Tenant-Id", required = false) String tenantId) {
        requireTenant(tenantId);
        return Result.ok(userService.listUserPerms(tenantId, requireUserId(userId)));
    }

    /**
     * Header 设为非必填再自行校验：框架缺头异常不在全局处理器覆盖范围内，
     * 直接抛会掉进 500 兜底，把"没带身份"这个真实原因掩蔽掉。
     */
    private Long requireUserId(Long userId) {
        if (userId == null) {
            throw new BizException(Code.UNAUTHORIZED, "缺少身份信息 Header，请经网关访问");
        }
        return userId;
    }

    /**
     * 租户头同 requireUserId 一样非必填再自校验，与商品、订单、角色服务同一口径。
     */
    private void requireTenant(String tenantId) {
        if (StringUtils.isBlank(tenantId)) {
            throw new BizException(Code.UNAUTHORIZED, "缺少身份信息 Header，请经网关访问");
        }
    }
}
