package com.boatlay.promo.goods.controller;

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
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 类目接口：路径以 /goods 开头，与网关路由前缀保持一致。
 * 身份由网关解析 token 后经 X-User-Id / X-Tenant-Id 透传，本服务只信 Header。
 */
@Slf4j
@RestController
@RequestMapping("/goods")
@RequiredArgsConstructor
public class CategoryController {

    private final CategoryService categoryService;

    /**
     * 新增类目
     * 200    成功，data 为新类目 ID
     * 400    参数非法或父类目不存在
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
     */
    @RequiresPerms("goods:category:update")
    @PutMapping("/categories/{id}")
    public Result<Void> update(@PathVariable Long id,
                               @Valid @RequestBody CategoryUpdateRequest request) {
        categoryService.update(id, request);
        return Result.ok();
    }

    /**
     * 删除类目
     * 200    成功
     * 400    类目不存在或存在子类目
     */
    @RequiresPerms("goods:category:delete")
    @DeleteMapping("/categories/{id}")
    public Result<Void> delete(@PathVariable Long id) {
        categoryService.delete(id);
        return Result.ok();
    }

    /**
     * 完整类目树：管理端渲染类目导航与商品发布时的类目选择共用同一数据源。
     * 200    成功，data 为树形数组，children 递归嵌套
     */
    @RequiresPerms("goods:category:list")
    @GetMapping("/categories")
    public Result<List<CategoryTreeNodeVO>> tree() {
        return Result.ok(categoryService.tree());
    }
}
