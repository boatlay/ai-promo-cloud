package com.boatlay.promo.goods.dto;

import lombok.Data;

/**
 * 商品分页查询条件：全部可选，pageNum/pageSize 给默认值，
 * 越界值由 Service 钳制（上限 100），与系统模块同一约定。
 */
@Data
public class SpuPageQuery {

    /** 类目ID过滤，null 表示不过滤 */
    private Long categoryId;

    /** 状态过滤：0草稿 1上架 2下架，null 表示不过滤 */
    private Integer status;

    /** 标题关键字，模糊匹配 */
    private String keyword;

    private Integer pageNum = 1;

    private Integer pageSize = 10;
}
