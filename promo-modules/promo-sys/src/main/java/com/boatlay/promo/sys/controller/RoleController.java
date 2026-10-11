package com.boatlay.promo.sys.controller;

import com.boatlay.promo.common.core.result.PageResult;
import com.boatlay.promo.common.core.result.Result;
import com.boatlay.promo.sys.dto.AssignMenusRequest;
import com.boatlay.promo.sys.dto.RoleCreateRequest;
import com.boatlay.promo.sys.dto.RolePageQuery;
import com.boatlay.promo.sys.dto.RoleUpdateRequest;
import com.boatlay.promo.sys.dto.RoleVO;
import com.boatlay.promo.common.security.perm.RequiresPerms;
import com.boatlay.promo.sys.service.RoleService;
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
 * 角色管理接口：路径以 /sys 开头，与网关路由前缀保持一致。
 * 身份由网关解析 token 后经 X-User-Id / X-Tenant-Id 透传，本服务只信 Header。
 */
@Slf4j
@RestController
@RequestMapping("/sys")
@RequiredArgsConstructor
public class RoleController {

    private final RoleService roleService;

    /**
     * 角色分页列表：支持角色名称模糊、状态过滤。
     * 200    成功，data 为 { records, total, pageNum, pageSize }
     * 400    参数非法
     */
    @RequiresPerms("sys:role:list")
    @GetMapping("/roles")
    public Result<PageResult<RoleVO>> page(@ModelAttribute RolePageQuery query) {
        return Result.ok(roleService.page(query));
    }

    /**
     * 创建角色：编码租户内唯一。
     * 200    成功，data 为新角色 ID
     * 400    参数非法或角色编码已存在
     */
    @RequiresPerms("sys:role:create")
    @PostMapping("/roles")
    public Result<Long> create(@Valid @RequestBody RoleCreateRequest request) {
        return Result.ok(roleService.create(request));
    }

    /**
     * 修改角色：名称、备注与状态，编码不可改。
     * 200    成功
     * 400    参数非法或角色不存在
     */
    @RequiresPerms("sys:role:update")
    @PutMapping("/roles/{id}")
    public Result<Void> update(@PathVariable Long id,
                               @Valid @RequestBody RoleUpdateRequest request) {
        roleService.update(id, request);
        return Result.ok();
    }

    /**
     * 删除角色：内置角色与已分配给用户的角色不可删，菜单授权连带清理。
     * 200    成功
     * 400    角色不存在
     * 403    内置角色，或仍有用户绑定
     */
    @RequiresPerms("sys:role:delete")
    @DeleteMapping("/roles/{id}")
    public Result<Void> delete(@PathVariable Long id) {
        roleService.delete(id);
        return Result.ok();
    }

    /**
     * 查询角色已授权的菜单ID列表，授权界面据此回显勾选状态。
     * 200    成功，data 为菜单ID数组
     * 400    角色不存在
     */
    @RequiresPerms("sys:role:list")
    @GetMapping("/roles/{id}/menus")
    public Result<List<Long>> listMenus(@PathVariable Long id) {
        return Result.ok(roleService.listRoleMenus(id));
    }

    /**
     * 分配菜单：全量覆盖，传入角色最终应拥有的菜单 ID 集合。
     * 200    成功
     * 400    角色不存在，或存在无效的菜单
     */
    @RequiresPerms("sys:role:assign")
    @PutMapping("/roles/{id}/menus")
    public Result<Void> assignMenus(@PathVariable Long id,
                                    @RequestBody AssignMenusRequest request) {
        roleService.assignMenus(id, request);
        return Result.ok();
    }
}
