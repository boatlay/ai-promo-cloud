package com.boatlay.promo.order.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 收货信息：下单时快照进订单，用户后续改地址不追溯历史订单。
 */
@Data
public class ReceiverRequest {

    @NotBlank(message = "收货人不能为空")
    @Size(max = 64, message = "收货人最长64个字符")
    private String name;

    /** 联系电话，沙箱阶段不校验号段格式，只限长度 */
    @NotBlank(message = "联系电话不能为空")
    @Size(max = 32, message = "联系电话最长32个字符")
    private String phone;

    @NotBlank(message = "收货地址不能为空")
    @Size(max = 255, message = "收货地址最长255个字符")
    private String address;
}
