package com.amigoscode.assistant.course;

import com.amigoscode.assistant.support.PgvectorDatabase;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;

import java.sql.ResultSet;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

/**
 * The hand-written vector SQL against real Postgres 19 + pgvector. Vectors are built by hand so the
 * expected order is obvious: a unit vector at angle θ in the first two dimensions. Cosine distance
 * between angles a and b is 1 - cos(a - b).
 */
class CourseChunkRepositoryTest {

    private final JdbcTemplate jdbc = PgvectorDatabase.jdbc();
    private final CourseChunkRepository repository = new CourseChunkRepository(jdbc, PgvectorDatabase.tx());

    static float[] angle(double degrees) {
        float[] v = new float[384];
        v[0] = (float) Math.cos(Math.toRadians(degrees));
        v[1] = (float) Math.sin(Math.toRadians(degrees));
        return v;
    }

    private static Chunk chunk(String file, String sectionId, String title, String content) {
        return new Chunk(file, "Chapter X", sectionId, title, 0, content);
    }

    @BeforeEach
    void clean() {
        jdbc.update("TRUNCATE course_chunk");
    }

    @Test
    void nearestReturnsChunksInCosineOrderWithDistances() {
        repository.insert(chunk("a.html", "far", "Far", "eighty degrees"), angle(80));
        repository.insert(chunk("a.html", "near", "Near", "ten degrees"), angle(10));
        repository.insert(chunk("a.html", "mid", "Mid", "forty five degrees"), angle(45));

        List<SearchHit> hits = repository.nearest(angle(0), 3, 40);

        assertThat(hits).extracting(SearchHit::sectionId).containsExactly("near", "mid", "far");
        assertThat(hits.get(0).score()).isCloseTo(1 - Math.cos(Math.toRadians(10)), within(1e-4));
        assertThat(hits.get(1).score()).isCloseTo(1 - Math.cos(Math.toRadians(45)), within(1e-4));
        assertThat(hits.get(2).score()).isCloseTo(1 - Math.cos(Math.toRadians(80)), within(1e-4));
        assertThat(hits).extracting(SearchHit::semanticRank).containsExactly(1, 2, 3);
    }

    @Test
    void keywordSearchUsesStemmingAndOrSemantics() {
        repository.insert(chunk("t.html", "tx", "Transactions", "Every transaction either commits or rolls back."), angle(0));
        repository.insert(chunk("t.html", "css", "Styling", "Buttons get a colour palette."), angle(90));

        // "transactions" stems to "transact"; "how", "do", "I", "a" are stop words; OR means one match is enough
        List<SearchHit> hits = repository.keyword("How do I undo transactions?", 5);

        assertThat(hits).extracting(SearchHit::sectionId).containsExactly("tx");
        assertThat(hits.getFirst().keywordRank()).isEqualTo(1);
        assertThat(repository.keyword("the and of", 5)).isEmpty();     // only stop words: matches nothing, no error
        assertThat(repository.keyword("it's a 'quoted' (odd) query: & | !", 5)).isEmpty(); // no tsquery syntax error
    }

    @Test
    void hybridFusesBothListsExactlyLikeRrfFusion() {
        // vector order (query at 0°): A, B, C        keyword order for "rollback": C (2 hits), B (1 hit)
        repository.insert(chunk("h.html", "A", "Alpha", "nothing relevant in words"), angle(10));
        repository.insert(chunk("h.html", "B", "Beta", "a rollback happens"), angle(45));
        repository.insert(chunk("h.html", "C", "Gamma", "rollback after rollback, then rollback again"), angle(80));
        repository.insert(chunk("h.html", "D", "Delta", "unrelated"), angle(170));

        List<SearchHit> hybrid = repository.hybrid("rollback", angle(0), 4, 3, 60, 40);

        var expected = RrfFusion.fuse(60, List.of("A", "B", "C"), List.of("C", "B"));
        assertThat(hybrid).extracting(SearchHit::sectionId)
                .containsExactlyElementsOf(expected.stream().map(RrfFusion.Fused::item).toList());
        for (int i = 0; i < expected.size(); i++) {
            assertThat(hybrid.get(i).score()).isCloseTo(expected.get(i).score(), within(1e-9));
        }
        SearchHit c = hybrid.stream().filter(h -> h.sectionId().equals("C")).findFirst().orElseThrow();
        assertThat(c.semanticRank()).isEqualTo(3);
        assertThat(c.keywordRank()).isEqualTo(1);
        // D is outside the vector candidate pool (3) and has no keyword match: not returned at all
        assertThat(hybrid).extracting(SearchHit::sectionId).doesNotContain("D");
    }

