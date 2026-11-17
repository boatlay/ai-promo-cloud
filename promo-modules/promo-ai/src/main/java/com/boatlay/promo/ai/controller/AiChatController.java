package com.boatlay.promo.ai.controller;

import com.boatlay.promo.ai.support.AiModelCaller;
import com.boatlay.promo.ai.tool.PromoRuleTool;
import com.boatlay.promo.api.marketing.SeckillActivityClient;
import com.boatlay.promo.common.core.result.Result;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * AI 大模型连通性验证接口：跑通一次最小可用的 ChatClient 调用，并挂载营销规则工具。
 *
 * <p>定位：本接口是"冒烟测试"性质的入口，用于验证 Spring AI Alibaba
 * 与 DashScope 的链路（依赖、API Key、模型配置）是否就绪，
 * 后续营销 Copilot 的业务接口会在此基础上另行封装。
 *
 * <p>租户是可选的：不带租户时只回答通用规则，带了才会按该租户查活动实况——
 * 冒烟测试不必凑一个假租户，但任何一次实况查询都不越过租户边界。
 */
@RestController
@RequestMapping("/ai/chat")
public class AiChatController {

    private final ChatClient chatClient;

    private final SeckillActivityClient activityClient;

    private final AiModelCaller modelCaller;

    /**
     * ChatClient.Builder 由 spring-ai-alibaba-starter 自动装配，
     * 内置 DashScope 的默认实现；build() 后可复用同一个客户端实例。
     */
    public AiChatController(ChatClient.Builder chatClientBuilder, SeckillActivityClient activityClient,
                            AiModelCaller modelCaller) {
        this.chatClient = chatClientBuilder.build();
        this.activityClient = activityClient;
        this.modelCaller = modelCaller;
    }

    /**
     * 同步调用大模型，返回完整回复文本。
     *
     * <p>tools() 把对象上所有 @Tool 方法注册给模型：本轮问题命中工具描述时，
     * 框架自动完成"模型请求调用 → 本地执行 → 结果回填 → 二次生成"的循环，
     * 无需业务代码干预，日志中可见 function 调用轨迹。
     *
     * <p>工具按请求新建：租户只能从请求头拿，构造时锁进工具实例，
     * 不做成单例 Bean 就不会把上一个请求的租户串到下一个。
     *
     * <p>同样走 AiModelCaller：冒烟口也是真花钱的一次模型调用，
     * 漏掉它会让"成本观测"在多轮工具调用（一次请求多次模型往返）时失明。
     *
     * @param prompt 用户输入的提示词
     * @return 模型生成的回复
     */
    @GetMapping
    public Result<String> chat(@RequestParam("prompt") String prompt,
                               @RequestHeader(value = "X-Tenant-Id", required = false) String tenantId) {
        String answer = modelCaller.call("chat", chatClient.prompt()
                .tools(new PromoRuleTool(activityClient, tenantId))
                .user(prompt));
        return Result.ok(answer);
    }
}
