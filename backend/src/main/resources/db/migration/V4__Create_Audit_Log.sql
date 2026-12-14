-- Written with Propagation.REQUIRES_NEW so audit rows survive an outer rollback.
CREATE TABLE audit_log (
    id         BIGSERIAL PRIMARY KEY,
    action     TEXT        NOT NULL,
    details    TEXT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp()
);
