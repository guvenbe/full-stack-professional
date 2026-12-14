package com.amigoscode.assistant.course;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Reciprocal Rank Fusion (Cormack, Clarke & Büttcher, 2009), the same math as the {@code fused}
 * CTE in {@link CourseChunkRepository#hybrid}, in plain Java so it can be unit tested and read.
 * <pre>
 *   score(d) = Σ over rankings r:  1 / (k + rank_r(d))      (rank starts at 1; absent = 0)
 * </pre>
 * k (usually 60) damps the head: with k = 60, rank 1 scores 1/61 ≈ 0.0164 and rank 2 scores
 * 1/62 ≈ 0.0161, so being near the top in BOTH lists beats being first in only one.
 */
public final class RrfFusion {

    private RrfFusion() {
    }

    public record Fused<T>(T item, double score, List<Integer> ranks) {
    }

    /** @param rankings each list is best-first; items are compared with equals() */
    @SafeVarargs
    public static <T> List<Fused<T>> fuse(int k, List<T>... rankings) {
        if (k < 0) {
            throw new IllegalArgumentException("k must be >= 0");
        }
        Map<T, double[]> scores = new LinkedHashMap<>();
        Map<T, List<Integer>> ranks = new LinkedHashMap<>();
        for (int r = 0; r < rankings.length; r++) {
            List<T> ranking = rankings[r];
            for (int i = 0; i < ranking.size(); i++) {
                T item = ranking.get(i);
                int rank = i + 1;
                scores.computeIfAbsent(item, x -> new double[1])[0] += 1.0 / (k + rank);
                List<Integer> itemRanks = ranks.computeIfAbsent(item, x -> {
                    List<Integer> blank = new ArrayList<>();
                    for (int j = 0; j < rankings.length; j++) {
                        blank.add(null);
                    }
                    return blank;
                });
                if (itemRanks.get(r) == null) {
                    itemRanks.set(r, rank);
                }
            }
        }
        return scores.entrySet().stream()
                .map(e -> new Fused<>(e.getKey(), e.getValue()[0], ranks.get(e.getKey())))
                .sorted(Comparator.comparingDouble((Fused<T> f) -> f.score()).reversed())
                .toList();
    }
}
