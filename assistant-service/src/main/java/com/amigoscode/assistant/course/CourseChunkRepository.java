package com.amigoscode.assistant.course;

import com.pgvector.PGvector;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Supplier;

/**
 * All the vector SQL, written by hand (Chapter 6 style) with JdbcTemplate.
 * <p>
 * pgvector's operators: {@code <->} L2 distance, {@code <=>} cosine distance, {@code <#>} negative
 * inner product. Our HNSW index is built with {@code vector_cosine_ops}, so only
 * {@code ORDER BY embedding <=> ?} can use it.
 * <p>
 * Alternative: Spring AI's {@code PgVectorStore} creates a table like this and runs the
 * similarity query for you. Great for production speed; hides exactly what we want to learn.
 */
@Repository
public class CourseChunkRepository {

    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;

    public CourseChunkRepository(JdbcTemplate jdbc, TransactionTemplate tx) {
        this.jdbc = jdbc;
        this.tx = tx;
    }

    public Set<String> hashesForChapter(String chapterFile) {
        return new HashSet<>(jdbc.queryForList(
                "SELECT content_hash FROM course_chunk WHERE chapter_file = ?", String.class, chapterFile));
    }

    public Set<String> chapterFiles() {
        return new HashSet<>(jdbc.queryForList("SELECT DISTINCT chapter_file FROM course_chunk", String.class));
    }

    /** ON CONFLICT DO NOTHING: inserting the same content twice is harmless (idempotent ingest). */
    public int insert(Chunk chunk, float[] embedding) {
        return jdbc.update("""
                INSERT INTO course_chunk (chapter_file, chapter_title, section_id, section_title,
                                          chunk_index, content, embedding, content_hash)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT (content_hash) DO NOTHING
                """,
                chunk.chapterFile(), chunk.chapterTitle(), chunk.sectionId(), chunk.sectionTitle(),
                chunk.chunkIndex(), chunk.content(), new PGvector(embedding), chunk.contentHash());
    }

    public int deleteByHashes(Set<String> hashes) {
        if (hashes.isEmpty()) {
            return 0;
        }
        return jdbc.update("DELETE FROM course_chunk WHERE content_hash = ANY (?)",
                (Object) hashes.toArray(String[]::new));
    }

    public int deleteChapter(String chapterFile) {
        return jdbc.update("DELETE FROM course_chunk WHERE chapter_file = ?", chapterFile);
    }

    public long count() {
        Long n = jdbc.queryForObject("SELECT count(*) FROM course_chunk", Long.class);
        return n == null ? 0 : n;
    }

    /**
     * Pure vector search: the k chunks whose embeddings are closest (cosine) to the query's.
     * {@code score} = cosine distance (0 = same direction, 1 = unrelated, 2 = opposite).
     */
    public List<SearchHit> nearest(float[] queryEmbedding, int k, int efSearch) {
        return inTx(efSearch, () -> jdbc.query("""
                SELECT id, chapter_file, chapter_title, section_id, section_title, content,
                       embedding <=> ? AS distance
                FROM course_chunk
                ORDER BY embedding <=> ?
                LIMIT ?
                """,
                (rs, i) -> hit(rs, i + 1, null, rs.getDouble("distance")),
                new PGvector(queryEmbedding), new PGvector(queryEmbedding), k));
    }

    /** Pure keyword search with Postgres full-text search, best ts_rank_cd first. */
    public List<SearchHit> keyword(String queryText, int k) {
        return jdbc.query("""
                SELECT id, chapter_file, chapter_title, section_id, section_title, content,
                       ts_rank_cd(content_tsv, query) AS rank
                FROM course_chunk, %s AS query
                WHERE content_tsv @@ query
                ORDER BY rank DESC, id
                LIMIT ?
                """.formatted(OR_QUERY),
                (rs, i) -> hit(rs, null, i + 1, rs.getDouble("rank")),
                queryText, k);
    }

