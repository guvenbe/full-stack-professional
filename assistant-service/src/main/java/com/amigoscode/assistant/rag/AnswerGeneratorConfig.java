package com.amigoscode.assistant.rag;

import com.amigoscode.assistant.config.AssistantProperties;
import com.amigoscode.assistant.config.AssistantProperties.Provider;
import com.anthropic.client.okhttp.AnthropicOkHttpClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class AnswerGeneratorConfig {

    private static final Logger log = LoggerFactory.getLogger(AnswerGeneratorConfig.class);

    @Bean
    CredentialsDetector credentialsDetector() {
        return CredentialsDetector.system();
    }

    @Bean
    AnswerGenerator answerGenerator(AssistantProperties props, CredentialsDetector detector) {
        boolean credentials = detector.credentialsPresent();
        if (useClaude(props.llm().provider(), credentials)) {
            if (!credentials) {
                log.warn("assistant.llm.provider=claude but no Anthropic credentials were found; calls will fail");
            }
            log.info("Answers by Claude ({}, effort {})", props.llm().model(), props.llm().effort());
            // fromEnv(): ANTHROPIC_API_KEY, or the profile `ant auth login` wrote. No key in our config.
            return new ClaudeAnswerGenerator(AnthropicOkHttpClient.fromEnv(), props.llm());
        }
        log.info("No LLM configured: answers are retrieval-only (top passages)");
        return new RetrievalOnlyAnswerGenerator();
    }

    /** The whole selection rule, as a pure function so it's trivial to test. */
    static boolean useClaude(Provider provider, boolean credentialsPresent) {
        return switch (provider == null ? Provider.AUTO : provider) {
            case CLAUDE -> true;
            case RETRIEVAL_ONLY -> false;
            case AUTO -> credentialsPresent;
        };
    }
}
