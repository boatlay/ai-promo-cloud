package com.boatlay.promo.marketing.dto;

import com.boatlay.promo.marketing.enums.SeckillGrabStatus;
import lombok.Data;

/**
 * 抢购结果：抢单接口的应答，也是结果轮询从 Redis 读回来的那份缓存。
 *
 * <p>存在缓存里，字段就得能被 Jackson 还原：保留无参构造（Lombok @Data 生成）与 setter，
 * 因此用可变类而不是 record。改类名或包名会让存量缓存反序列化失败，
 * 通用模板的值里带着类型全限定名——缓存生命周期只有 30 分钟，改名后等它自然过期即可。
 */
@Data
public class SeckillGrabResultVO {

    /** 状态编码，见 SeckillGrabStatus */
    private Integer status;

    /** 状态文案，由服务端给出，避免前端各自翻译同一套编码 */
    private String statusText;

    /**
     * 抢购成功时预生成的订单 ID，排队中与失败为 null。
     * 给 ID 而不是订单号：订单号的拼法归 order 服务，营销侧复制一份格式反而多一处要同步的地方，
     * 前端拿这个 ID 走订单详情接口即可。
     */
    private Long orderId;

    /** 失败原因或排队提示，前端可直接展示 */
    private String message;

    public static SeckillGrabResultVO of(SeckillGrabStatus status, String message, Long orderId) {
        SeckillGrabResultVO vo = new SeckillGrabResultVO();
        vo.setStatus(status.getCode());
        vo.setStatusText(status.getText());
        vo.setMessage(message);
        vo.setOrderId(orderId);
        return vo;
    }
}
