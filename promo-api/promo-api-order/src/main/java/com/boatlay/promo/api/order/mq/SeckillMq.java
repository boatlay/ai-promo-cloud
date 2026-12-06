package com.boatlay.promo.api.order.mq;

/**
 * 秒杀链路的 MQ 约定：topic、消费组、延迟档位只在这里写一次。
 *
 * <p>发消息的是 marketing、订阅的是 order，常量放在两边都依赖的 api 模块里，
 * 是为了让双方引用同一个字面量——各自写一遍字符串，改一处漏一处，
 * 结果是消息发到没人订阅的 topic 上静默丢掉，这类问题在日志里最难查。
 */
public final class SeckillMq {

    private SeckillMq() {
    }

    /** 抢购预扣成功 → 由 order 建正式订单 */
    public static final String TOPIC_ORDER_CREATE = "seckill-order-create";

    /**
     * 建单结果 → 由 marketing 回写抢购结果缓存。
     * 前端轮询的是 Redis，不回填就永远停在"排队中"；用消息而不是让 order 反调 marketing，
     * 是为了不给建单事务后面挂一次同步 RPC。
     */
    public static final String TOPIC_ORDER_RESULT = "seckill-order-result";

    /** 秒杀单超时未支付 → 由 order 自发自控关单 */
    public static final String TOPIC_ORDER_TIMEOUT = "seckill-order-timeout";

    /**
     * 秒杀单已取消 → 由 marketing 归还活动名额。
     * 取消是 order 的动作，名额却是 marketing 的账：这边直接把商品库存加回去的话，
     * 那份量既留在活动额度里又回到商品货架，等于凭空多卖一件。
     */
    public static final String TOPIC_STOCK_RESTORE = "seckill-stock-restore";

    /**
     * 下单消息投递结果不明 → 由 marketing 延迟自查订单是否落成。
     * 回调报异常不等于消息没进 broker，当场回补会把"其实已投递"的单变成超发，
     * 所以判定推迟到订单侧能给出确定答案之后再做。
     */
    public static final String TOPIC_ORDER_RECONCILE = "seckill-order-reconcile";

    /** order 侧消费秒杀下单消息的消费组 */
    public static final String GROUP_ORDER_SECKILL = "promo-order-seckill";

    /** order 侧消费超时取消延迟消息的消费组 */
    public static final String GROUP_ORDER_TIMEOUT = "promo-order-timeout";

    /** marketing 侧消费建单结果的消费组 */
    public static final String GROUP_MARKETING_RESULT = "promo-marketing-result";

    /** marketing 侧消费名额回补消息的消费组 */
    public static final String GROUP_MARKETING_RESTORE = "promo-marketing-restore";

    /** marketing 侧消费下单对账消息的消费组 */
    public static final String GROUP_MARKETING_RECONCILE = "promo-marketing-reconcile";

    /**
     * 30 分钟对应的延迟等级。
     * RocketMQ 内置延迟档位为 1s 5s 10s 30s 1m 2m 3m 4m 5m 6m 7m 8m 9m 10m 20m 30m 1h 2h，
     * 第 16 档正好 30 分钟；本版本不支持任意时刻投递，超时时长只能取档位值。
     */
    public static final int DELAY_LEVEL_30_MINUTES = 16;

    /**
     * 对账延迟档位：2 分钟（第 6 档）。
     * 对账要等下单消息先被消费完：回调超时的消息可能还在 producer 重试或 broker 队列里，
     * 问得太早会错判成"订单没落成"，名额退掉之后订单又落库，一份额度卖了两回。
     * 30 秒只覆盖得住网络往返，压测里订单侧消费积压到 40 秒上下，对账抢跑误退了一批单；
     * 窗口至少要覆盖住积压时长，才谈得上"问一句就能拿到确定答案"。
     */
    public static final int DELAY_LEVEL_2_MINUTES = 6;

    /**
     * 消费失败后的最大重投次数。
     * 默认 16 次对建单这种场景没意义：数据库真挂了，重投十几次也只是把消费线程占满；
     * 三次不成就该进死信队列，留给人工处理，比在第 N 次重投里继续等要诚实。
     */
    public static final int MAX_RECONSUME_TIMES = 3;
}
