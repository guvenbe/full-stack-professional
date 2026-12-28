package com.amigoscode.assistant.support;

import com.amigoscode.assistant.embedding.TransformersEmbedder;

/**
 * One real all-MiniLM-L6-v2 per test JVM. First run downloads ~87 MB (model) into
 * ~/.cache/assistant-service/models and DJL's ~200 MB PyTorch natives into ~/.djl.ai;
 * CI caches both directories.
 */
public final class RealModel {

    public static final TransformersEmbedder EMBEDDER = new TransformersEmbedder(
            System.getProperty("user.home") + "/.cache/assistant-service/models");

    private RealModel() {
    }

    public static double cosine(float[] a, float[] b) {
        double dot = 0, na = 0, nb = 0;
        for (int i = 0; i < a.length; i++) {
            dot += a[i] * b[i];
            na += a[i] * a[i];
            nb += b[i] * b[i];
        }
        return dot / (Math.sqrt(na) * Math.sqrt(nb));
    }
}
