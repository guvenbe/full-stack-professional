package com.amigoscode.assistant.course;

import com.amigoscode.assistant.config.AssistantProperties;
import com.amigoscode.assistant.embedding.Embedder;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Pipeline: read *.html -> parse sections -> chunk -> hash -> embed only what's new -> insert ->
 * delete chunks that no longer exist. Embedding is the expensive step, so the content hash lets us
 * skip it for every chunk that hasn't changed since the last run.
 */
@Service
public class CourseIngestService {

    private static final Logger log = LoggerFactory.getLogger(CourseIngestService.class);

    private final CourseChunkRepository repository;
    private final Embedder embedder;
    private final HtmlChapterParser parser = new HtmlChapterParser();
    private final Chunker chunker;
    private final Path corpus;

    public CourseIngestService(CourseChunkRepository repository, Embedder embedder, AssistantProperties props) {
        this.repository = repository;
        this.embedder = embedder;
        var c = props.chunking();
        this.chunker = new Chunker(c.targetTokens(), c.maxTokens(), c.overlapTokens());
        this.corpus = props.corpus().dir();
    }

    public Path corpus() {
        return corpus;
    }

    /** synchronized: a startup ingest and a POST /reindex must not interleave. */
    public synchronized IngestReport ingest() {
        long start = System.currentTimeMillis();
        if (!Files.isDirectory(corpus)) {
            throw new IllegalStateException("Corpus folder not found: " + corpus.toAbsolutePath());
        }
        List<Path> files = listChapters(corpus);
        int chunks = 0, inserted = 0, unchanged = 0, deleted = 0;
        Set<String> seenFiles = new HashSet<>();

        for (Path file : files) {
            String name = file.getFileName().toString();
            seenFiles.add(name);
            List<Chunk> current = parser.parse(name, read(file)).stream()
                    .flatMap(section -> chunker.chunk(section).stream())
                    .toList();
            chunks += current.size();

            Map<String, Chunk> byHash = current.stream()
                    .collect(Collectors.toMap(Chunk::contentHash, Function.identity(), (a, b) -> a));
            Set<String> existing = repository.hashesForChapter(name);

            List<Chunk> toEmbed = byHash.entrySet().stream()
                    .filter(e -> !existing.contains(e.getKey()))
                    .map(Map.Entry::getValue)
                    .toList();
            unchanged += byHash.size() - toEmbed.size();

            List<float[]> vectors = embedder.embedAll(toEmbed.stream().map(Chunk::embeddingText).toList());
            for (int i = 0; i < toEmbed.size(); i++) {
                inserted += repository.insert(toEmbed.get(i), vectors.get(i));
            }

            Set<String> stale = new HashSet<>(existing);
            stale.removeAll(byHash.keySet());
            deleted += repository.deleteByHashes(stale);
        }

        // chapters that were deleted from disk
        for (String gone : repository.chapterFiles()) {
            if (!seenFiles.contains(gone)) {
                deleted += repository.deleteChapter(gone);
            }
        }

        var report = new IngestReport(files.size(), chunks, inserted, unchanged, deleted,
                System.currentTimeMillis() - start);
        log.info("Ingested {}: {}", corpus, report);
        return report;
    }

    static List<Path> listChapters(Path corpus) {
        try (Stream<Path> s = Files.list(corpus)) {
            return s.filter(p -> p.getFileName().toString().endsWith(".html"))
                    .filter(Files::isRegularFile)
                    .sorted()
                    .toList();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static String read(Path file) {
        try {
            return Files.readString(file, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
