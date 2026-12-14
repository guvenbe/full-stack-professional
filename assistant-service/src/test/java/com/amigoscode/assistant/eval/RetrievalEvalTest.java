package com.amigoscode.assistant.eval;

import com.amigoscode.assistant.config.AssistantProperties;
import com.amigoscode.assistant.course.CourseChunkRepository;
import com.amigoscode.assistant.course.CourseIngestService;
import com.amigoscode.assistant.course.IngestReport;
import com.amigoscode.assistant.course.SearchHit;
import com.amigoscode.assistant.support.PgvectorDatabase;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.jdbc.core.JdbcTemplate;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Stream;

import static com.amigoscode.assistant.support.RealModel.EMBEDDER;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * A retrieval eval: hand-written questions with the chapter(s) that answer them, run against the
 * REAL tutorial corpus, the REAL embedding model and the REAL SQL. No LLM involved.
 * <p>
 * Why measure retrieval on its own? In RAG the model can only be as good as the passages it is
 * given. If the right section isn't in the top 5, no prompt can save the answer, and you would
 * waste time tuning prompts for what is really a search problem. Retrieval evals are also cheap
 * (no API calls), deterministic, and fast enough to run on every build.
 * <p>
 * recall@5 = share of questions where at least one top-5 passage comes from an expected chapter.
 * MRR@5    = mean of 1/rank of the first relevant passage (0 if none in the top 5).
 */
class RetrievalEvalTest {

    record Case(String question, Set<String> expectedChapters) {
    }

    static final List<Case> CASES = List.of(
            new Case("How do I make a checked exception roll back the transaction?", Set.of("05-transactions.html")),
            new Case("What anomalies does REPEATABLE READ prevent compared to READ COMMITTED?", Set.of("05-transactions.html")),
            new Case("Why can't I just save to the database and then send to Kafka?", Set.of("07-kafka-outbox.html")),
            new Case("How does the consumer skip an event it has already processed?",
                    Set.of("08-notification-service.html", "09-testing-events.html")),
            new Case("What happens to a message that cannot be deserialized?",
                    Set.of("08-notification-service.html", "09-testing-events.html")),
            new Case("How do I wait for an async Kafka listener in a test without Thread.sleep?", Set.of("09-testing-events.html")),
            new Case("Which Node version should I install and how do I switch with nvm?", Set.of("01-setup.html")),
            new Case("Why do we pin HS256 when signing JWTs?", Set.of("02-spring-boot-4.html", "08-notification-service.html")),
            new Case("How do I write a recursive CTE?", Set.of("06-sql-workout.html")),
            new Case("Why mock the network with MSW instead of mocking axios?", Set.of("11-react-testing.html")),
            new Case("How does Angular know when to re-render without zone.js?", Set.of("12-angular.html", "13-angular-testing.html")),
            new Case("Why should tests use real Postgres instead of H2?", Set.of("03-testing-strategy.html", "04-backend-testing.html"))
    );

    static final double MIN_HYBRID_RECALL_AT_5 = 0.75;
    static final Path CORPUS = Path.of("../tutorial");
    /**
     * Chapter 17 explains this eval and quotes its questions word for word. Left in, it would
     * "answer" every question by literally containing it: test data leaking into the corpus.
     */
    static final Set<String> EXCLUDED = Set.of("17-ai-assistant.html");

    private static CourseChunkRepository repository;

    @BeforeAll
    static void ingestTheRealCourse(@TempDir Path corpus) throws IOException {
        Assumptions.assumeTrue(Files.isDirectory(CORPUS), "tutorial folder not found");
        try (Stream<Path> files = Files.list(CORPUS)) {
            for (Path f : files.filter(f -> f.toString().endsWith(".html")).toList()) {
                if (!EXCLUDED.contains(f.getFileName().toString())) {
                    Files.copy(f, corpus.resolve(f.getFileName()));
                }
            }
        }
        JdbcTemplate jdbc = PgvectorDatabase.jdbc();
        jdbc.update("TRUNCATE course_chunk");
        repository = new CourseChunkRepository(jdbc, PgvectorDatabase.tx());
        var props = new AssistantProperties(new AssistantProperties.Corpus(corpus.toString(), false),
                new AssistantProperties.Chunking(350, 500, 50), null, null, null, null);
        IngestReport report = new CourseIngestService(repository, EMBEDDER, props).ingest();
        System.out.printf("Corpus: %d chapters, %d chunks, ingested in %d ms%n",
                report.files(), report.chunks(), report.millis());
    }

    record Score(double recall, double mrr) {
    }

    private static Score evaluate(String name, Function<Case, List<SearchHit>> search) {
        double hits = 0, rr = 0;
        StringBuilder rows = new StringBuilder();
        for (Case c : CASES) {
            List<SearchHit> top = search.apply(c);
            int rank = 0;
            for (int i = 0; i < top.size(); i++) {
                if (c.expectedChapters().contains(top.get(i).chapterFile())) {
                    rank = i + 1;
                    break;
                }
            }
            if (rank > 0) {
                hits++;
                rr += 1.0 / rank;
            }
            rows.append(String.format("  %-4s %-74s %s%n", rank == 0 ? "MISS" : "@" + rank,
                    c.question().length() > 74 ? c.question().substring(0, 71) + "..." : c.question(),
                    top.isEmpty() ? "-" : top.getFirst().chapterFile()));
        }
        Score s = new Score(hits / CASES.size(), rr / CASES.size());
        System.out.printf("%n%s  recall@5=%.2f  MRR@5=%.2f%n%s", name, s.recall(), s.mrr(), rows);
        return s;
    }

    @Test
    void hybridRetrievalFindsTheRightChapter() {
        Score vector = evaluate("vector only ", c -> repository.nearest(EMBEDDER.embed(c.question()), 5, 40));
        Score keyword = evaluate("keyword only", c -> repository.keyword(c.question(), 5));
        Score hybrid = evaluate("hybrid (RRF)", c -> repository.hybrid(c.question(), EMBEDDER.embed(c.question()), 5, 40, 60, 40));

        System.out.printf("%nSUMMARY  vector %.2f / %.2f   keyword %.2f / %.2f   hybrid %.2f / %.2f   (recall@5 / MRR@5, %d questions)%n",
                vector.recall(), vector.mrr(), keyword.recall(), keyword.mrr(), hybrid.recall(), hybrid.mrr(), CASES.size());

        assertThat(hybrid.recall()).isGreaterThanOrEqualTo(MIN_HYBRID_RECALL_AT_5);
    }
}
