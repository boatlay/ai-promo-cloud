package com.boatlay.promo.goods.controller;

import com.boatlay.promo.common.core.exception.BizException;
import com.boatlay.promo.common.core.result.Code;
import com.boatlay.promo.common.core.result.PageResult;
import com.boatlay.promo.common.core.result.Result;
import com.boatlay.promo.goods.dto.StorefrontSpuDetailVO;
import com.boatlay.promo.goods.dto.StorefrontSpuQuery;
import com.boatlay.promo.goods.dto.StorefrontSpuVO;
import com.boatlay.promo.goods.service.SpuService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * C 端商城浏览接口：买家逛遍全平台在售商品，跨租户只读。
 *
 * <p>与商家后台的 /goods/spus 是两套口径，互不影响：那边按 X-Tenant-Id 圈死本商家范围，
 * 这里对买家放开。不挂 @RequiresPerms——买家没有商家权限码，挂了就把整个商城挡在门外；
 * 登录这件事由网关透传的 X-User-Id 兜底，缺头即视为未登录。路径以 /goods 开头，走网关既有路由。
 */
@Slf4j
@RestController
@RequestMapping("/goods/storefront")
@RequiredArgsConstructor
public class StorefrontController {

    private final SpuService spuService;

    /**
     * C 端商品列表：所有商家的在售商品，标题关键字 / 商家 / 类目可选过滤，创建时间倒序。
     * 类目为平台级共享，传 categoryId 即精确匹配该类目下所有商家的商品（不含子类目）。
     * 200    成功，data 为 { records, total, pageNum, pageSize }，每条记录带 tenantId 与 categoryName
     * 401    缺少身份信息 Header
     */
    @GetMapping("/spus")
    public Result<PageResult<StorefrontSpuVO>> page(
            @RequestHeader(value = "X-User-Id", required = false) Long userId,
            @ModelAttribute StorefrontSpuQuery query) {
        requireUser(userId);
        return Result.ok(spuService.storefrontPage(query));
    }

    /**
     * C 端商品详情：跨租户只读，只放行在售商品。
     * 200    成功
     * 400    商品不存在（含下架、草稿与别的租户的商品，统一文案不暴露存在性）
     * 401    缺少身份信息 Header
     */
    @GetMapping("/spus/{id}")
    public Result<StorefrontSpuDetailVO> detail(
            @RequestHeader(value = "X-User-Id", required = false) Long userId,
            @PathVariable Long id) {
        requireUser(userId);
        return Result.ok(spuService.storefrontDetail(id));
    }

    /**
     * Header 设为非必填再自行校验：框架缺头异常不在全局处理器覆盖范围，直接抛会掉进 500 兜底。
     * 本接口不校验权限码，只确保调用方是登录后的真实用户——买家能逛商城，但不必有任何商家权限。
     */
    private void requireUser(Long userId) {
        if (userId == null) {
            throw new BizException(Code.UNAUTHORIZED, "缺少身份信息 Header，请经网关访问");
        }
    }
}
