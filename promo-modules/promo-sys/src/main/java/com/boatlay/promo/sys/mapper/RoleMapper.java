package com.boatlay.promo.sys.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.boatlay.promo.sys.entity.Role;
import org.apache.ibatis.annotations.Mapper;

/**
 * sys_role 单表访问：角色列表与校验查询。
 */
@Mapper
public interface RoleMapper extends BaseMapper<Role> {
}
