package com.example.ticket.assist;

import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
public class SpringAiEmbeddingClient implements EmbeddingClient {
    private final EmbeddingModel model;
    private final boolean enabled;

    public SpringAiEmbeddingClient(ObjectProvider<EmbeddingModel> model,
                                   @Value("${spring.ai.openai.api-key}") String apiKey,
                                   @Value("${app.ai.enabled}") boolean enabled) {
        this.model = model.getIfAvailable();
        this.enabled = enabled && this.model != null && apiKey != null && !apiKey.isBlank()
                && !"not-configured".equals(apiKey);
    }

    @Override
    public boolean available() {
        return enabled;
    }

    @Override
    public List<float[]> embed(List<String> texts) {
        return model.embed(texts);
    }
}
