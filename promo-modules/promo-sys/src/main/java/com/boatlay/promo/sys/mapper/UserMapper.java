package com.boatlay.promo.sys.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.boatlay.promo.sys.entity.SysUser;
import org.apache.ibatis.annotations.Mapper;

/**
 * sys_user 单表访问（跨库 promo_auth）：分页列表用 Page + Wrapper，复杂查询再扩展 XML。
 */
@Mapper
public interface UserMapper extends BaseMapper<SysUser> {
}
