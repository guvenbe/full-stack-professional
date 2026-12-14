package com.amigoscode.assistant.embedding;

import java.util.List;

/**
 * Turns text into a vector: texts with similar meaning end up close together.
 * <p>
 * Strategy pattern: the production implementation runs a local ONNX model
 * ({@link TransformersEmbedder}); tests can plug in a tiny deterministic fake.
 * Swapping in a hosted embedding API later would be one more implementation.
 */
public interface Embedder {

    /** Must match the column type: {@code embedding vector(384)}. */
    int dimensions();

    float[] embed(String text);

    default List<float[]> embedAll(List<String> texts) {
        return texts.stream().map(this::embed).toList();
    }
}
