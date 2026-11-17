package com.boatlay.promo.goods.controller;

import com.baomidou.mybatisplus.core.toolkit.StringUtils;
import com.boatlay.promo.common.core.exception.BizException;
import com.boatlay.promo.common.core.result.Code;
import com.boatlay.promo.common.core.result.PageResult;
import com.boatlay.promo.common.core.result.Result;
import com.boatlay.promo.common.security.perm.RequiresPerms;
import com.boatlay.promo.goods.dto.SkuStockRequest;
import com.boatlay.promo.goods.dto.SpuCreateRequest;
import com.boatlay.promo.goods.dto.SpuDetailVO;
import com.boatlay.promo.goods.dto.SpuPageQuery;
import com.boatlay.promo.goods.dto.SpuStatusRequest;
import com.boatlay.promo.goods.dto.SpuUpdateRequest;
import com.boatlay.promo.goods.dto.SpuVO;
import com.boatlay.promo.goods.service.SpuService;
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

/**
 * 商品接口：路径以 /goods 开头，与网关路由前缀保持一致。
 * 身份由网关解析 token 后经 X-User-Id / X-Tenant-Id 透传，本服务只信 Header。
 */
@Slf4j
@RestController
@RequestMapping("/goods")
@RequiredArgsConstructor
public class SpuController {

    private final SpuService spuService;

    /**
     * 商品分页列表：只返本租户的商品，类目 / 状态 / 标题关键字任选组合过滤。
     * 200    成功，data 为 { records, total, pageNum, pageSize }
     * 400    参数非法
     * 401    缺少身份信息 Header
     */
    @RequiresPerms("goods:spu:list")
    @GetMapping("/spus")
    public Result<PageResult<SpuVO>> page(@RequestHeader(value = "X-Tenant-Id", required = false) String tenantId,
                                          @ModelAttribute SpuPageQuery query) {
        requireTenant(tenantId);
        return Result.ok(spuService.page(tenantId, query));
    }

    /**
     * 商品详情：SPU 全字段与 SKU 列表。
     * 200    成功
     * 400    商品不存在（含别的租户的商品）
     * 401    缺少身份信息 Header
     */
    @RequiresPerms("goods:spu:list")
    @GetMapping("/spus/{id}")
    public Result<SpuDetailVO> detail(@RequestHeader(value = "X-Tenant-Id", required = false) String tenantId,
                                      @PathVariable Long id) {
        requireTenant(tenantId);
        return Result.ok(spuService.detail(tenantId, id));
    }

    /**
     * 创建商品：SPU 与 SKU 列表同事务落库，租户取请求头，SKU 编码在本租户内唯一。
     * 200    成功，data 为新商品 ID
     * 400    参数非法、类目不存在或 SKU 编码重复
     * 401    缺少身份信息 Header
     */
    @RequiresPerms("goods:spu:create")
    @PostMapping("/spus")
    public Result<Long> create(@RequestHeader(value = "X-Tenant-Id", required = false) String tenantId,
                               @Valid @RequestBody SpuCreateRequest request) {
        requireTenant(tenantId);
        return Result.ok(spuService.create(tenantId, request));
    }

    /**
     * 修改商品：基础字段更新；SKU 列表缺省不调整，携带时按带 id 更新、无 id 新增、未出现删除同步。
     * 200    成功
     * 400    参数非法、商品不存在或 SKU 不属于该商品
     * 401    缺少身份信息 Header
     */
    @RequiresPerms("goods:spu:update")
    @PutMapping("/spus/{id}")
    public Result<Void> update(@RequestHeader(value = "X-Tenant-Id", required = false) String tenantId,
                               @PathVariable Long id,
                               @Valid @RequestBody SpuUpdateRequest request) {
        requireTenant(tenantId);
        spuService.update(tenantId, id, request);
        return Result.ok();
    }

    /**
     * 商品上下架：只接受上架（1）与下架（2），草稿态由创建流程进入。
     * 200    成功
     * 400    参数非法或商品不存在
     * 401    缺少身份信息 Header
     */
    @RequiresPerms("goods:spu:onsale")
    @PutMapping("/spus/{id}/status")
    public Result<Void> updateStatus(@RequestHeader(value = "X-Tenant-Id", required = false) String tenantId,
                                     @PathVariable Long id,
                                     @Valid @RequestBody SpuStatusRequest request) {
        requireTenant(tenantId);
        spuService.updateStatus(tenantId, id, request);
        return Result.ok();
    }

    /**
     * 删除商品：上架中需先下架，删除后级联清理 SKU。
     * 200    成功
     * 400    商品不存在或处于上架中
     * 401    缺少身份信息 Header
     */
    @RequiresPerms("goods:spu:delete")
    @DeleteMapping("/spus/{id}")
    public Result<Void> delete(@RequestHeader(value = "X-Tenant-Id", required = false) String tenantId,
                               @PathVariable Long id) {
        requireTenant(tenantId);
        spuService.delete(tenantId, id);
        return Result.ok();
    }

    /**
     * 调整 SKU 库存：覆盖式设置目标值，同步刷新所属商品库存汇总。
     * 200    成功
     * 400    参数非法或 SKU 不存在
     * 401    缺少身份信息 Header
     */
    @RequiresPerms("goods:spu:update")
    @PutMapping("/skus/{id}/stock")
    public Result<Void> adjustStock(@RequestHeader(value = "X-Tenant-Id", required = false) String tenantId,
                                    @PathVariable Long id,
                                    @Valid @RequestBody SkuStockRequest request) {
        requireTenant(tenantId);
        spuService.adjustStock(tenantId, id, request);
        return Result.ok();
    }

    /**
     * Header 设为非必填再自行校验：框架缺头异常不在全局处理器覆盖范围内，
     * 直接抛会掉进 500 兜底，把"没带身份"这个真实原因掩蔽掉。与订单服务同一口径。
     */
    private void requireTenant(String tenantId) {
        if (StringUtils.isBlank(tenantId)) {
            throw new BizException(Code.UNAUTHORIZED, "缺少身份信息 Header，请经网关访问");
        }
    }
}
