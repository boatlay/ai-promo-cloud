package com.boatlay.promo.order.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.boatlay.promo.order.entity.Order;
import org.apache.ibatis.annotations.Mapper;

/**
 * order_info 单表访问：状态流转走带 status 条件的 UPDATE，影响行数 0 即视为重复请求。
 */
@Mapper
public interface OrderMapper extends BaseMapper<Order> {
}