    /**
     * Hybrid search in ONE round trip: two ranked lists (vector + full-text), fused with
     * Reciprocal Rank Fusion. score(d) = sum over lists of 1 / (rrfK + rank_in_that_list(d)).
     * <ul>
     *   <li>{@code semantic}: top {@code candidates} by cosine distance; this ORDER BY can use HNSW.</li>
     *   <li>{@code keyword}: top {@code candidates} by ts_rank_cd; the @@ filter uses the GIN index.</li>
     *   <li>{@code fused}: FULL OUTER JOIN keeps chunks found by only one of the two; a missing rank
     *       contributes 0 (coalesce).</li>
     * </ul>
     * RRF only looks at ranks, never at the raw scores, which is why we can add a cosine distance
     * world and a ts_rank world without normalising either. {@link RrfFusion} is the same math in Java.
     */
    public List<SearchHit> hybrid(String queryText, float[] queryEmbedding, int topK,
                                  int candidates, int rrfK, int efSearch) {
        PGvector q = new PGvector(queryEmbedding);
        return inTx(efSearch, () -> jdbc.query("""
                WITH semantic AS (
                    SELECT id, row_number() OVER (ORDER BY embedding <=> ?) AS rank
                    FROM course_chunk
                    ORDER BY embedding <=> ?
                    LIMIT ?
                ),
                keyword AS (
                    SELECT id, row_number() OVER (ORDER BY ts_rank_cd(content_tsv, query) DESC, id) AS rank
                    FROM course_chunk, %s AS query
                    WHERE content_tsv @@ query
                    ORDER BY ts_rank_cd(content_tsv, query) DESC, id
                    LIMIT ?
                ),
                fused AS (
                    SELECT coalesce(s.id, k.id)                  AS id,
                           s.rank::int                           AS semantic_rank,  -- row_number() is bigint
                           k.rank::int                           AS keyword_rank,
                           coalesce(1.0 / (? + s.rank), 0.0)
                         + coalesce(1.0 / (? + k.rank), 0.0)    AS score
                    FROM semantic s
                    FULL OUTER JOIN keyword k ON k.id = s.id
                )
                SELECT c.id, c.chapter_file, c.chapter_title, c.section_id, c.section_title, c.content,
                       f.semantic_rank, f.keyword_rank, f.score
                FROM fused f
                JOIN course_chunk c ON c.id = f.id
                ORDER BY f.score DESC, c.id
                LIMIT ?
                """.formatted(OR_QUERY),
                (rs, i) -> hit(rs, rs.getObject("semantic_rank", Integer.class),
                        rs.getObject("keyword_rank", Integer.class), rs.getDouble("score")),
                q, q, candidates, queryText, candidates, rrfK, rrfK, topK));
    }

    /**
     * websearch_to_tsquery / plainto_tsquery AND all words together; a question like
     * "how do I roll back a transaction" would then need every word in one chunk. For retrieval we
     * want OR: let Postgres stem the question and drop stop words (to_tsvector), then join the
     * lexemes with '|'. quote_literal keeps odd characters from breaking the tsquery syntax.
     */
    static final String OR_QUERY = """
            to_tsquery('english', coalesce(
                (SELECT string_agg(quote_literal(lexeme), ' | ')
                   FROM unnest(tsvector_to_array(to_tsvector('english', ?))) AS lexeme), ''))""";

    /**
     * hnsw.ef_search is a session setting. With a connection pool, a plain SET would leak into
     * whoever borrows the connection next, so we use set_config(..., is_local = true) = SET LOCAL:
     * it lasts until the end of the current transaction only. (SET LOCAL itself can't take a
     * bind parameter; set_config can.)
     */
    private <T> T inTx(int efSearch, Supplier<T> query) {
        return tx.execute(status -> {
            jdbc.queryForObject("SELECT set_config('hnsw.ef_search', ?, true)", String.class,
                    String.valueOf(efSearch));
            return query.get();
        });
    }

    private static SearchHit hit(ResultSet rs, Integer semanticRank, Integer keywordRank, double score)
            throws SQLException {
        return new SearchHit(rs.getLong("id"), rs.getString("chapter_file"), rs.getString("chapter_title"),
                rs.getString("section_id"), rs.getString("section_title"), rs.getString("content"),
                semanticRank, keywordRank, score);
    }
}
