package com.boatlay.promo.api.order.dto;

import lombok.Data;

import java.math.BigDecimal;
import java.util.Map;

/**
 * 秒杀下单消息：营销侧预扣额度成功后发出，订单服务消费后建正式单。
 *
 * <p>商品字段取自活动自带的快照，订单侧凭它直接落订单项，既不回查商品服务、也不再扣商品库存
 * ——库存在建活动时已圈走，秒杀单消耗的是活动额度，再扣一次就是双重扣减。
 *
 * <p>金额字段给的是秒杀价，原价只留在活动快照里：订单一旦落成，价格就以这条消息为准。
 */
@Data
public class SeckillOrderMessage {

    /**
     * 订单 ID：由营销侧抢购成功时预生成的雪花号，消费方直接拿它当 order_info 主键。
     *
     * <p>这条链路的幂等就靠它：RocketMQ 是至少一次投递，同一条消息重投两次，
     * 第二次插入会撞主键，消费方捕获冲突即知"这单已经建过"，直接 ACK 跳过，
     * 不需要额外的去重表，也不用担心订单被建两遍。
     */
    private Long orderId;

    /** 活动 ID：订单要记下来，取消时才知道该回补的是活动额度而非商品库存 */
    private Long activityId;

    private String tenantId;

    /** 抢购人，即订单的买家 */
    private Long userId;

    private Long spuId;

    private Long skuId;

    private String skuCode;

    /** 商品标题快照 */
    private String productTitle;

    /** SKU 图片快照 */
    private String skuImage;

    /** 规格键值对快照 */
    private Map<String, String> specs;

    /** 抢购数量，当前等于每人限购的 1 */
    private Integer quantity;

    /** 商品原价快照，订单商品总额以此计，秒杀让利额 = 原价 - 秒杀价 */
    private BigDecimal originalPrice;

    /** 秒杀价，订单应付金额以此计算 */
    private BigDecimal seckillPrice;

    private String receiverName;

    private String receiverPhone;

    private String receiverAddress;
}
