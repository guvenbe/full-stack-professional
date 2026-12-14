-- Retry with backoff instead of "give up after N attempts" (Chapter 16 found the bug:
-- a Kafka outage of ~80s pushed the oldest row past max-attempts and parked it forever).
--
-- next_attempt_at: the relay only claims a row once this moment has passed. After a
-- failed send OutboxRelay pushes it into the future with capped exponential backoff,
-- so a row is retried less and less often during a long outage, but never abandoned.
-- New rows are due immediately (now() = the inserting transaction's start time).
ALTER TABLE outbox_event
    ADD COLUMN next_attempt_at TIMESTAMPTZ NOT NULL DEFAULT now();

-- The claim query only takes the OLDEST unpublished row of each aggregate (a NOT EXISTS
-- on earlier unpublished rows of the same aggregate_id, see OutboxRepository). This
-- partial index makes that "is there an earlier one?" probe an index lookup.
-- The V3 index on (created_at) WHERE published_at IS NULL stays as it is.
CREATE INDEX outbox_event_unpublished_aggregate_idx
    ON outbox_event (aggregate_id, created_at)
    WHERE published_at IS NULL;
