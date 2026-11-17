package com.boatlay.promo.sys.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.boatlay.promo.sys.entity.Menu;
import org.apache.ibatis.annotations.Mapper;

/**
 * sys_menu 访问：菜单树查询与角色授权的菜单有效性校验。
 */
@Mapper
public interface MenuMapper extends BaseMapper<Menu> {
}
