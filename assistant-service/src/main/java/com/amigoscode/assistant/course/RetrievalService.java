package com.amigoscode.assistant.course;

import com.amigoscode.assistant.config.AssistantProperties;
import com.amigoscode.assistant.embedding.Embedder;
import org.springframework.stereotype.Service;

import java.util.List;

/** Question in, best passages out: embed the question once, then one hybrid SQL query. */
@Service
public class RetrievalService {

    private final CourseChunkRepository repository;
    private final Embedder embedder;
    private final AssistantProperties.Retrieval settings;

    public RetrievalService(CourseChunkRepository repository, Embedder embedder, AssistantProperties props) {
        this.repository = repository;
        this.embedder = embedder;
        this.settings = props.retrieval();
    }

    public List<SearchHit> retrieve(String question) {
        return retrieve(question, settings.topK());
    }

    public List<SearchHit> retrieve(String question, int topK) {
        float[] q = embedder.embed(question);
        return repository.hybrid(question, q, topK, settings.candidates(), settings.rrfK(), settings.efSearch());
    }
}
