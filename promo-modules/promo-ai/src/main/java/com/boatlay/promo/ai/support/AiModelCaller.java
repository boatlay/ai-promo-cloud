package com.boatlay.promo.ai.support;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.metadata.Usage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.stereotype.Component;

/**
 * 大模型调用出口：统一计时、记录 token 用量、取回答文本。
 *
 * <p>为什么值得单独收口：模型调用是按 token 计费的，可"花了多少"原先只存在于供应商后台。
 * 每次调用都用 chatResponse() 而不是 content()，才能拿到 usage；散在五个 Service 里各写一遍，
 * 迟早有人图省事退回 content()，成本口径就又断了。
 *
 * <p>这里只做观测，不改语义：不吞异常（由调用方决定翻译成什么文案），也不对空内容下结论
 * （文案生成与草稿生成的空结果处理不一样，判断留在各自业务里）。
 */
@Component
public class AiModelCaller {

    private static final Logger log = LoggerFactory.getLogger(AiModelCaller.class);

    /**
     * 发起一次同步调用并返回文本，文本可能为 null 或空白。
     *
     * @param scene 场景标识，进日志用于区分是哪个业务在烧 token
     * @param spec  已拼好 system/user/工具等参数的请求
     */
    public String call(String scene, ChatClient.ChatClientRequestSpec spec) {
        long start = System.nanoTime();
        ChatResponse response;
        try {
            response = spec.call().chatResponse();
        } catch (RuntimeException e) {
            // 调用失败也要有耗时，否则排查超时只能靠猜
            log.warn("大模型调用失败: scene={} elapsed={}ms", scene, elapsedMillis(start), e);
            throw e;
        }
        logUsage(scene, response, start);
        return text(response);
    }

    private String text(ChatResponse response) {
        if (response == null || response.getResult() == null || response.getResult().getOutput() == null) {
            return null;
        }
        return response.getResult().getOutput().getText();
    }

    private void logUsage(String scene, ChatResponse response, long start) {
        Usage usage = response == null || response.getMetadata() == null
                ? null
                : response.getMetadata().getUsage();
        // 个别兼容实现不回 usage，不能因此把一次成功的调用记成异常。
        // M6 在供应商未回 usage 时给的是 EmptyUsage（各计数为 0）而不是 null，
        // 原样记成 0 会让人以为这次调用没花钱，故总用量为 0 同样按未知处理。
        if (usage == null || usage.getTotalTokens() == null || usage.getTotalTokens() == 0) {
            log.info("大模型调用完成: scene={} elapsed={}ms tokens=unknown", scene, elapsedMillis(start));
            return;
        }
        log.info("大模型调用完成: scene={} elapsed={}ms promptTokens={} completionTokens={} totalTokens={}",
                scene, elapsedMillis(start),
                usage.getPromptTokens(), usage.getCompletionTokens(), usage.getTotalTokens());
    }

    private long elapsedMillis(long startNanos) {
        return (System.nanoTime() - startNanos) / 1_000_000;
    }
}
