package com.amigoscode.outbox;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Repository
public class OutboxRepository {

    private static final RowMapper<OutboxMessage> ROW_MAPPER = (rs, rowNum) -> new OutboxMessage(
            rs.getObject("id", UUID.class),
            rs.getString("aggregate_type"),
            rs.getString("aggregate_id"),
            rs.getString("event_type"),
            rs.getString("payload"),
            rs.getString("trace_parent"),
            rs.getInt("attempts")
    );

    private final JdbcTemplate jdbcTemplate;

    public OutboxRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    /**
     * MANDATORY: an outbox row written outside the business transaction would
     * defeat the whole pattern, so fail loudly if there is no transaction.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void insert(OutboxMessage message) {
        jdbcTemplate.update("""
                        INSERT INTO outbox_event (id, aggregate_type, aggregate_id, event_type, payload, trace_parent)
                        VALUES (?, ?, ?, ?, ?::jsonb, ?)
                        """,
                message.id(),
                message.aggregateType(),
                message.aggregateId(),
                message.eventType(),
                message.payload(),
                message.traceParent());
    }

    /**
     * Claims (row-locks) the next rows to relay. A row qualifies when it is
     * <ol>
     *   <li>unpublished,</li>
     *   <li>due: its backoff after the last failed send has run out ({@code next_attempt_at}), and</li>
     *   <li>the OLDEST unpublished row of its aggregate (the NOT EXISTS).</li>
     * </ol>
     * Rule 3 is what keeps per-customer ordering now that rows can be "waiting": while
     * customer 7's REGISTERED row sits in backoff, its UPDATED row must not overtake it,
     * so it isn't even claimable until the earlier one is published. It also holds with
     * several relay instances: instance B can't grab event 2 while instance A still holds
     * event 1, because event 1 is still unpublished from B's point of view.
     * (Why not {@code DISTINCT ON (aggregate_id)}? PostgreSQL refuses FOR UPDATE with DISTINCT.)
     * <p>
     * FOR UPDATE SKIP LOCKED lets several app instances run the relay concurrently: each
     * one skips rows another instance has already locked instead of waiting for them.
     * READ COMMITTED (PostgreSQL's default) is enough. Must be called inside a transaction
     * (the locks are held until it ends). Indexes: outbox_event_unpublished_idx (created_at) and
     * outbox_event_unpublished_aggregate_idx (aggregate_id, created_at) are both partial, so they
     * only hold the waiting rows and keep both sides of the query tiny (EXPLAIN in Chapter 6).
     * Note: JSONB normalises the JSON text (key order/whitespace), the content is the same.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public List<OutboxMessage> lockUnpublishedBatch(int limit) {
        return jdbcTemplate.query("""
                        SELECT o.id, o.aggregate_type, o.aggregate_id, o.event_type,
                               o.payload::text AS payload, o.trace_parent, o.attempts
                        FROM outbox_event o
                        WHERE o.published_at IS NULL
                          AND o.next_attempt_at <= now()
                          AND NOT EXISTS (SELECT 1
                                          FROM outbox_event earlier
                                          WHERE earlier.aggregate_id = o.aggregate_id
                                            AND earlier.published_at IS NULL
                                            AND earlier.created_at < o.created_at)
                        ORDER BY o.created_at
                        LIMIT ?
                        FOR UPDATE SKIP LOCKED
                        """,
                ROW_MAPPER, limit);
    }

    /**
     * Snapshot for the backlog gauges: how many rows wait, how many of those already failed at
     * least once (and so sit in backoff), and how long the oldest has waited.
     */
    public record Backlog(long pending, long retrying, double oldestAgeSeconds) {
    }

    /**
     * One cheap query for all gauges: the partial index {@code outbox_event_unpublished_idx}
     * covers exactly the unpublished rows, so this stays fast even with millions of published rows.
     */
    public Backlog backlog() {
        return jdbcTemplate.queryForObject("""
                        SELECT count(*) AS pending,
                               count(*) FILTER (WHERE attempts > 0) AS retrying,
                               coalesce(extract(epoch FROM clock_timestamp() - min(created_at)), 0) AS oldest_age
                        FROM outbox_event
                        WHERE published_at IS NULL
                        """,
                (rs, rowNum) -> new Backlog(
                        rs.getLong("pending"), rs.getLong("retrying"), rs.getDouble("oldest_age")));
    }

    public void markPublished(UUID id) {
        jdbcTemplate.update("UPDATE outbox_event SET published_at = clock_timestamp() WHERE id = ?", id);
    }

    /**
     * A send failed: count it and push the row's next try {@code delay} into the future.
     * clock_timestamp() (not now()): the relay transaction may have started seconds ago,
     * before a slow send timed out, and the backoff should start from the failure.
     */
    public void scheduleRetry(UUID id, Duration delay) {
        jdbcTemplate.update("""
                        UPDATE outbox_event
                        SET attempts = attempts + 1,
                            next_attempt_at = clock_timestamp() + ? * interval '1 millisecond'
                        WHERE id = ?
                        """,
                delay.toMillis(), id);
    }

    public int deletePublishedBefore(Instant cutoff) {
        return jdbcTemplate.update(
                "DELETE FROM outbox_event WHERE published_at IS NOT NULL AND published_at < ?",
                Timestamp.from(cutoff));
    }
}
