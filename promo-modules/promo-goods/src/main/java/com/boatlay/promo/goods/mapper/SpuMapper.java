package com.boatlay.promo.goods.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.boatlay.promo.goods.entity.Spu;
import org.apache.ibatis.annotations.Mapper;

/**
 * goods_spu 单表访问：分页列表用 Page + Wrapper，SKU 聚合在服务层完成。
 */
@Mapper
public interface SpuMapper extends BaseMapper<Spu> {
}