    @Test
    void keywordOnlyMatchesStillMakeItIntoHybridResults() {
        repository.insert(chunk("k.html", "v1", "V1", "alpha"), angle(1));
        repository.insert(chunk("k.html", "v2", "V2", "beta"), angle(2));
        repository.insert(chunk("k.html", "kw", "Kw", "the HNSW index"), angle(179)); // semantically far away

        List<SearchHit> hybrid = repository.hybrid("hnsw", angle(0), 3, 2, 60, 40);

        assertThat(hybrid).extracting(SearchHit::sectionId).contains("kw");
        SearchHit kw = hybrid.stream().filter(h -> h.sectionId().equals("kw")).findFirst().orElseThrow();
        assertThat(kw.semanticRank()).isNull();
        assertThat(kw.keywordRank()).isEqualTo(1);
    }

    @Test
    void insertIsIdempotentAndStaleHashesCanBeDeleted() {
        Chunk c = chunk("i.html", "s", "S", "same content");
        assertThat(repository.insert(c, angle(0))).isEqualTo(1);
        assertThat(repository.insert(c, angle(0))).isZero();           // ON CONFLICT DO NOTHING
        assertThat(repository.hashesForChapter("i.html")).containsExactly(c.contentHash());

        assertThat(repository.deleteByHashes(Set.of(c.contentHash()))).isEqualTo(1);
        assertThat(repository.deleteByHashes(Set.of())).isZero();
        assertThat(repository.count()).isZero();
    }

    @Test
    void theGeneratedTsvectorWeighsTheTitleHigher() {
        repository.insert(chunk("w.html", "s", "Kafka partitions", "body text"), angle(0));
        String tsv = jdbc.queryForObject("SELECT content_tsv::text FROM course_chunk", String.class);
        assertThat(tsv).contains("'kafka':1A").contains("'partit':2A").contains("'bodi':3B");
    }

    @Test
    void theHnswIndexIsUsableForTheCosineOrderBy() {
        for (int i = 0; i < 50; i++) {
            repository.insert(chunk("e.html", "s" + i, "S", "row " + i), angle(i * 3.0));
        }
        // On 50 rows the planner rightly prefers a sequential scan; switch that off to see whether the
        // index CAN serve this query shape (it can't, for example, if you ORDER BY <-> on a cosine index).
        List<String> plan = jdbc.execute((ConnectionCallback<List<String>>) con -> {
            try (var st = con.createStatement()) {
                st.execute("SET enable_seqscan = off");
                List<String> lines = new ArrayList<>();
                try (ResultSet rs = st.executeQuery("EXPLAIN SELECT id FROM course_chunk "
                        + "ORDER BY embedding <=> '" + new com.pgvector.PGvector(angle(7)) + "' LIMIT 5")) {
                    while (rs.next()) {
                        lines.add(rs.getString(1));
                    }
                }
                st.execute("RESET enable_seqscan");
                return lines;
            }
        });
        System.out.println(String.join("\n", plan));
        assertThat(String.join("\n", plan)).contains("Index Scan using course_chunk_embedding_hnsw");
    }

    @Test
    void efSearchIsSetOnlyForTheTransaction() {
        repository.insert(chunk("f.html", "s", "S", "x"), angle(0));
        String inside = PgvectorDatabase.tx().execute(status -> {
            jdbc.queryForObject("SELECT set_config('hnsw.ef_search', '123', true)", String.class);
            return jdbc.queryForObject("SHOW hnsw.ef_search", String.class);
        });
        assertThat(inside).isEqualTo("123");
        assertThat(repository.nearest(angle(0), 1, 7)).hasSize(1);
    }
}
