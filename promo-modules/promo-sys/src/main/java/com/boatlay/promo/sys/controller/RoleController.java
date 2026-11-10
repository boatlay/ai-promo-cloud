package com.boatlay.promo.sys.controller;

import com.baomidou.mybatisplus.core.toolkit.StringUtils;
import com.boatlay.promo.common.core.exception.BizException;
import com.boatlay.promo.common.core.result.Code;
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
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 角色管理接口：路径以 /sys 开头，与网关路由前缀保持一致。
 * 身份由网关解析 token 后经 X-User-Id / X-Tenant-Id 透传，本服务只信 Header。
 * 角色按 X-Tenant-Id 隔离：每个租户只管自己的角色，跨租户的角色一律按"不存在"返回。
 */
@Slf4j
@RestController
@RequestMapping("/sys")
@RequiredArgsConstructor
public class RoleController {

    private final RoleService roleService;

    /**
     * 角色分页列表：只返本租户的角色，支持角色名称模糊、状态过滤。
     * 200    成功，data 为 { records, total, pageNum, pageSize }
     * 400    参数非法
     * 401    缺少身份信息 Header
     */
    @RequiresPerms("sys:role:list")
    @GetMapping("/roles")
    public Result<PageResult<RoleVO>> page(
            @RequestHeader(value = "X-Tenant-Id", required = false) String tenantId,
            @ModelAttribute RolePageQuery query) {
        requireTenant(tenantId);
        return Result.ok(roleService.page(tenantId, query));
    }

    /**
     * 创建角色：编码在本租户内唯一，落进请求头指定的租户。
     * 200    成功，data 为新角色 ID
     * 400    参数非法或角色编码已存在
     * 401    缺少身份信息 Header
     * 403    角色编码为保留值 SUPER_ADMIN
     */
    @RequiresPerms("sys:role:create")
    @PostMapping("/roles")
    public Result<Long> create(@RequestHeader(value = "X-Tenant-Id", required = false) String tenantId,
                               @Valid @RequestBody RoleCreateRequest request) {
        requireTenant(tenantId);
        return Result.ok(roleService.create(tenantId, request));
    }

    /**
     * 修改角色：名称、备注与状态，编码不可改；只动本租户的角色。
     * 200    成功
     * 400    参数非法或角色不存在（含其它租户的角色）
     * 401    缺少身份信息 Header
     */
    @RequiresPerms("sys:role:update")
    @PutMapping("/roles/{id}")
    public Result<Void> update(@RequestHeader(value = "X-Tenant-Id", required = false) String tenantId,
                               @PathVariable Long id,
                               @Valid @RequestBody RoleUpdateRequest request) {
        requireTenant(tenantId);
        roleService.update(tenantId, id, request);
        return Result.ok();
    }

    /**
     * 删除角色：内置角色与已分配给用户的角色不可删，菜单授权连带清理。
     * 200    成功
     * 400    角色不存在（含其它租户的角色）
     * 401    缺少身份信息 Header
     * 403    内置角色，或仍有用户绑定
     */
    @RequiresPerms("sys:role:delete")
    @DeleteMapping("/roles/{id}")
    public Result<Void> delete(@RequestHeader(value = "X-Tenant-Id", required = false) String tenantId,
                               @PathVariable Long id) {
        requireTenant(tenantId);
        roleService.delete(tenantId, id);
        return Result.ok();
    }

    /**
     * 查询角色已授权的菜单ID列表，授权界面据此回显勾选状态。
     * 200    成功，data 为菜单ID数组
     * 400    角色不存在（含其它租户的角色）
     * 401    缺少身份信息 Header
     */
    @RequiresPerms("sys:role:list")
    @GetMapping("/roles/{id}/menus")
    public Result<List<Long>> listMenus(
            @RequestHeader(value = "X-Tenant-Id", required = false) String tenantId,
            @PathVariable Long id) {
        requireTenant(tenantId);
        return Result.ok(roleService.listRoleMenus(tenantId, id));
    }

    /**
     * 分配菜单：全量覆盖，传入角色最终应拥有的菜单 ID 集合；菜单字典平台级共享，角色须属本租户。
     * 200    成功
     * 400    角色不存在（含其它租户的角色），或存在无效的菜单
     * 401    缺少身份信息 Header
     */
    @RequiresPerms("sys:role:assign")
    @PutMapping("/roles/{id}/menus")
    public Result<Void> assignMenus(@RequestHeader(value = "X-Tenant-Id", required = false) String tenantId,
                                    @PathVariable Long id,
                                    @RequestBody AssignMenusRequest request) {
        requireTenant(tenantId);
        roleService.assignMenus(tenantId, id, request);
        return Result.ok();
    }

    /**
     * Header 设为非必填再自行校验：框架缺头异常不在全局处理器覆盖范围内，
     * 直接抛会掉进 500 兜底，把"没带身份"这个真实原因掩蔽掉。与商品、订单服务同一口径。
     */
    private void requireTenant(String tenantId) {
        if (StringUtils.isBlank(tenantId)) {
            throw new BizException(Code.UNAUTHORIZED, "缺少身份信息 Header，请经网关访问");
        }
    }
}
