-- Inbox / idempotent consumer: one row per processed Kafka event.
CREATE TABLE processed_event
(
    event_id     UUID PRIMARY KEY,
    event_type   VARCHAR(50)              NOT NULL,
    processed_at TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE TABLE notification
(
    id              BIGSERIAL PRIMARY KEY,
    event_id        UUID                     NOT NULL,
    customer_id     BIGINT                   NOT NULL,
    recipient_email TEXT                     NOT NULL,
    recipient_name  TEXT,
    type            VARCHAR(50)              NOT NULL,
    subject         TEXT                     NOT NULL,
    message         TEXT                     NOT NULL,
    sent_at         TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT notification_event_id_unique UNIQUE (event_id)
);

CREATE INDEX notification_customer_id_sent_at_idx ON notification (customer_id, sent_at DESC);
CREATE INDEX notification_sent_at_idx ON notification (sent_at DESC);
