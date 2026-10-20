package com.boatlay.promo.order.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.boatlay.promo.order.entity.OrderStatusLog;
import org.apache.ibatis.annotations.Mapper;

/**
 * order_status_log 单表访问：只 insert 与按订单顺序 select，日志不参与业务判断。
 */
@Mapper
public interface OrderStatusLogMapper extends BaseMapper<OrderStatusLog> {
}
