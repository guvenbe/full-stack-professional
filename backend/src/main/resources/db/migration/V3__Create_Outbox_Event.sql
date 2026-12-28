-- Transactional Outbox: rows are written in the SAME transaction as the
-- customer change and relayed to Kafka asynchronously by OutboxRelay.
CREATE TABLE outbox_event (
    id             UUID PRIMARY KEY,               -- = CustomerEvent.eventId
    aggregate_type TEXT        NOT NULL,           -- e.g. 'Customer'
    aggregate_id   TEXT        NOT NULL,           -- Kafka record key (customerId)
    event_type     TEXT        NOT NULL,           -- e.g. 'CUSTOMER_REGISTERED'
    payload        JSONB       NOT NULL,           -- serialized CustomerEvent
    -- clock_timestamp() (not now()) so rows inserted in one transaction still get
    -- distinct, increasing timestamps: now() is frozen at transaction start.
    created_at     TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    published_at   TIMESTAMPTZ,                    -- NULL = not yet relayed
    attempts       INT         NOT NULL DEFAULT 0
);

-- Partial index: the relay only ever looks at unpublished rows.
CREATE INDEX outbox_event_unpublished_idx
    ON outbox_event (created_at)
    WHERE published_at IS NULL;
