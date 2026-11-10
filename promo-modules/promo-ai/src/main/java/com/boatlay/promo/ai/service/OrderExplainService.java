package com.boatlay.promo.ai.service;

import com.boatlay.promo.ai.dto.OrderExplainVO;
import com.boatlay.promo.ai.support.AiModelCaller;
import com.boatlay.promo.api.order.OrderClient;
import com.boatlay.promo.api.order.dto.OrderBriefVO;
import com.boatlay.promo.common.core.exception.BizException;
import com.boatlay.promo.common.core.result.Code;
import com.boatlay.promo.common.core.result.Result;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;

/**
 * 订单状态答疑：先按订单号取订单服务的真实状态，再让模型说明"这一单到哪一步、接下来该做什么"。
 *
 * <p>分买家与商家两个视角：买家问的是"我的单"，商家（客服/运营）问的是"店里的单该怎么处理"，
 * 事实来源同为订单服务，只是归属判定与提示词口径不同。
 *
 * <p>状态与金额全部来自订单服务，模型不推断、不改写；订单不存在或服务不可达时直接报错，
 * 不让模型凭订单号猜一个进度出来。
 */
@Service
public class OrderExplainService {

    private static final Logger log = LoggerFactory.getLogger(OrderExplainService.class);

    private static final String SYSTEM_PROMPT = """
            你是订单售后副驾驶，面向买家解释订单当前进度。
            只依据给出的事实作答，不得编造物流单号、退款结果或未给出的时间。
            用 2-4 句话说明当前状态，并给出买家接下来需要做的一步；不确定就说需要人工核实，不要客套话。
            """;

    private static final String MERCHANT_SYSTEM_PROMPT = """
            你是商家侧的订单处理助手，面向店铺客服与运营解释订单当前进度。
            只依据给出的事实作答，不得编造物流单号、退款结果或未给出的时间。
            用 2-4 句话说明这单现在卡在哪一步，并给出商家接下来该做的一个动作
            （如等待买家支付、尽快发货、等待买家确认收货、无需处理）。
            """;

    private final OrderClient orderClient;

    private final ChatClient chatClient;

    private final AiModelCaller modelCaller;

    public OrderExplainService(OrderClient orderClient, ChatClient.Builder chatClientBuilder,
                               AiModelCaller modelCaller) {
        this.orderClient = orderClient;
        this.chatClient = chatClientBuilder.build();
        this.modelCaller = modelCaller;
    }

    /**
     * 解释一单的当前状态。买家身份随请求一并下传，订单侧按订单号 + 租户 + 买家定位，
     * 别人的单与不存在的应答一致；订单不存在给 400，订单服务不可达给 500。
     */
    public OrderExplainVO explain(String orderNo, Long buyerId) {
        OrderBriefVO order = requireOrder(orderNo, buyerId);
        String answer = modelCaller.call("order-explain", chatClient.prompt()
                .system(SYSTEM_PROMPT)
                .user(buildUserPrompt(order)));
        log.info("订单答疑完成 orderNo={} status={}", orderNo, order.getStatus());
        return new OrderExplainVO(order.getOrderNo(), order.getStatusText(),
                order.getPayAmount(), order.getActivityId(), answer);
    }

    /**
     * 商家视角解释一单的当前状态。归属只按订单号 + 租户判定（客服不是下单人，不能拿登录人 id 比 buyer_id），
     * 订单不在本租户名下与不存在应答一致；订单不存在给 400，订单服务不可达给 500。
     */
    public OrderExplainVO explainForMerchant(String orderNo, String tenantId) {
        OrderBriefVO order = requireOrderForMerchant(orderNo, tenantId);
        String answer = modelCaller.call("order-explain-merchant", chatClient.prompt()
                .system(MERCHANT_SYSTEM_PROMPT)
                .user(buildMerchantUserPrompt(order)));
        log.info("商家订单答疑完成 orderNo={} status={}", orderNo, order.getStatus());
        return new OrderExplainVO(order.getOrderNo(), order.getStatusText(),
                order.getPayAmount(), order.getActivityId(), answer);
    }

    private OrderBriefVO requireOrder(String orderNo, Long buyerId) {
        Result<OrderBriefVO> result;
        try {
            result = orderClient.brief(orderNo, buyerId);
        } catch (RuntimeException e) {
            log.warn("查询订单简报失败: orderNo={} buyerId={}", orderNo, buyerId, e);
            throw new BizException(Code.SYSTEM_ERROR, "订单服务暂不可用，请稍后再试");
        }
        if (result == null || result.getCode() != Code.SUCCESS.getCode() || result.getData() == null) {
            throw new BizException(Code.PARAM_INVALID,
                    result == null ? "订单服务无应答" : result.getMessage());
        }
        return result.getData();
    }

    /** 商家链路的取数：只透传租户，不带登录人 id；失败口径与买家链路一致（不可达 500、查无 400） */
    private OrderBriefVO requireOrderForMerchant(String orderNo, String tenantId) {
        Result<OrderBriefVO> result;
        try {
            result = orderClient.merchantBrief(orderNo, tenantId);
        } catch (RuntimeException e) {
            log.warn("查询商家订单简报失败: orderNo={} tenantId={}", orderNo, tenantId, e);
            throw new BizException(Code.SYSTEM_ERROR, "订单服务暂不可用，请稍后再试");
        }
        if (result == null || result.getCode() != Code.SUCCESS.getCode() || result.getData() == null) {
            throw new BizException(Code.PARAM_INVALID,
                    result == null ? "订单服务无应答" : result.getMessage());
        }
        return result.getData();
    }

    /** 把订单事实摊平；空时间点统一给"—"，避免模型把 null 当成"已完成"之类的含义 */
    private String buildUserPrompt(OrderBriefVO order) {
        return orderFacts(order) + "请说明当前进度并提示买家下一步。";
    }

    /** 商家版只差末句：事实口径与买家版完全一致，避免两条链路对同一单给出不同描述 */
    private String buildMerchantUserPrompt(OrderBriefVO order) {
        return orderFacts(order) + "请说明当前进度并提示商家下一步。";
    }

    private String orderFacts(OrderBriefVO order) {
        return "订单号：" + order.getOrderNo() + "\n"
                + "状态：" + order.getStatusText() + "\n"
                + "实付金额：" + order.getPayAmount() + "\n"
                + "订单类型：" + (order.getActivityId() == null ? "普通订单" : "秒杀订单") + "\n"
                + "下单时间：" + time(order.getCreatedAt()) + "\n"
                + "支付时间：" + time(order.getPaidAt()) + "\n"
                + "发货时间：" + time(order.getShippedAt()) + "\n"
                + "完成时间：" + time(order.getFinishedAt()) + "\n"
                + "取消时间：" + time(order.getCancelledAt()) + "\n"
                + "取消原因：" + (order.getCancelReason() == null ? "—" : order.getCancelReason()) + "\n";
    }

    private String time(LocalDateTime value) {
        return value == null ? "—" : value.toString();
    }
}
