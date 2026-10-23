package com.boatlay.promo.marketing.enums;

/**
 * 抢购结果状态：排队中 / 下单成功 / 下单失败 / 无抢购记录。
 *
 * <p>这是秒杀链路的进度状态，与订单状态机是两套编码，不复用。
 * 订单的终态由 order 维护，这里只回答"这一次抢购落到哪一步了"。
 */
public enum SeckillGrabStatus {

    /** 额度已扣、消息已投递，订单还在异步落单中 */
    QUEUED(0, "排队中"),

    /** 订单服务已建单成功 */
    SUCCESS(1, "下单成功"),

    /** 落单失败，名额已回补，可重新抢购 */
    FAILED(2, "下单失败"),

    /** 没有这个用户这次抢购的结果记录：没抢过，或结果缓存已过期 */
    NONE(3, "无抢购记录");

    private final int code;

    private final String text;

    SeckillGrabStatus(int code, String text) {
        this.code = code;
        this.text = text;
    }

    public int getCode() {
        return code;
    }

    public String getText() {
        return text;
    }
}
