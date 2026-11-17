package com.boatlay.promo.sys.controller;

import com.boatlay.promo.common.core.result.Result;
import com.boatlay.promo.sys.dto.MenuCreateRequest;
import com.boatlay.promo.sys.dto.MenuTreeNodeVO;
import com.boatlay.promo.sys.dto.MenuUpdateRequest;
import com.boatlay.promo.common.security.perm.RequiresPerms;
import com.boatlay.promo.sys.service.MenuService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 菜单接口：路径以 /sys 开头，与网关路由前缀保持一致。
 * 身份由网关解析 token 后经 X-User-Id / X-Tenant-Id 透传，本服务只信 Header。
 */
@Slf4j
@RestController
@RequestMapping("/sys")
@RequiredArgsConstructor
public class MenuController {

    private final MenuService menuService;

    /**
     * 新增菜单
     * 200    成功，data 为新菜单 ID
     * 400    参数非法、父菜单不存在或权限标识已存在
     */
    @RequiresPerms("sys:menu:create")
    @PostMapping("/menus")
    public Result<Long> create(@Valid @RequestBody MenuCreateRequest request) {
        return Result.ok(menuService.create(request));
    }

    /**
     * 修改菜单
     * 200    成功
     * 400    参数非法、菜单不存在、移动成环或权限标识已存在
     */
    @RequiresPerms("sys:menu:update")
    @PutMapping("/menus/{id}")
    public Result<Void> update(@PathVariable Long id,
                               @Valid @RequestBody MenuUpdateRequest request) {
        menuService.update(id, request);
        return Result.ok();
    }

    /**
     * 删除菜单
     * 200    成功
     * 400    菜单不存在或存在子菜单
     */
    @RequiresPerms("sys:menu:delete")
    @DeleteMapping("/menus/{id}")
    public Result<Void> delete(@PathVariable Long id) {
        menuService.delete(id);
        return Result.ok();
    }

    /**
     * 完整菜单树：管理端渲染导航与角色授权界面共用同一数据源。
     * 200    成功，data 为树形数组，children 递归嵌套
     */
    @RequiresPerms({"sys:menu:list", "sys:role:assign"})
    @GetMapping("/menus")
    public Result<List<MenuTreeNodeVO>> tree() {
        return Result.ok(menuService.tree());
    }
}
