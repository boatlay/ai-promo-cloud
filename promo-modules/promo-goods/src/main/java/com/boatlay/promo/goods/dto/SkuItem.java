package com.boatlay.promo.goods.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.math.BigDecimal;
import java.util.Map;

/**
 * SKU 录入项：随商品创建 / 编辑请求嵌套提交。
 */
@Data
public class SkuItem {

    /** SKU ID：修改商品时携带表示更新既有 SKU，缺省表示新增；创建场景忽略 */
    private Long id;

    /** SKU 编码，租户内唯一 */
    @NotBlank(message = "SKU编码不能为空")
    @Size(max = 64, message = "SKU编码最长64个字符")
    private String skuCode;

    /** 规格键值对，如 {"颜色":"红","内存":"8G"}，单规格商品传空对象 */
    @NotNull(message = "规格不能为空")
    private Map<String, String> specs;

    @NotNull(message = "售价不能为空")
    @DecimalMin(value = "0", message = "售价不能为负")
    private BigDecimal price;

    @NotNull(message = "库存不能为空")
    @Min(value = 0, message = "库存不能为负")
    private Integer stock;

    /** SKU 图片URL，可空 */
    @Size(max = 512, message = "图片URL最长512个字符")
    private String image;
}
