package com.amigoscode.assistant.embedding;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.transformers.TransformersEmbeddingModel;

import java.util.List;

/**
 * all-MiniLM-L6-v2 (sentence-transformers) exported to ONNX, run in-process by Spring AI's
 * {@link TransformersEmbeddingModel}: tokenizer (DJL HuggingFace tokenizers) -> ONNX Runtime ->
 * mean pooling over the token vectors -> one 384-dimensional vector per text.
 * <p>
 * Nothing leaves the machine and nothing costs money per call. First use downloads the model
 * (~87 MB) and tokenizer (~0.7 MB) into {@code cacheDir}; DJL also fetches its PyTorch native
 * library (~200 MB, into ~/.djl.ai or $DJL_CACHE_DIR) for the pooling step. Later starts are offline.
 * <p>
 * The model is loaded lazily, on the first {@link #embed} call, so a Spring context that never
 * embeds anything (or that replaces this bean in a test) never pays for loading it.
 */
public class TransformersEmbedder implements Embedder, AutoCloseable {

    private static final Logger log = LoggerFactory.getLogger(TransformersEmbedder.class);
    public static final int DIMENSIONS = 384;

    private final String cacheDir;
    private volatile TransformersEmbeddingModel model;

    public TransformersEmbedder(String cacheDir) {
        this.cacheDir = cacheDir;
    }

    @Override
    public int dimensions() {
        return DIMENSIONS;
    }

    @Override
    public float[] embed(String text) {
        return model().embed(text);
    }

    @Override
    public List<float[]> embedAll(List<String> texts) {
        return texts.isEmpty() ? List.of() : model().embed(texts);
    }

    private TransformersEmbeddingModel model() {
        TransformersEmbeddingModel m = model;
        if (m == null) {
            synchronized (this) {
                m = model;
                if (m == null) {
                    long start = System.nanoTime();
                    m = new TransformersEmbeddingModel();
                    m.setResourceCacheDirectory(cacheDir);
                    try {
                        m.afterPropertiesSet();
                    } catch (Exception e) {
                        throw new IllegalStateException("Could not load the embedding model", e);
                    }
                    log.info("Loaded all-MiniLM-L6-v2 in {} ms (cache: {})",
                            (System.nanoTime() - start) / 1_000_000, cacheDir);
                    model = m;
                }
            }
        }
        return m;
    }

    @Override
    public void close() throws Exception {
        if (model != null) {
            model.close();
        }
    }
}
