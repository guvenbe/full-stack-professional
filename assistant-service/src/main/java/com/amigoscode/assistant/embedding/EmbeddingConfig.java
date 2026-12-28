package com.amigoscode.assistant.embedding;

import com.amigoscode.assistant.config.AssistantProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class EmbeddingConfig {

    /*
     * Alternative: Spring AI's auto-configured EmbeddingModel + PgVectorStore would hide all of this
     * (and the SQL in CourseChunkRepository) behind vectorStore.add(docs) / similaritySearch(query).
     * We wire it by hand on purpose: this is a course, and the SQL is the lesson.
     */
    @Bean(destroyMethod = "close")
    Embedder embedder(AssistantProperties props) {
        return new TransformersEmbedder(props.embedding().cacheDir());
    }
}
