package com.boatlay.promo.goods.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.boatlay.promo.goods.entity.Sku;
import org.apache.ibatis.annotations.Mapper;

/**
 * goods_sku 单表访问：按 spu_id 批量查询与级联删除走 Wrapper。
 */
@Mapper
public interface SkuMapper extends BaseMapper<Sku> {
}
