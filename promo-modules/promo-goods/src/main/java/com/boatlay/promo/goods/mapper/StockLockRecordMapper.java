package com.boatlay.promo.goods.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.boatlay.promo.goods.entity.StockLockRecord;
import org.apache.ibatis.annotations.Mapper;

/**
 * goods_stock_lock_record 单表访问：按 (biz_id, sku_id) 判重与改状态，条件走 Wrapper。
 */
@Mapper
public interface StockLockRecordMapper extends BaseMapper<StockLockRecord> {
}
