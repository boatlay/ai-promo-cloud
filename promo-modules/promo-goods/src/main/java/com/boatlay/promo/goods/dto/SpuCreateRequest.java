package com.boatlay.promo.goods.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.util.List;

/**
 * 新增商品请求：SPU 基础信息 + SKU 列表，同事务落库。
 */
@Data
public class SpuCreateRequest {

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

    /** SKU 列表：至少一条，元素级校验由 @Valid 下钻 */
    @NotEmpty(message = "SKU列表不能为空")
    @Valid
    private List<SkuItem> skus;
}
