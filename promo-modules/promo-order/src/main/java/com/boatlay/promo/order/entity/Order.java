package com.boatlay.promo.order.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 订单：一次下单的聚合根，金额四项与状态都落在本行，列表查询不联订单项。
 * 实体类名不加前缀，表名带业务前缀 order_info；时间字段由数据库默认值维护，本类只读。
 */
@Data
@TableName("order_info")
public class Order {

    /** 雪花 ID：insert 时由 MyBatis-Plus 生成 */
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;

    /** 订单号：对外展示与支付对账凭据，应用侧生成且全局唯一 */
    private String orderNo;

    /** 租户 ID：多租户数据隔离的根 */
    private String tenantId;

    /** 下单用户 ID，关联 promo_auth.sys_user.id */
    private Long buyerId;

    /**
     * 秒杀活动 ID，普通订单为空。
     * 存在它意味着这份商品的额度是从活动池里圈的、不是 sku.stock 直接扣的，
     * 取消与超时回补时必须还给活动 Redis 额度而不是商品库存，否则活动量会漏回商品侧变成普通可售库存。
     */
    private Long activityId;

    /** 商品总额：订单项金额汇总冗余 */
    private BigDecimal goodsAmount;

    /** 运费 */
    private BigDecimal freightAmount;

    /** 优惠金额：营销活动扣减 */
    private BigDecimal discountAmount;

    /** 实付金额 = 商品总额 + 运费 - 优惠 */
    private BigDecimal payAmount;

    /** 状态：0 待支付 1 已支付 2 已发货 3 已完成 4 已取消 5 已退款 */
    private Integer status;

    /** 支付方式：1 支付宝 2 微信，支付回调时回填 */
    private Integer payType;

    /** 第三方交易号：回调幂等去重依据 */
    private String outTradeNo;

    /** 收货人姓名 */
    private String receiverName;

    /** 收货人电话 */
    private String receiverPhone;

    /** 收货地址 */
    private String receiverAddress;

    /** 买家备注 */
    private String remark;

    /** 取消原因 */
    private String cancelReason;

    /** 支付时间 */
    private LocalDateTime paidAt;

    /** 发货时间 */
    private LocalDateTime shippedAt;

    /** 完成时间 */
    private LocalDateTime finishedAt;

    /** 取消时间 */
    private LocalDateTime cancelledAt;

    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;
}
