package com.boatlay.promo.marketing.controller;

import com.baomidou.mybatisplus.core.toolkit.StringUtils;
import com.boatlay.promo.common.core.exception.BizException;
import com.boatlay.promo.common.core.result.Code;
import com.boatlay.promo.common.core.result.PageResult;
import com.boatlay.promo.common.core.result.Result;
import com.boatlay.promo.common.security.perm.RequiresPerms;
import com.boatlay.promo.marketing.dto.SeckillActivityCreateRequest;
import com.boatlay.promo.marketing.dto.SeckillActivityPageQuery;
import com.boatlay.promo.marketing.dto.SeckillActivityVO;
import com.boatlay.promo.marketing.dto.SeckillGrabRequest;
import com.boatlay.promo.marketing.dto.SeckillGrabResultVO;
import com.boatlay.promo.marketing.service.SeckillActivityService;
import com.boatlay.promo.marketing.service.SeckillGrabService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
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
 * 秒杀活动接口：路径以 /marketing 开头，与网关路由前缀保持一致。
 * 身份由网关解析 token 后经 X-User-Id / X-Tenant-Id 透传，本服务只信 Header。
 */
@Slf4j
@RestController
@RequestMapping("/marketing/seckill")
@RequiredArgsConstructor
public class SeckillActivityController {

    private final SeckillActivityService activityService;

    private final SeckillGrabService grabService;

    /**
     * 创建秒杀活动：圈走商品库存作为活动额度并预热 Redis。
     * 200    成功，data 为活动 ID
     * 400    参数非法、SKU 不存在、跨租户、商品不在售、秒杀价未让利或商品库存不足
     * 401    缺少身份信息 Header
     * 403    无 marketing:seckill:create 权限
     */
    @RequiresPerms("marketing:seckill:create")
    @PostMapping("/activities")
    public Result<Long> create(@RequestHeader(value = "X-Tenant-Id", required = false) String tenantId,
                               @Valid @RequestBody SeckillActivityCreateRequest request) {
        requireTenant(tenantId);
        return Result.ok(activityService.create(tenantId, request));
    }

    /**
     * 商家侧活动列表：只看本租户排的活动，状态与 SKU 可选过滤。
     * 200    成功，data 为 { records, total, pageNum, pageSize }
     * 401    缺少身份信息 Header
     * 403    无 marketing:seckill:list 权限
     */
    @RequiresPerms("marketing:seckill:list")
    @GetMapping("/activities")
    public Result<PageResult<SeckillActivityVO>> page(@RequestHeader(value = "X-Tenant-Id", required = false) String tenantId,
                                                      @ModelAttribute SeckillActivityPageQuery query) {
        requireTenant(tenantId);
        return Result.ok(activityService.page(tenantId, query));
    }

    /**
     * 活动详情：商家页与秒杀落地页共用，不挂权限注解（挂商家码会把买家挡在外面），
     * 可见范围由 Service 按租户判定。剩余额度取自 Redis。
     * 200    成功
     * 400    活动不存在或不属于当前租户
     * 401    缺少身份信息 Header
     */
    @GetMapping("/activities/{id}")
    public Result<SeckillActivityVO> detail(@RequestHeader(value = "X-Tenant-Id", required = false) String tenantId,
                                            @PathVariable Long id) {
        requireTenant(tenantId);
        return Result.ok(activityService.detail(id, tenantId));
    }

    /**
     * C 端活动详情：跨租户只读，只放行此刻在售的活动，落地页与商城用它。
     * 不放开老的 /activities/{id}——商家后台还靠它做租户校验，两个口径不能混在一个口子上。
     * 不在售或不存在统一回"秒杀活动不存在"。
     * 200    成功
     */
    @GetMapping("/activities/{id}/public")
    public Result<SeckillActivityVO> publicDetail(@PathVariable Long id) {
        return Result.ok(activityService.publicDetail(id));
    }

    /**
     * 买家会场：当前正在开抢且仍有额度的活动，按开抢时间正序，跨商家全平台。
     * 不挂权限注解、不校验租户——买家登录即可逛遍全场，网关已就 /marketing 前缀验过 token；
     * 数据范围不再按租户圈，返回项自带 tenantId 供前端标识商家；售罄的不会出现，余量已逐条回填。
     * 200    成功，data 为活动数组，空数组表示当前没有场次
     */
    @GetMapping("/activities/on-sale")
    public Result<List<SeckillActivityVO>> onSale() {
        return Result.ok(activityService.listOnSale());
    }

    /**
     * 结束活动：立即停止抢购，未售完的额度回补商品库存。
     * 200    成功
     * 400    活动不存在或不属于本租户、非进行中、状态已被并发变更
     * 401    缺少身份信息 Header
     * 403    无 marketing:seckill:finish 权限
     */
    @RequiresPerms("marketing:seckill:finish")
    @PutMapping("/activities/{id}/finish")
    public Result<Void> finish(@RequestHeader(value = "X-Tenant-Id", required = false) String tenantId,
                               @PathVariable Long id) {
        requireTenant(tenantId);
        activityService.finish(id, tenantId);
        return Result.ok();
    }

    /**
     * 秒杀抢购：预扣额度并投递下单消息。
     * 不挂权限注解——买家登录即可抢，挂商家码会把所有人挡在门外；
     * userId 取网关透传值而非请求体，否则就能拿别人的号去抢。
     * 200    抢到名额，status 0 表示正在排队落单（不等于已有订单）
     * 400    活动不可抢、已售罄、已抢过或收货信息非法
     * 401    缺少身份信息 Header
     * 500    消息投递失败（名额已回补，可重新抢）
     */
    @PostMapping("/activities/{id}/grab")
    public Result<SeckillGrabResultVO> grab(@RequestHeader(value = "X-User-Id", required = false) Long userId,
                                            @RequestHeader(value = "X-Tenant-Id", required = false) String tenantId,
                                            @PathVariable Long id,
                                            @Valid @RequestBody SeckillGrabRequest request) {
        requireIdentity(userId, tenantId);
        return Result.ok(grabService.grab(id, userId, tenantId, request));
    }

    /**
     * 抢购结果轮询：只读 Redis，不查库。
     * 200    成功；无记录时 status 3，不是错误
     * 400    活动不存在或不属于当前租户
     * 401    缺少身份信息 Header
     */
    @GetMapping("/activities/{id}/result")
    public Result<SeckillGrabResultVO> result(@RequestHeader(value = "X-User-Id", required = false) Long userId,
                                              @RequestHeader(value = "X-Tenant-Id", required = false) String tenantId,
                                              @PathVariable Long id) {
        requireIdentity(userId, tenantId);
        return Result.ok(grabService.result(id, userId, tenantId));
    }

    /**
     * Header 设为非必填再自行校验：框架缺头异常不在全局处理器覆盖范围内，
     * 直接抛会掉进 500 兜底，把"没带身份"这个真实原因掩蔽掉。
     * 商家侧接口只靠租户定位数据范围，userId 已由权限拦截器校过。
     */
    private void requireTenant(String tenantId) {
        if (StringUtils.isBlank(tenantId)) {
            throw new BizException(Code.UNAUTHORIZED, "缺少身份信息 Header，请经网关访问");
        }
    }

    /** 抢购与结果轮询两个接口都要拿到真实下单人，缺一律拒 */
    private void requireIdentity(Long userId, String tenantId) {
        if (userId == null || StringUtils.isBlank(tenantId)) {
            throw new BizException(Code.UNAUTHORIZED, "缺少身份信息 Header，请经网关访问");
        }
    }
}
