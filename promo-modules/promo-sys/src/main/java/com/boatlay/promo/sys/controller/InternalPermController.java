package com.boatlay.promo.sys.controller;

import com.boatlay.promo.common.core.result.Result;
import com.boatlay.promo.sys.service.UserService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 服务间内部接口：供其他微服务回源用户权限集合。
 * 网关只配置了 /auth、/sys、/goods 三条路由，/internal 前缀外部访问 404，
 * 仅服务间直连（lb://promo-sys）可达；调用方是服务而非用户，不挂 @RequiresPerms。
 */
@Slf4j
@RestController
@RequestMapping("/internal")
@RequiredArgsConstructor
public class InternalPermController {

    private final UserService userService;

    /**
     * 查询用户权限标识集合
     * 200    成功，data 为权限标识列表（超管为 ["*"]，无权限为空数组）
     */
    @GetMapping("/users/{userId}/perms")
    public Result<List<String>> userPerms(@PathVariable Long userId) {
        return Result.ok(List.copyOf(userService.resolvePerms(userId)));
    }
}
