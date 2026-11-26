package com.example.ticket.ai;

import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** 基于 Spring AI ChatClient，走 OpenAI 兼容协议（百炼、DeepSeek 等都可以）。 */
@Slf4j
@Component
public class SpringAiLlmClient implements LlmClient {
    private final ChatClient chatClient;
    private final boolean enabled;

    public SpringAiLlmClient(ChatClient.Builder builder,
                             @Value("${spring.ai.openai.api-key}") String apiKey,
                             @Value("${app.ai.enabled}") boolean enabled) {
        this.chatClient = builder.build();
        this.enabled = enabled && apiKey != null && !apiKey.isBlank() && !"not-configured".equals(apiKey);
        if (!this.enabled) {
            log.warn("未配置 LLM_API_KEY，工单分类将全部使用规则");
        }
    }

    @Override
    public String chat(String system, String user) {
        return chatClient.prompt().system(system).user(user).call().content();
    }

    @Override
    public boolean available() {
        return enabled;
    }
}
