package com.boatlay.promo.order.config;

import com.boatlay.promo.common.security.perm.PermissionInterceptor;
import com.boatlay.promo.order.security.OrderPermChecker;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Lazy;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.util.List;

/**
 * Web MVC 配置：注册接口权限拦截器，覆盖本服务全部 /order 接口。
 * 拦截器与判定实现均为手动构造——公共包不注册 Bean，判定来源由本服务决定。
 *
 * <p>与商品服务同样踩过这个坑：OrderPermChecker 经 Feign 回源 sys，Feign 自动装配
 * 又依赖 WebMvc 基础设施，若在本配置类构造期就把它拉起来会形成循环。
 * @Lazy 注入代理，把 bean 解析推迟到首次拦截发生时。
 */
@Configuration
public class WebMvcConfig implements WebMvcConfigurer {

    /** Spring 自带 XML 转换器（Jackson XML、JAXB、Source）都在这个包下 */
    private static final String XML_CONVERTER_PACKAGE = "org.springframework.http.converter.xml.";

    private final OrderPermChecker orderPermChecker;

    public WebMvcConfig(@Lazy OrderPermChecker orderPermChecker) {
        this.orderPermChecker = orderPermChecker;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(new PermissionInterceptor(orderPermChecker))
                .addPathPatterns("/order/**");
    }

    /**
     * 出参固定为 JSON。
     * ShardingSphere-JDBC 传递引入了 jackson-dataformat-xml，默认内容协商把它注册在 Jackson JSON 之前，
     * 客户端不带 Accept 或带 &#42;/&#42; 时会拿到 {@code application/xml} 的
     * {@code <Result><code>200</code></Result>}，前端与支付侧按 JSON 解析全部失败。
     * 本服务对外只有 JSON 一种形态，把 XML 类转换器摘掉即可；
     * 不改依赖树是为了不碰 ShardingSphere 自身的运行期类加载。
     * 判定按转换器所在包做：它的声明媒体类型在不同 Spring 版本上并不一致，
     * 靠媒体类型筛会漏。
     */
    @Override
    public void extendMessageConverters(List<HttpMessageConverter<?>> converters) {
        converters.removeIf(WebMvcConfig::isXmlConverter);
    }

    private static boolean isXmlConverter(HttpMessageConverter<?> converter) {
        return converter.getClass().getName().startsWith(XML_CONVERTER_PACKAGE);
    }
}
