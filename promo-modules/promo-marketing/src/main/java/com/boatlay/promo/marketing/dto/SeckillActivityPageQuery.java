package com.boatlay.promo.marketing.dto;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 秒杀活动分页查询：全部可选，pageNum/pageSize 有默认值，
 * 越界值由 Service 钳制（上限 100），与商品、订单、系统模块同一约定。
 */
@Data
public class SeckillActivityPageQuery {

    /** 状态过滤：1进行中 2已结束 3已取消，null 表示不过滤 */
    private Integer status;

    /** 按 SKU 精确过滤：同一 SKU 可能排过好几场 */
    private Long skuId;

    private Integer pageNum = 1;

    private Integer pageSize = 10;
}
