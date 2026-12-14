-- Optimistic locking: every UPDATE bumps the version and checks the old one.
ALTER TABLE customer
    ADD COLUMN version INT NOT NULL DEFAULT 0;
