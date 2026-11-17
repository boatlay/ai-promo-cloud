package com.boatlay.promo.api.sys;

import com.boatlay.promo.common.core.result.Result;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;

import java.util.List;

/**
 * 系统服务权限查询客户端：供其他微服务回源用户权限集合。
 * 服务间直连（lb://promo-sys），对应 sys 的内部接口，网关无该前缀路由、外部不可达。
 */
@FeignClient(name = "promo-sys", path = "/internal")
public interface SysPermClient {

    /**
     * 查询用户权限标识集合。
     * data 为权限标识列表，超管返回哨兵 ["*"]；用户或权限数据缺失时返回空数组。
     */
    @GetMapping("/users/{userId}/perms")
    Result<List<String>> getUserPerms(@PathVariable("userId") Long userId);
}
