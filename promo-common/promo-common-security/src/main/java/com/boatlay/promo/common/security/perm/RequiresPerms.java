package com.boatlay.promo.common.security.perm;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 接口权限声明：标注在 Controller 方法上，由 PermissionInterceptor 校验。
 * 数组语义为满足任一即可，如 {"sys:menu:list", "sys:role:assign"}。
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
public @interface RequiresPerms {

    /** 所需权限标识，与 sys_menu.perms 取值一一对应 */
    String[] value();
}
