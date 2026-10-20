package com.boatlay.promo.order.dto;

import lombok.Data;

/**
 * 订单分页查询条件：全部可选，pageNum/pageSize 给默认值，
 * 越界值由 Service 钳制（上限 100），与商品、系统模块同一约定。
 */
@Data
public class OrderPageQuery {

    /** 状态过滤：0待支付 1已支付 2已发货 3已完成 4已取消 5已退款，null 表示不过滤 */
    private Integer status;

    /** 订单号，精确匹配 */
    private String orderNo;

    private Integer pageNum = 1;

    private Integer pageSize = 10;
}
