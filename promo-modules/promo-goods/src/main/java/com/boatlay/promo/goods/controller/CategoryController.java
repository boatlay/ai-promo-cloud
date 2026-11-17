package com.boatlay.promo.goods.controller;

import com.boatlay.promo.common.core.exception.BizException;
import com.boatlay.promo.common.core.result.Code;
import com.boatlay.promo.common.core.result.Result;
import com.boatlay.promo.common.security.perm.RequiresPerms;
import com.boatlay.promo.goods.dto.CategoryCreateRequest;
import com.boatlay.promo.goods.dto.CategoryTreeNodeVO;
import com.boatlay.promo.goods.dto.CategoryUpdateRequest;
import com.boatlay.promo.goods.service.CategoryService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 类目接口：类目是平台级共享的检索维度，全局唯一一份，不再按租户隔离，所以都不收 X-Tenant-Id。
 *
 * <p>写操作（增删改）会把权限码收在平台管理员手里（角色绑定见建表脚本），商家拿不到；接口上的
 * {@code @RequiresPerms} 不变，改的是谁能拿到这些权限码。类目树是跨商家共用的导航数据，
 * 商家发布商品选类目、C 端买家按类目逛都复用它，登录即可读、不挂权限码——挂商家码会把买家挡在门外。
 * 身份由网关解析 token 后经 X-User-Id 透传，本服务只信 Header。路径以 /goods 开头，走网关既有路由。
 */
@Slf4j
@RestController
@RequestMapping("/goods")
@RequiredArgsConstructor
public class CategoryController {

    private final CategoryService categoryService;

    /**
     * 新增类目：全局一份，父类目同样在全平台范围内校验存在性。
     * 200    成功，data 为新类目 ID
     * 400    参数非法或父类目不存在
     * 403    无 goods:category:create 权限（仅平台管理员持有）
     */
    @RequiresPerms("goods:category:create")
    @PostMapping("/categories")
    public Result<Long> create(@Valid @RequestBody CategoryCreateRequest request) {
        return Result.ok(categoryService.create(request));
    }

    /**
     * 修改类目
     * 200    成功
     * 400    参数非法、类目不存在或移动成环
     * 403    无 goods:category:update 权限（仅平台管理员持有）
     */
    @RequiresPerms("goods:category:update")
    @PutMapping("/categories/{id}")
    public Result<Void> update(@PathVariable Long id,
                               @Valid @RequestBody CategoryUpdateRequest request) {
        categoryService.update(id, request);
        return Result.ok();
    }

    /**
     * 删除类目：只要全平台任一租户的商品还挂在这个类目上就拒绝删除，防止商品失去归属。
     * 200    成功
     * 400    类目不存在、存在子类目或名下商品
     * 403    无 goods:category:delete 权限（仅平台管理员持有）
     */
    @RequiresPerms("goods:category:delete")
    @DeleteMapping("/categories/{id}")
    public Result<Void> delete(@PathVariable Long id) {
        categoryService.delete(id);
        return Result.ok();
    }

    /**
     * 全平台类目树：管理端渲染类目导航、商品发布选类目、C 端按类目逛，共用同一数据源。
     * 不挂权限码——类目是跨商家共享的检索维度，买家登录即可读；建树前是空数组。
     * 200    成功，data 为树形数组，children 递归嵌套
     * 401    缺少身份信息 Header
     */
    @GetMapping("/categories")
    public Result<List<CategoryTreeNodeVO>> tree(
            @RequestHeader(value = "X-User-Id", required = false) Long userId) {
        requireUser(userId);
        return Result.ok(categoryService.tree());
    }

    /**
     * Header 设为非必填再自行校验：框架缺头异常不在全局处理器覆盖范围内，
     * 直接抛会掉进 500 兜底，把"没带身份"这个真实原因掩蔽掉。与商品 C 端口径一致。
     */
    private void requireUser(Long userId) {
        if (userId == null) {
            throw new BizException(Code.UNAUTHORIZED, "缺少身份信息 Header，请经网关访问");
        }
    }
}
