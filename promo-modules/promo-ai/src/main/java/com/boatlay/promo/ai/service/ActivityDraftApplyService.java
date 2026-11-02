package com.boatlay.promo.ai.service;

import com.boatlay.promo.ai.dto.ActivityDraftApplyRequest;
import com.boatlay.promo.api.marketing.SeckillActivityCommandClient;
import com.boatlay.promo.api.marketing.dto.SeckillActivityCreateDTO;
import com.boatlay.promo.common.core.exception.BizException;
import com.boatlay.promo.common.core.result.Code;
import com.boatlay.promo.common.core.result.Result;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 草稿提交：商家确认草稿后，把参数交给营销服务真正落库。
 *
 * <p>AI 服务在这一步只做两件事——把字段完整性再挡一遍，把结果码翻译清楚。
 * 活动先落成待圈量、再圈库存、预热 Redis 都在营销服务里完成，活动到期也由那边的定时任务
 * 自动结束并把没卖完的额度还回商品；营销侧还会按
 * {@code marketing:seckill:create} 校验调用者权限，所以这里不自建权限体系，
 * 只把网关注入的身份头原样带过去。
 *
 * <p>提交前的校验不是重复劳动：草稿生成到商家点确认之间可能隔了几分钟甚至几小时，
 * 结束时间已经过掉的草稿提交上去只会占一个无意义的窗口。
 */
@Service
public class ActivityDraftApplyService {

    private static final Logger log = LoggerFactory.getLogger(ActivityDraftApplyService.class);

    private static final int MAX_NAME_LENGTH = 128;
    private static final int MAX_TOTAL_STOCK = 100000;
    private static final BigDecimal MIN_PRICE = new BigDecimal("0.01");

    private final SeckillActivityCommandClient commandClient;

    public ActivityDraftApplyService(SeckillActivityCommandClient commandClient) {
        this.commandClient = commandClient;
    }

    /**
     * 提交草稿：字段自检 → 转交营销创建 → 返回活动 ID。
     * 权限不足（403）与身份缺失（401）原样透传，前端才能分清是"没权限"还是"参数不对"。
     */
    public Long apply(String tenantId, Long userId, ActivityDraftApplyRequest request) {
        SeckillActivityCreateDTO payload = buildPayload(request);

        Result<Long> result;
        try {
            result = commandClient.create(userId, tenantId, payload);
        } catch (RuntimeException e) {
            log.error("提交秒杀活动失败: tenantId={} userId={} skuId={}", tenantId, userId, payload.getSkuId(), e);
            throw new BizException(Code.SYSTEM_ERROR, "营销服务暂不可用，活动未创建");
        }
        if (result == null) {
            throw new BizException(Code.SYSTEM_ERROR, "营销服务无应答，活动未创建");
        }
        if (result.getCode() != Code.SUCCESS.getCode()) {
            throw translate(result);
        }
        Long activityId = result.getData();
        if (activityId == null) {
            // 营销已经建好却不给 ID 属异常分支，提示商家先去列表确认，避免重复提交再圈一次库存
            log.warn("营销创建成功但未返回活动 ID: tenantId={} skuId={}", tenantId, payload.getSkuId());
            throw new BizException(Code.SYSTEM_ERROR, "活动可能已创建，请先到活动列表确认，勿重复提交");
        }
        log.info("秒杀活动创建成功: activityId={} tenantId={} skuId={} stock={} window={}~{}",
                activityId, tenantId, payload.getSkuId(), payload.getTotalStock(),
                payload.getStartAt(), payload.getEndAt());
        return activityId;
    }

    /** 与营销创建接口同一套硬规则再挡一遍，差异留给营销侧报具体原因 */
    private SeckillActivityCreateDTO buildPayload(ActivityDraftApplyRequest request) {
        if (request == null) {
            throw new BizException(Code.PARAM_INVALID, "请求体不能为空");
        }
        if (request.skuId() == null || request.skuId() <= 0) {
            throw new BizException(Code.PARAM_INVALID, "SKU不能为空");
        }
        String activityName = request.activityName() == null ? null : request.activityName().trim();
        if (activityName == null || activityName.isEmpty()) {
            throw new BizException(Code.PARAM_INVALID, "活动名称不能为空");
        }
        if (activityName.length() > MAX_NAME_LENGTH) {
            throw new BizException(Code.PARAM_INVALID, "活动名称最长 " + MAX_NAME_LENGTH + " 个字符");
        }
        if (request.seckillPrice() == null || request.seckillPrice().compareTo(MIN_PRICE) < 0) {
            throw new BizException(Code.PARAM_INVALID, "秒杀价必须大于 0");
        }
        Integer totalStock = request.totalStock();
        if (totalStock == null || totalStock < 1 || totalStock > MAX_TOTAL_STOCK) {
            throw new BizException(Code.PARAM_INVALID, "活动库存需在 1 到 " + MAX_TOTAL_STOCK + " 之间");
        }
        LocalDateTime startAt = request.startAt();
        LocalDateTime endAt = request.endAt();
        if (startAt == null || endAt == null) {
            throw new BizException(Code.PARAM_INVALID, "活动起止时间不能为空");
        }
        if (!endAt.isAfter(startAt)) {
            throw new BizException(Code.PARAM_INVALID, "活动结束时间必须晚于开始时间");
        }
        if (!endAt.isAfter(LocalDateTime.now())) {
            throw new BizException(Code.PARAM_INVALID, "草稿已过期，请重新生成");
        }

        SeckillActivityCreateDTO payload = new SeckillActivityCreateDTO();
        payload.setSkuId(request.skuId());
        payload.setActivityName(activityName);
        payload.setSeckillPrice(request.seckillPrice());
        payload.setTotalStock(totalStock);
        payload.setStartAt(startAt);
        payload.setEndAt(endAt);
        return payload;
    }

    /** 营销结果码原样翻译：401/403 不能被前端当成参数问题吞掉 */
    private BizException translate(Result<Long> result) {
        Code code = switch (result.getCode()) {
            case 400 -> Code.PARAM_INVALID;
            case 401 -> Code.UNAUTHORIZED;
            case 403 -> Code.FORBIDDEN;
            default -> Code.SYSTEM_ERROR;
        };
        String message = result.getMessage() == null || result.getMessage().isBlank()
                ? code.getMessage()
                : result.getMessage();
        return new BizException(code, message);
    }
}
