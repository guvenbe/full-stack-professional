package com.amigoscode.assistant.support;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;

import java.util.concurrent.Executor;

/** Runs the SSE work on the request thread, so a MockMvc test sees every event deterministically. */
@TestConfiguration
public class SyncStreamExecutor {

    @Bean
    Executor assistantStreamExecutor() {
        return Runnable::run;
    }
}
