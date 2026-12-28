package com.amigoscode.assistant.course;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

class RrfFusionTest {

    /**
     * The worked example from Chapter 17:
     * vector  ranking: A, B, C
     * keyword ranking: C, A, D
     * k = 60:
     *   A = 1/61 + 1/62 = 0.032522
     *   C = 1/63 + 1/61 = 0.032266
     *   B = 1/62        = 0.016129
     *   D = 1/63        = 0.015873
     */
    @Test
    void workedExample() {
        var fused = RrfFusion.fuse(60, List.of("A", "B", "C"), List.of("C", "A", "D"));

        assertThat(fused).extracting(RrfFusion.Fused::item).containsExactly("A", "C", "B", "D");
        assertThat(fused.get(0).score()).isCloseTo(1.0 / 61 + 1.0 / 62, within(1e-12));
        assertThat(fused.get(1).score()).isCloseTo(1.0 / 63 + 1.0 / 61, within(1e-12));
        assertThat(fused.get(2).score()).isCloseTo(1.0 / 62, within(1e-12));
        assertThat(fused.get(3).score()).isCloseTo(1.0 / 63, within(1e-12));
        assertThat(fused.get(0).ranks()).containsExactly(1, 2);
        assertThat(fused.get(3).ranks()).containsExactly(null, 3);
    }

    @Test
    void agreementBeatsASingleFirstPlace() {
        // X is first in one list only; Y is third in both
        var fused = RrfFusion.fuse(60, List.of("X", "a", "Y"), List.of("b", "c", "Y"));
        assertThat(fused.getFirst().item()).isEqualTo("Y");
    }

    @Test
    void smallKMakesTheTopRankDominate() {
        // same input, k = 0: rank 1 is worth 1.0, two third places only 2/3
        var fused = RrfFusion.fuse(0, List.of("X", "a", "Y"), List.of("b", "c", "Y"));
        assertThat(fused.getFirst().item()).isIn("X", "b");
    }

    @Test
    void emptyAndSingleLists() {
        assertThat(RrfFusion.fuse(60, List.<String>of(), List.of())).isEmpty();
        assertThat(RrfFusion.fuse(60, List.of("only"))).singleElement()
                .satisfies(f -> assertThat(f.score()).isCloseTo(1.0 / 61, within(1e-12)));
    }
}
