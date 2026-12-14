package com.amigoscode.assistant.activity;

import com.pgvector.PGvector;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Repository
public class ActivityRepository {

    private final JdbcTemplate jdbc;

    public ActivityRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public boolean exists(UUID eventId) {
        Boolean b = jdbc.queryForObject("SELECT EXISTS (SELECT 1 FROM activity_event WHERE event_id = ?)",
                Boolean.class, eventId);
        return Boolean.TRUE.equals(b);
    }

    /**
     * Idempotent consumer in one statement: the primary key on event_id makes a redelivered event
     * a no-op. Returns true if this call inserted the row.
     */
    public boolean insertIfAbsent(CustomerEvent event, String text, float[] embedding) {
        Instant occurredAt = event.occurredAt() == null ? Instant.now() : event.occurredAt();
        return jdbc.update("""
                INSERT INTO activity_event (event_id, customer_id, type, text, embedding, occurred_at)
                VALUES (?, ?, ?, ?, ?, ?)
                ON CONFLICT (event_id) DO NOTHING
                """,
                event.eventId(), event.customerId(), event.type().name(), text, new PGvector(embedding),
                Timestamp.from(occurredAt)) == 1;
    }

    public List<ActivityHit> search(float[] queryEmbedding, int limit) {
        PGvector q = new PGvector(queryEmbedding);
        return jdbc.query("""
                SELECT event_id, customer_id, type, text, occurred_at, embedding <=> ? AS distance
                FROM activity_event
                ORDER BY embedding <=> ?
                LIMIT ?
                """,
                (rs, i) -> new ActivityHit(rs.getObject("event_id", UUID.class), rs.getLong("customer_id"),
                        rs.getString("type"), rs.getString("text"),
                        rs.getTimestamp("occurred_at").toInstant(), rs.getDouble("distance")),
                q, q, limit);
    }

    public long count() {
        Long n = jdbc.queryForObject("SELECT count(*) FROM activity_event", Long.class);
        return n == null ? 0 : n;
    }
}
