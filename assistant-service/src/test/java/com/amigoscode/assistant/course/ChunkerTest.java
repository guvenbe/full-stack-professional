package com.amigoscode.assistant.course;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ChunkerTest {

    private final Chunker chunker = new Chunker(30, 60, 6);

    private static String words(String prefix, int n) {
        return IntStream.range(0, n).mapToObj(i -> prefix + i).collect(Collectors.joining(" "));
    }

    private static ChapterSection section(String... blocks) {
        return new ChapterSection("05-transactions.html", "Chapter 5: Transactions", "rollback",
                "Rollback rules", List.of(blocks));
    }

    @Test
    void estimatesTokensAsFourThirdsOfWords() {
        assertThat(Chunker.estimateTokens("")).isZero();
        assertThat(Chunker.estimateTokens("one two three")).isEqualTo(4);   // ceil(3 * 4/3)
        assertThat(Chunker.estimateTokens("  a   b\n c ")).isEqualTo(4);
        assertThat(Chunker.estimateTokens(words("w", 300))).isEqualTo(400);
    }

    @Test
    void smallSectionBecomesOneChunk() {
        List<Chunk> chunks = chunker.chunk(section("Checked exceptions do not roll back.", "Use rollbackFor."));

        assertThat(chunks).singleElement().satisfies(c -> {
            assertThat(c.chunkIndex()).isZero();
            assertThat(c.content()).isEqualTo("Checked exceptions do not roll back.\nUse rollbackFor.");
            assertThat(c.sectionId()).isEqualTo("rollback");
        });
    }

    @Test
    void packsBlocksUpToTheTargetAndOverlapsTheTail() {
        // three blocks of 15 words (= 20 tokens each); target 30 tokens -> each block starts a new chunk
        List<Chunk> chunks = chunker.chunk(section(words("a", 15), words("b", 15), words("c", 15)));

        assertThat(chunks).hasSize(3);
        assertThat(chunks).extracting(Chunk::chunkIndex).containsExactly(0, 1, 2);
        // overlap 6 tokens = 4 words: chunk 2 starts with the last 4 words of chunk 1
        assertThat(chunks.get(1).content()).startsWith("a11 a12 a13 a14\nb0");
        assertThat(chunks.get(2).content()).startsWith("b11 b12 b13 b14\nc0");
    }

    @Test
    void splitsAHugeBlockIntoWindows() {
        List<Chunk> chunks = chunker.chunk(section(words("x", 100))); // 134 tokens > max 60

        assertThat(chunks).hasSizeGreaterThan(3);
        assertThat(chunks).allSatisfy(c -> assertThat(Chunker.estimateTokens(c.content())).isLessThanOrEqualTo(60));
        // nothing lost: every word appears in some chunk
        String all = chunks.stream().map(Chunk::content).collect(Collectors.joining(" "));
        assertThat(all).contains("x0 ", "x50", "x99");
    }

    @Test
    void hashIsStableAndChangesWithContent() {
        Chunk a = chunker.chunk(section("same text")).getFirst();
        Chunk b = chunker.chunk(section("same text")).getFirst();
        Chunk c = chunker.chunk(section("different text")).getFirst();

        assertThat(a.contentHash()).isEqualTo(b.contentHash()).hasSize(64);
        assertThat(a.contentHash()).isNotEqualTo(c.contentHash());
    }

    @Test
    void embeddingTextStartsWithTheTitles() {
        Chunk c = chunker.chunk(section("body")).getFirst();
        assertThat(c.embeddingText()).isEqualTo("Chapter 5: Transactions · Rollback rules\nbody");
    }

    @Test
    void rejectsNonsenseSettings() {
        assertThatThrownBy(() -> new Chunker(0, 10, 0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Chunker(100, 50, 0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Chunker(100, 200, 100)).isInstanceOf(IllegalArgumentException.class);
    }
}
