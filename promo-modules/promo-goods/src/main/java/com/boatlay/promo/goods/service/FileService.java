package com.boatlay.promo.goods.service;

import com.aliyun.oss.OSS;
import com.boatlay.promo.common.core.exception.BizException;
import com.boatlay.promo.common.core.result.Code;
import com.boatlay.promo.goods.config.OssProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/**
 * 商品图片上传：文件直存阿里云 OSS，本服务不落盘，只回传可访问 URL。
 *
 * <p>objectKey 按 goods/yyyy/MM/dd 分目录，文件名取 UUID 防重名覆盖；
 * 桶需为公共读或绑定自定义域名，返回的 URL 才能被前端直接访问。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class FileService {

    /** 允许的图片扩展名白名单：只接受静态图，拒绝可执行/脚本类文件 */
    private static final Set<String> ALLOWED_EXT = Set.of("jpg", "jpeg", "png", "gif", "webp", "bmp");

    /** objectKey 日期目录格式，按月分片便于 OSS 生命周期规则管理 */
    private static final DateTimeFormatter DATE_PATH = DateTimeFormatter.ofPattern("yyyy/MM/dd");

    private final OSS ossClient;

    private final OssProperties ossProperties;

    /**
     * 上传单张图片，返回可公网访问的 URL。
     *
     * @param file 前端以 multipart/form-data 提交的图片
     * @return 图片访问地址
     */
    public String upload(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new BizException(Code.PARAM_INVALID, "上传文件不能为空");
        }
        String ext = resolveExtension(file.getOriginalFilename());

        String objectKey = "goods/" + LocalDate.now().format(DATE_PATH)
                + "/" + UUID.randomUUID().toString().replace("-", "") + "." + ext;
        try (var in = file.getInputStream()) {
            ossClient.putObject(ossProperties.getBucketName(), objectKey, in);
        } catch (IOException | RuntimeException e) {
            log.error("图片上传失败 objectKey={} name={}", objectKey, file.getOriginalFilename(), e);
            throw new BizException(Code.SYSTEM_ERROR, "图片上传失败，请稍后重试");
        }

        String url = buildUrl(objectKey);
        log.info("图片上传成功 objectKey={} url={}", objectKey, url);
        return url;
    }

    /** 删除对象：仅按 objectKey 删除，URL 由调用方在业务层先行校验归属。 */
    public void delete(String objectKey) {
        if (objectKey == null || objectKey.isBlank()) {
            return;
        }
        ossClient.deleteObject(ossProperties.getBucketName(), objectKey);
        log.info("图片删除 objectKey={}", objectKey);
    }

    /** 取扩展名并校验白名单，统一转小写；无扩展名或不在白名单直接拒绝。 */
    private String resolveExtension(String filename) {
        if (filename == null) {
            throw new BizException(Code.PARAM_INVALID, "文件名非法");
        }
        int dot = filename.lastIndexOf('.');
        if (dot < 0 || dot == filename.length() - 1) {
            throw new BizException(Code.PARAM_INVALID, "文件缺少扩展名");
        }
        String ext = filename.substring(dot + 1).toLowerCase(Locale.ROOT);
        if (!ALLOWED_EXT.contains(ext)) {
            throw new BizException(Code.PARAM_INVALID, "仅支持图片格式：" + ALLOWED_EXT);
        }
        return ext;
    }

    /** 拼接访问 URL：配置了 urlPrefix（自定义/CDN 域名）优先用它，否则回退默认公网地址。 */
    private String buildUrl(String objectKey) {
        String prefix = ossProperties.getUrlPrefix();
        if (prefix == null || prefix.isBlank()) {
            prefix = "https://" + ossProperties.getBucketName() + "." + ossProperties.getEndpoint();
        }
        // 去掉结尾斜杠，避免与 objectKey 拼接出双斜杠
        if (prefix.endsWith("/")) {
            prefix = prefix.substring(0, prefix.length() - 1);
        }
        return prefix + "/" + objectKey;
    }
}
