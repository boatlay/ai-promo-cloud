package com.boatlay.promo.sys.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.boatlay.promo.sys.entity.UserRole;
import org.apache.ibatis.annotations.Mapper;

/**
 * sys_user_role 关联表访问：分配角色即"先删旧关联、再批量插新关联"。
 */
@Mapper
public interface UserRoleMapper extends BaseMapper<UserRole> {
}
