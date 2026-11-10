package com.boatlay.promo.sys.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.boatlay.promo.sys.entity.Tenant;
import org.apache.ibatis.annotations.Mapper;

/**
 * tenant 单表访问（跨库 promo_auth）：开通接口据此做 tenant_code 唯一性查重并落库。
 * 与 SysUser 走同一数据源、同一套 schema 前缀约定，故能与本库的角色/菜单写入共处一个事务。
 */
@Mapper
public interface TenantMapper extends BaseMapper<Tenant> {
}
