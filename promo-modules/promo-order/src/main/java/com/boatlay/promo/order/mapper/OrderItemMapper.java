package com.boatlay.promo.order.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.boatlay.promo.order.entity.OrderItem;
import org.apache.ibatis.annotations.Mapper;

/**
 * order_item 单表访问：按 order_id 批量读取订单项，排序交给上层保证展示顺序稳定。
 */
@Mapper
public interface OrderItemMapper extends BaseMapper<OrderItem> {
}
