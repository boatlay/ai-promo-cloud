package com.boatlay.promo.sys.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.boatlay.promo.sys.entity.RoleMenu;
import org.apache.ibatis.annotations.Mapper;

/**
 * sys_role_menu 关联表访问：删除角色时连带清空其菜单授权。
 */
@Mapper
public interface RoleMenuMapper extends BaseMapper<RoleMenu> {
}
