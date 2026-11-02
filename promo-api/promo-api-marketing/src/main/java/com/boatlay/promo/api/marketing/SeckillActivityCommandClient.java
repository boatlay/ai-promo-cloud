package com.boatlay.promo.api.marketing;

import com.boatlay.promo.api.marketing.dto.SeckillActivityCreateDTO;
import com.boatlay.promo.common.core.result.Result;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;

/**
 * 秒杀活动写口：把商家确认过的草稿交给营销服务真正创建。
 *
 * <p>走营销的对外创建接口，而不是另开一个内部写口——建活动要圈商品库存、预热 Redis、
 * 挂延迟消息，这套事务只该发生在营销服务里。身份头由网关解析 token 后注入，
 * 这里原样透传，营销侧的 {@code @RequiresPerms("marketing:seckill:create")} 照常判定，
 * AI 服务不复制权限体系，也不存在绕开 RBAC 的写路径。
 *
 * <p>与 {@link SeckillActivityClient} 分开：一个是 /internal 只读，一个是带权限的商业写口，
 * 混在一个接口里会让"只读"这个边界失效。两者服务名相同，靠 contextId 区分，
 * 否则 Feign 的规范 bean 同名，服务起不来。
 */
@FeignClient(name = "promo-marketing", contextId = "seckillActivityCommand")
public interface SeckillActivityCommandClient {

    /**
     * 创建秒杀活动：成功返回活动 ID。
     * 400 表示参数非法、SKU 不可用或商品库存不足；401/403 表示身份缺失或无创建权限。
     */
    @PostMapping("/marketing/seckill/activities")
    Result<Long> create(@RequestHeader("X-User-Id") Long userId,
                        @RequestHeader("X-Tenant-Id") String tenantId,
                        @RequestBody SeckillActivityCreateDTO request);
}
