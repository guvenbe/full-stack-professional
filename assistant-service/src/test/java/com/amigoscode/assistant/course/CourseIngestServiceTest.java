package com.amigoscode.assistant.course;

import com.amigoscode.assistant.config.AssistantProperties;
import com.amigoscode.assistant.support.FakeEmbedder;
import com.amigoscode.assistant.support.PgvectorDatabase;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.jdbc.core.JdbcTemplate;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Idempotent ingest: the second run over an unchanged corpus embeds nothing. */
class CourseIngestServiceTest {

    @TempDir
    Path corpus;

    private final JdbcTemplate jdbc = PgvectorDatabase.jdbc();
    private CourseIngestService service;

    private static String chapter(String title, String... sections) {
        StringBuilder sb = new StringBuilder("<html><body><section class=\"hero\"><p class=\"kicker\">Chapter 1</p><h1>")
                .append(title).append("</h1></section><article class=\"lesson\">");
        for (int i = 0; i < sections.length; i++) {
            sb.append("<h2 id=\"s").append(i).append("\">Section ").append(i).append("</h2><p>")
                    .append(sections[i]).append("</p>");
        }
        return sb.append("</article></body></html>").toString();
    }

    @BeforeEach
    void setUp() {
        jdbc.update("TRUNCATE course_chunk");
        var props = new AssistantProperties(new AssistantProperties.Corpus(corpus.toString(), false),
                new AssistantProperties.Chunking(350, 500, 50), null, null, null, null);
        service = new CourseIngestService(new CourseChunkRepository(jdbc, PgvectorDatabase.tx()), new FakeEmbedder(), props);
    }

    @Test
    void secondRunIsANoOpAndEditsOnlyTouchWhatChanged() throws Exception {
        Files.writeString(corpus.resolve("01-a.html"), chapter("A", "alpha text", "beta text"));
        Files.writeString(corpus.resolve("02-b.html"), chapter("B", "gamma text"));
        Files.writeString(corpus.resolve("notes.txt"), "not a chapter");

        IngestReport first = service.ingest();
        assertThat(first.files()).isEqualTo(2);
        assertThat(first.inserted()).isEqualTo(3);

        IngestReport second = service.ingest();
        assertThat(second.inserted()).isZero();
        assertThat(second.unchanged()).isEqualTo(3);
        assertThat(second.deleted()).isZero();

        Files.writeString(corpus.resolve("01-a.html"), chapter("A", "alpha text", "beta text, edited"));
        IngestReport third = service.ingest();
        assertThat(third.inserted()).isEqualTo(1);
        assertThat(third.deleted()).isEqualTo(1);
        assertThat(third.unchanged()).isEqualTo(2);

        Files.delete(corpus.resolve("02-b.html"));
        IngestReport fourth = service.ingest();
        assertThat(fourth.deleted()).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM course_chunk", Long.class)).isEqualTo(2);
    }

    @Test
    void missingCorpusIsAClearError() {
        var props = new AssistantProperties(new AssistantProperties.Corpus(corpus.resolve("nope").toString(), false),
                new AssistantProperties.Chunking(350, 500, 50), null, null, null, null);
        var broken = new CourseIngestService(new CourseChunkRepository(jdbc, PgvectorDatabase.tx()), new FakeEmbedder(), props);
        assertThatThrownBy(broken::ingest).isInstanceOf(IllegalStateException.class).hasMessageContaining("Corpus folder not found");
    }
}
