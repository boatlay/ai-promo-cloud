package com.boatlay.promo.marketing.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 秒杀抢购请求：收货信息随抢购一并提交。
 * 异步落单时地址必须已经就位，让用户抢完再填地址会多出一个"已抢到但未提交地址"的中间态。
 *
 * <p>字段平铺，与下单消息一一对应，少一层对象就少一处可能写错的映射。
 * 抢购数量不由请求指定：每人限购 1 件，防重脚本按"一人一名"设计。
 */
@Data
public class SeckillGrabRequest {

    @NotBlank(message = "收货人不能为空")
    @Size(max = 64, message = "收货人最长64个字符")
    private String receiverName;

    @NotBlank(message = "联系电话不能为空")
    @Size(max = 32, message = "联系电话最长32个字符")
    private String receiverPhone;

    @NotBlank(message = "收货地址不能为空")
    @Size(max = 255, message = "收货地址最长255个字符")
    private String receiverAddress;
}
