package com.boatlay.promo.goods.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import lombok.Data;

/**
 * 商品上下架请求：只接受 1 上架 / 2 下架，草稿态只能由创建流程进入。
 */
@Data
public class SpuStatusRequest {

    @NotBlank(message = "状态不能为空")
    @Pattern(regexp = "[12]", message = "状态只能为 1 上架或 2 下架")
    private String status;
}
