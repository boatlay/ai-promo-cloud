package com.boatlay.promo.order.dto;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 订单状态轨迹：详情接口按时间正序返回，用于还原"谁在什么时候把单子推到了哪一步"。
 */
@Data
public class OrderStatusLogVO {

    private Long id;

    /** 变更前状态，创建订单时为空 */
    private Integer fromStatus;

    private Integer toStatus;

    /** 变更来源：CREATE / PAY / SHIP / RECEIVE / CANCEL / PAY_NOTIFY */
    private String operateType;

    /** 操作人，系统触发（如超时取消）时为空 */
    private Long operatorId;

    private String detail;

    private LocalDateTime createdAt;
}
