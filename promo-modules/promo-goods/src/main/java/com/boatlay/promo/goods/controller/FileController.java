package com.boatlay.promo.goods.controller;

import com.boatlay.promo.common.core.result.Result;
import com.boatlay.promo.common.security.perm.RequiresPerms;
import com.boatlay.promo.goods.service.FileService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/**
 * 商品图片上传接口：路径以 /goods 开头，与网关路由前缀保持一致。
 * 身份由网关解析 token 后经 X-User-Id / X-Tenant-Id 透传，本服务只信 Header。
 */
@Slf4j
@RestController
@RequestMapping("/goods")
@RequiredArgsConstructor
public class FileController {

    private final FileService fileService;

    /**
     * 上传商品图片：以 multipart/form-data 提交，存入 OSS 后返回可访问 URL，
     * 前端拿到 URL 再填入商品的 mainImage / image 字段。
     * 200    成功，data 为图片 URL
     * 400    文件为空或格式非图片
     */
    @RequiresPerms("goods:spu:create")
    @PostMapping("/files")
    public Result<String> upload(@RequestParam("file") MultipartFile file) {
        return Result.ok(fileService.upload(file));
    }
}
