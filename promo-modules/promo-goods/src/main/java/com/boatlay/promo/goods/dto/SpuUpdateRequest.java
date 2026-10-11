package com.boatlay.promo.goods.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.util.List;

/**
 * 修改商品请求：基础字段必填，状态流转走独立的上下架接口。
 * SKU 列表缺省表示不调整；携带时按"带 id 更新、无 id 新增、未出现删除"整体同步。
 */
@Data
public class SpuUpdateRequest {

    @NotNull(message = "类目ID不能为空")
    private Long categoryId;

    @NotBlank(message = "商品标题不能为空")
    @Size(max = 128, message = "商品标题最长128个字符")
    private String title;

    @Size(max = 256, message = "副标题最长256个字符")
    private String subTitle;

    @Size(max = 512, message = "主图URL最长512个字符")
    private String mainImage;

    /** 商品详情，富文本，可空 */
    private String detail;

    /** SKU 列表：null 不调整；非 null 时至少保留一条 */
    @Size(min = 1, message = "SKU列表不能为空")
    @Valid
    private List<SkuItem> skus;
}
