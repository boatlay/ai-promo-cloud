package com.boatlay.promo.common.core.result;

import lombok.AllArgsConstructor;
import lombok.Data;

import java.util.List;

/**
 * 分页结果载体：把 MyBatis-Plus 的 IPage 结构收敛为前端友好的固定字段。
 */
@Data
@AllArgsConstructor
public class PageResult<T> {

    private List<T> records;

    private Long total;

    private Integer pageNum;

    private Integer pageSize;
}
