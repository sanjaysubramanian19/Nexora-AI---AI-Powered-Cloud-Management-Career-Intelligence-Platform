package com.clouddeploy.config;

import com.clouddeploy.service.ai.AIProvider;
import com.clouddeploy.service.ai.GeminiAIProvider;
import com.clouddeploy.service.ai.MockAIProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;

/**
 * Selects the active {@link AIProvider}. Defaults to Google Gemini Free Tier.
 * Does not automatically switch to any paid provider.
 */
@Configuration
public class AIProviderConfig {

    @Value("${ai.provider:gemini}")
    private String configuredProvider;

    @Bean
    @Primary
    public AIProvider aiProvider(GeminiAIProvider geminiAIProvider, MockAIProvider mockProvider) {
        if ("mock".equalsIgnoreCase(configuredProvider)) {
            return mockProvider;
        }
        return geminiAIProvider;
    }
}
