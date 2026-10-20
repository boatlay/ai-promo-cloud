package com.boatlay.promo.order.security;

import com.boatlay.promo.common.core.exception.BizException;
import com.boatlay.promo.common.core.result.Code;
import com.boatlay.promo.order.dto.PayNotifyRequest;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Map;
import java.util.TreeMap;

/**
 * 支付回调验签：约定密钥 + HMAC-SHA256 的沙箱实现。
 *
 * 回调报文不带身份，验签就是它唯一的认证手段，因此校验失败按 401 处理而非 400——
 * 参数缺失与伪造签名是两类问题，混在一个码上排障时会误判。
 * 接支付宝/微信沙箱时只需把本类的算法换成官方验签，调用点不动。
 */
@Slf4j
@Component
public class PaySignVerifier {

    private static final String HMAC_ALGORITHM = "HmacSHA256";

    /** 密钥只参与生成签名串，不出现在拼串字段里，避免随报文外泄 */
    private static final String KEY_SUFFIX = "&key=";

    private final String secret;

    public PaySignVerifier(@Value("${promo.pay.notify-secret}") String secret) {
        this.secret = secret;
    }

    /** 校验签名，不通过直接抛 401，业务逻辑一行也不会执行 */
    public void verify(PayNotifyRequest request) {
        byte[] expected = sign(buildContent(request));
        byte[] provided;
        try {
            provided = HexFormat.of().parseHex(request.getSign());
        } catch (IllegalArgumentException e) {
            throw new BizException(Code.UNAUTHORIZED, "回调签名格式非法");
        }
        // 用 MessageDigest 的定长比较，短路比对会把签名校验做成可测的时序侧信道
        if (!MessageDigest.isEqual(expected, provided)) {
            log.warn("支付回调验签失败 orderNo={} outTradeNo={}", request.getOrderNo(), request.getOutTradeNo());
            throw new BizException(Code.UNAUTHORIZED, "回调签名校验失败");
        }
    }

    /**
     * 生成待签串：字段按名字典序拼接，sign 本身不参与。
     * 走 TreeMap 而不是手写拼接顺序，是为后续加字段时不会因为漏拼而签名对不上。
     * 金额用 toPlainString 原样进串，不带科学计数法，也不做四舍五入。
     */
    private String buildContent(PayNotifyRequest request) {
        Map<String, String> fields = new TreeMap<>();
        fields.put("orderNo", request.getOrderNo());
        fields.put("outTradeNo", request.getOutTradeNo());
        fields.put("payType", String.valueOf(request.getPayType()));
        fields.put("amount", request.getAmount().toPlainString());

        StringBuilder content = new StringBuilder();
        fields.forEach((name, value) -> content.append(content.isEmpty() ? "" : "&")
                .append(name).append('=').append(value));
        return content.append(KEY_SUFFIX).append(secret).toString();
    }

    private byte[] sign(String content) {
        try {
            Mac mac = Mac.getInstance(HMAC_ALGORITHM);
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), HMAC_ALGORITHM));
            return mac.doFinal(content.getBytes(StandardCharsets.UTF_8));
        } catch (java.security.GeneralSecurityException e) {
            // HmacSHA256 是 JDK 必备算法，走到这里属于环境异常
            throw new IllegalStateException("支付回调签名计算失败", e);
        }
    }
}
