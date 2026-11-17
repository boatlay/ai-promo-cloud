package com.boatlay.promo.sys.controller;

import com.baomidou.mybatisplus.core.toolkit.StringUtils;
import com.boatlay.promo.common.core.exception.BizException;
import com.boatlay.promo.common.core.result.Code;
import com.boatlay.promo.common.core.result.PageResult;
import com.boatlay.promo.common.core.result.Result;
import com.boatlay.promo.common.security.perm.RequiresPerms;
import com.boatlay.promo.sys.dto.TenantCreateRequest;
import com.boatlay.promo.sys.dto.TenantPageQuery;
import com.boatlay.promo.sys.dto.TenantProvisionVO;
import com.boatlay.promo.sys.dto.TenantVO;
import com.boatlay.promo.sys.service.TenantService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 租户管理接口：路径 /sys/tenants，与网关路由前缀一致。
 * 开通与列表都是平台级动作，只有平台运营（默认租户下的内置超管，吃 "*" 哨兵）持有 sys:tenant:create 才进得来；
 * 各租户管理员的角色按商家菜单模板创建，不含该权限，故既不能自我开租户，也看不到全平台商户盘子。
 */
@Slf4j
@RestController
@RequestMapping("/sys")
@RequiredArgsConstructor
public class TenantController {

    private final TenantService tenantService;

    /**
     * 开通租户：一个事务内落齐租户主表、三类内置身份角色、商家菜单授权与管理员账号。
     * 200    成功，data 为开通结果（租户ID、管理员ID、克隆菜单数等）
     * 400    参数非法、租户编码已存在，或管理员用户名已被占用
     * 401    缺少身份信息 Header
     * 403    非平台运营（默认租户）发起，或无 sys:tenant:create 权限
     */
    @RequiresPerms("sys:tenant:create")
    @PostMapping("/tenants")
    public Result<TenantProvisionVO> provision(
            @RequestHeader(value = "X-Tenant-Id", required = false) String tenantId,
            @Valid @RequestBody TenantCreateRequest request) {
        requireTenant(tenantId);
        return Result.ok(tenantService.provision(tenantId, request));
    }

    /**
     * 租户列表：全平台商户租户，按创建时间倒序，keyword 同时模糊匹配编码与名称。
     * 200    成功，data 为 { records, total, pageNum, pageSize }
     * 401    缺少身份信息 Header
     * 403    非平台运营（默认租户）发起，或无 sys:tenant:create 权限
     */
    @RequiresPerms("sys:tenant:create")
    @GetMapping("/tenants")
    public Result<PageResult<TenantVO>> page(
            @RequestHeader(value = "X-Tenant-Id", required = false) String tenantId,
            @ModelAttribute TenantPageQuery query) {
        requireTenant(tenantId);
        return Result.ok(tenantService.page(tenantId, query));
    }

    /**
     * Header 设为非必填再自行校验：框架缺头异常不在全局处理器覆盖范围内，
     * 直接抛会掉进 500 兜底，把"没带身份"这个真实原因掩蔽掉。与角色、用户服务同一口径。
     */
    private void requireTenant(String tenantId) {
        if (StringUtils.isBlank(tenantId)) {
            throw new BizException(Code.UNAUTHORIZED, "缺少身份信息 Header，请经网关访问");
        }
    }
}
