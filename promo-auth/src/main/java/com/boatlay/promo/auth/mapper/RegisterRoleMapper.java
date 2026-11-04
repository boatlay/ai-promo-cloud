package com.boatlay.promo.auth.mapper;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/**
 * 注册时按角色编码绑定身份。
 *
 * 角色表与关联表都在 promo_sys 库，而本服务连的是 promo_auth，
 * 所以表名带库前缀——这和 promo-sys 里 SysUser 实体写
 * {@code @TableName("promo_auth.sys_user")} 是同一套跨库约定，只是方向相反。
 * 这样注册绑角色不需要额外引入 Feign，也不必让 sys 服务开一个无鉴权的内部接口。
 */
@Mapper
public interface RegisterRoleMapper {

    /** 只取启用中的角色：停用角色不能作为注册身份 */
    @Select("SELECT id FROM promo_sys.sys_role "
            + "WHERE tenant_id = #{tenantId} AND role_code = #{roleCode} AND status = 1 LIMIT 1")
    Long findRoleId(@Param("tenantId") String tenantId, @Param("roleCode") String roleCode);

    /** 重复绑定直接忽略：注册流程本身已保证用户是新建的，这里只是防御 */
    @Insert("INSERT IGNORE INTO promo_sys.sys_user_role (user_id, role_id) "
            + "VALUES (#{userId}, #{roleId})")
    int bindRole(@Param("userId") Long userId, @Param("roleId") Long roleId);
}
