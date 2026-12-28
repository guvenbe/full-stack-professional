package com.amigoscode.assistant.embedding;

import org.junit.jupiter.api.Test;

import static com.amigoscode.assistant.support.RealModel.EMBEDDER;
import static com.amigoscode.assistant.support.RealModel.cosine;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Sanity checks on the REAL model: does "closeness" mean what we hope it means?
 * Absolute similarity values depend on the model, so we assert ORDER, not exact numbers.
 */
class EmbeddingSemanticsTest {

    private static final String TRANSACTIONS = "Rollback rules: @Transactional rolls back on unchecked "
            + "exceptions. A checked exception commits unless you add rollbackFor, and the database "
            + "returns to the state before the transaction started.";
    private static final String CSS = "Chakra UI 3 styling: set colorPalette on a Button, use padding "
            + "and margin props, and switch the theme with a custom system config and CSS variables.";

    @Test
    void producesNormalSizedVectors() {
        float[] v = EMBEDDER.embed("hello world");
        assertThat(v).hasSize(EMBEDDER.dimensions()).hasSize(384);
        assertThat(EMBEDDER.embedAll(java.util.List.of("a", "b"))).hasSize(2);
    }

    @Test
    void aQuestionAboutRollbackIsCloserToTransactionsThanToCss() {
        float[] question = EMBEDDER.embed("how do I roll back a transaction");
        double toTransactions = cosine(question, EMBEDDER.embed(TRANSACTIONS));
        double toCss = cosine(question, EMBEDDER.embed(CSS));

        System.out.printf("cos(question, transactions)=%.3f  cos(question, css)=%.3f%n", toTransactions, toCss);
        assertThat(toTransactions).isGreaterThan(toCss + 0.2);
    }

    @Test
    void meaningBeatsSharedWords() {
        // "left" in two senses: the query shares MORE words with the CSS sentence than with the deletion one
        float[] question = EMBEDDER.embed("which customers left us recently?");
        double deleted = cosine(question, EMBEDDER.embed("Ali closed their account and is no longer a customer."));
        double layout = cosine(question, EMBEDDER.embed("Align the customers table to the left in recent browsers."));

        System.out.printf("cos(left us, account closed)=%.3f  cos(left us, align left)=%.3f%n", deleted, layout);
        assertThat(deleted).isGreaterThan(layout);
    }

    @Test
    void sameTextSameVector() {
        assertThat(cosine(EMBEDDER.embed(CSS), EMBEDDER.embed(CSS))).isCloseTo(1.0, org.assertj.core.data.Offset.offset(1e-5));
    }
}
