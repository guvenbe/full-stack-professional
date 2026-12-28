-- Observability (Chapter 16): the W3C traceparent of the request that wrote the row,
-- e.g. '00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01'.
-- The relay publishes the row later, on another thread, so the trace context would
-- otherwise be lost; OutboxRelay restores it as the parent of the Kafka send.
-- NULL = the row was written outside any trace (e.g. the startup seeder).
ALTER TABLE outbox_event ADD COLUMN trace_parent TEXT;
