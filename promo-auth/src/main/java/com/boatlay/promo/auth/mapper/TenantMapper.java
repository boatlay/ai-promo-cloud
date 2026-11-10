package com.boatlay.promo.auth.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.boatlay.promo.auth.entity.Tenant;
import org.apache.ibatis.annotations.Mapper;

/**
 * tenant 单表访问：注册时按 tenant_code 查开通中的租户，只查存在性不区分状态——
 * 对外统一答"不存在或已停用"，免得注册接口变成探测哪些租户开通了的探针。
 */
@Mapper
public interface TenantMapper extends BaseMapper<Tenant> {
}
