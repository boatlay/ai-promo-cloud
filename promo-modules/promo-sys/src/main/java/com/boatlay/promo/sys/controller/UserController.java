package com.boatlay.promo.sys.controller;

import com.boatlay.promo.sys.dto.AssignRolesRequest;
import com.boatlay.promo.sys.dto.MenuTreeNodeVO;
import com.boatlay.promo.sys.dto.RoleVO;
import com.boatlay.promo.sys.dto.UserCreateRequest;
import com.boatlay.promo.sys.dto.UserPageQuery;
import com.boatlay.promo.sys.dto.UserUpdateRequest;
import com.boatlay.promo.sys.dto.UserVO;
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
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 用户管理接口：路径以 /sys 开头，与网关路由前缀保持一致。
 * 身份由网关解析 token 后经 X-User-Id / X-Tenant-Id 透传，本服务只信 Header。
 */
@Slf4j
@RestController
@RequestMapping("/sys")
@RequiredArgsConstructor
public class UserController {

    private final UserService userService;

    /**
     * 用户分页列表：支持用户名模糊、状态过滤。
     * 200    成功，data 为 { records, total, pageNum, pageSize }
     * 400    参数非法
     */
    @RequiresPerms("sys:user:list")
    @GetMapping("/users")
    public Result<PageResult<UserVO>> page(@ModelAttribute UserPageQuery query) {
        return Result.ok(userService.page(query));
    }

    /**
     * 创建用户：可同时分配初始角色。
     * 200    成功，data 为新用户 ID
     * 400    参数非法或用户名已存在
     */
    @RequiresPerms("sys:user:create")
    @PostMapping("/users")
    public Result<Long> create(@Valid @RequestBody UserCreateRequest request) {
        return Result.ok(userService.create(request));
    }

    /**
     * 修改用户：昵称与状态。
     * 200    成功
     * 400    参数非法或用户不存在
     */
    @RequiresPerms("sys:user:update")
    @PutMapping("/users/{id}")
    public Result<Void> update(@PathVariable Long id,
                               @Valid @RequestBody UserUpdateRequest request) {
        userService.update(id, request);
        return Result.ok();
    }

    /**
     * 删除用户：连带清理角色关联，内置管理员不可删。
     * 200    成功
     * 400    用户不存在
     * 403    试图删除内置管理员
     */
    @RequiresPerms("sys:user:delete")
    @DeleteMapping("/users/{id}")
    public Result<Void> delete(@PathVariable Long id) {
        userService.delete(id);
        return Result.ok();
    }

    /**
     * 分配角色：全量覆盖，传入用户最终应拥有的角色 ID 集合。
     * 200    成功
     * 400    用户不存在，或存在无效/已停用的角色
     */
    @RequiresPerms("sys:user:assign")
    @PutMapping("/users/{id}/roles")
    public Result<Void> assignRoles(@PathVariable Long id,
                                    @RequestBody AssignRolesRequest request) {
        userService.assignRoles(id, request);
        return Result.ok();
    }

    /**
     * 查询用户已分配的角色列表。
     * 200    成功，data 为角色数组
     * 400    用户不存在
     */
    @RequiresPerms("sys:user:list")
    @GetMapping("/users/{id}/roles")
    public Result<List<RoleVO>> listRoles(@PathVariable Long id) {
        return Result.ok(userService.listUserRoles(id));
    }

    /**
     * 查询用户菜单树：正常角色菜单并集去重后组装，停用角色/菜单自动失效。
     * 200    成功，data 为树形数组
     * 400    用户不存在
     */
    @RequiresPerms("sys:user:list")
    @GetMapping("/users/{id}/menus")
    public Result<List<MenuTreeNodeVO>> listMenus(@PathVariable Long id) {
        return Result.ok(userService.listUserMenus(id));
    }

    /**
     * 查询用户权限标识集合：菜单 perms 去重，供前端按钮级控制。
     * 200    成功，data 为权限标识数组
     * 400    用户不存在
     */
    @RequiresPerms("sys:user:list")
    @GetMapping("/users/{id}/perms")
    public Result<List<String>> listPerms(@PathVariable Long id) {
        return Result.ok(userService.listUserPerms(id));
    }
}
