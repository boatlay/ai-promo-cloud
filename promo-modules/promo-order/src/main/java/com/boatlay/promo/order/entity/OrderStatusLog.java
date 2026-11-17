package com.boatlay.promo.order.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 订单状态流转日志：只追加不更新。支付回调乱序、超时取消的排障都靠这张表还原现场。
 */
@Data
@TableName("order_status_log")
public class OrderStatusLog {

    /** 雪花 ID：insert 时由 MyBatis-Plus 生成 */
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;

    /** 所属订单 ID，关联 order_info.id */
    private Long orderId;

    /** 变更前状态：创建订单时为空 */
    private Integer fromStatus;

    /** 变更后状态 */
    private Integer toStatus;

    /** 变更来源：CREATE / PAY / SHIP / RECEIVE / CANCEL / PAY_NOTIFY */
    private String operateType;

    /** 操作人用户 ID：系统触发（如超时取消）时为空 */
    private Long operatorId;

    /** 备注，如回调报文流水号、取消原因 */
    private String detail;

    private LocalDateTime createdAt;
}
