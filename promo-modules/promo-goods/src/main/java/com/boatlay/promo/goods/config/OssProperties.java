package com.boatlay.promo.goods.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 阿里云 OSS 对象存储连接与桶配置。
 *
 * <p>配置项集中在 promo.oss.*，由 {@link OssConfig} 构建 OSSClient、FileService 上传时读取。
 * endpoint 为 OSS 地域节点（如 oss-cn-hangzhou.aliyuncs.com）；urlPrefix 为图片对外访问前缀，
 * 绑定自定义 / CDN 域名时填该域名，留空则由 FileService 回退拼接默认公网地址
 * {@code https://{bucketName}.{endpoint}}。
 */
@Data
@Component
@ConfigurationProperties(prefix = "promo.oss")
public class OssProperties {

    /** OSS 地域节点，如 oss-cn-hangzhou.aliyuncs.com */
    private String endpoint;

    /** 访问密钥 ID（RAM 子账号，建议仅授予目标桶的读写权限） */
    private String accessKeyId;

    /** 访问密钥 Secret */
    private String accessKeySecret;

    /** 图片存放桶名 */
    private String bucketName;

    /** 对外访问 URL 前缀，结尾不带斜杠；留空回退为 https://{bucketName}.{endpoint} */
    private String urlPrefix;
}
