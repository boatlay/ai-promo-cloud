package com.boatlay.promo.ai.dto;

/**
 * 活动草稿请求：商家用一句话描述排期需求，SKU 单独指定。
 *
 * <p>SKU 不做自然语言抽取——活动必须绑到一个确定的 SKU 上，
 * 让模型从描述里猜 ID 是不可接受的错误来源；商品标题、原价、规格由服务端查快照补全。
 */
public record ActivityDraftRequest(String requirement, Long skuId) {
}
