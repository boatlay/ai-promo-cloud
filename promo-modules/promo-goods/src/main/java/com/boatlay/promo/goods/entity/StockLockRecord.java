package com.boatlay.promo.goods.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 秒杀圈量台账：一次圈量一行，是"这批库存到底有没有被活动划走"的唯一凭据。
 *
 * <p>商品侧的 goods_sku 只记当前库存，减掉之后无从分辨是卖掉了、被活动圈走了还是扣错了；
 * 营销侧的活动行又只在自己库里，两边一对不上就只能靠人工翻日志。
 * 台账把这件事落成一行可查的数据，(biz_id, sku_id) 唯一，重复圈量命中即返回。
 *
 * <p>释放后改状态而不删行：删了就看不出"曾经圈过再还回来"，对账时会把一场正常结束的活动
 * 当成库存被凭空改大的异常。
 */
@Data
@TableName("goods_stock_lock_record")
public class StockLockRecord {

    /** 雪花 ID：insert 时由 MyBatis-Plus 生成 */
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;

    /** 租户 ID：多租户数据隔离的根 */
    private String tenantId;

    /** 被圈量的 SKU，关联 goods_sku.id */
    private Long skuId;

    /** 圈量业务号，取营销活动 ID，与 skuId 一起构成幂等键 */
    private Long bizId;

    /** 圈走的数量，即活动创建时的额度上限 */
    private Integer quantity;

    /** 状态：1 已圈量 2 已释放 */
    private Integer status;

    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;
}
