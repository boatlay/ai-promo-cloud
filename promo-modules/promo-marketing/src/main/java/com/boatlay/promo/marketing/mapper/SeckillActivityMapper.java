package com.boatlay.promo.marketing.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.boatlay.promo.marketing.entity.SeckillActivity;
import org.apache.ibatis.annotations.Mapper;

/**
 * seckill_activity 单表访问：活动状态流转走带 status 条件的 UPDATE，
 * 与订单侧的状态守卫同一套做法，避免上下架与定时结束相互覆盖。
 */
@Mapper
public interface SeckillActivityMapper extends BaseMapper<SeckillActivity> {
}
