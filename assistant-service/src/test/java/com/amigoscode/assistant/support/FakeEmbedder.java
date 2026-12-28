package com.amigoscode.assistant.support;

import com.amigoscode.assistant.embedding.Embedder;

import java.util.Locale;

/**
 * A deterministic stand-in for the real model: the "hashing trick" bag of words. Each lowercase
 * word adds 1 to dimension hash(word) % 384, then the vector is normalised. Texts that share words
 * end up close; texts with no words in common are orthogonal. No meaning, but no download either,
 * and plenty for testing plumbing (SQL, controllers, Kafka) where the model is not the subject.
 */
public class FakeEmbedder implements Embedder {

    @Override
    public int dimensions() {
        return 384;
    }

    @Override
    public float[] embed(String text) {
        float[] v = new float[384];
        for (String word : text.toLowerCase(Locale.ROOT).split("[^a-z0-9]+")) {
            if (word.length() > 2) {
                v[Math.floorMod(word.hashCode(), 384)] += 1f;
            }
        }
        double norm = 0;
        for (float x : v) {
            norm += x * x;
        }
        if (norm == 0) {
            v[0] = 1f;
            return v;
        }
        float n = (float) Math.sqrt(norm);
        for (int i = 0; i < v.length; i++) {
            v[i] /= n;
        }
        return v;
    }
}
