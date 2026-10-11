package com.boatlay.promo.goods.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.boatlay.promo.goods.entity.Category;
import org.apache.ibatis.annotations.Mapper;

/**
 * goods_category 单表访问：树形组装在服务层完成，复杂查询再扩展 XML。
 */
@Mapper
public interface CategoryMapper extends BaseMapper<Category> {
}
