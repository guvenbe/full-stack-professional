package com.amigoscode.assistant.rag;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

@Configuration
public class StreamingConfig {

    /** A virtual thread per streaming answer: they spend nearly all their time waiting on Claude. */
    @Bean(destroyMethod = "close")
    ExecutorService assistantStreamExecutor() {
        return Executors.newVirtualThreadPerTaskExecutor();
    }
}
