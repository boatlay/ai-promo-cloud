package com.boatlay.promo.auth.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.boatlay.promo.auth.entity.SysUser;
import org.apache.ibatis.annotations.Mapper;

/**
 * sys_user 单表访问：登录查询只用 selectOne，复杂查询再扩展 XML。
 */
@Mapper
public interface UserMapper extends BaseMapper<SysUser> {
}
