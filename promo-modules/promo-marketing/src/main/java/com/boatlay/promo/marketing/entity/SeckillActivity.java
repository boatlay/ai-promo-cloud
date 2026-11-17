package com.boatlay.promo.marketing.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.extension.handlers.JacksonTypeHandler;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Map;

/**
 * 秒杀活动：一次爆款限量售卖的配置，粒度绑到 SKU。
 * 库存额度在创建活动时从 goods 的 SKU 库存里划走（只圈量不计销量），活动期内真正对外的是 Redis 中那份额度，
 * 本行的 total_stock 记录划走了多少，是活动结束时回补与事后对账的依据。
 * 商品字段是建活动一刻的快照，specs 为 JSON 列，读写经 JacksonTypeHandler 自动互转。
 * 时间字段由数据库默认值维护，本类只读。
 */
@Data
@TableName(value = "seckill_activity", autoResultMap = true)
public class SeckillActivity {

    /** 雪花 ID：insert 时由 MyBatis-Plus 生成 */
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;

    /** 租户 ID：多租户数据隔离的根 */
    private String tenantId;

    /** 商品 SPU ID，详情页跳转与订单项快照需要 */
    private Long spuId;

    /** 商品 SKU ID：秒杀按 SKU 粒度抢 */
    private Long skuId;

    /** SKU 编码快照 */
    private String skuCode;

    /** 商品标题快照 */
    private String productTitle;

    /** SKU 图片 URL 快照 */
    private String skuImage;

    /** 规格键值对快照，如 {"颜色":"红","内存":"8G"} */
    @TableField(typeHandler = JacksonTypeHandler.class)
    private Map<String, String> specs;

    /** 商品原价快照：校验秒杀价必须让利，并供详情页展示划线价 */
    private BigDecimal originalPrice;

    /** 活动名称 */
    private String activityName;

    /** 秒杀价：异步落单时覆盖商品原价 */
    private BigDecimal seckillPrice;

    /** 活动圈定库存 */
    private Integer totalStock;

    /** 每人限购件数，当前固定 1 */
    private Integer perUserLimit;

    /**
     * 状态：0 待圈量（创建中，对外不可见）; 1 进行中（已圈量并预热 Redis）; 2 已结束; 3 已取消。
     * 0 是创建流程的中间态，停久了会被定时任务判定为中断；清理时先把它置成 3 占住这一行，
     * 还完库存再连行删掉，所以 3 只会短暂出现在库里。
     */
    private Integer status;

    /** 活动开始时间 */
    private LocalDateTime startAt;

    /** 活动结束时间 */
    private LocalDateTime endAt;

    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;
}
