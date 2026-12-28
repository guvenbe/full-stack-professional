-- pgvector: adds the VECTOR(n) type, the distance operators (<->, <=>, <#>) and the HNSW / IVFFlat indexes.
-- The extension must exist in the image (pgvector/pgvector:1.0.0-pg19); CREATE EXTENSION enables it per database.
CREATE EXTENSION IF NOT EXISTS vector;

-- One row per chunk of a tutorial chapter (a <h2>/<h3> section, or a slice of a long one).
CREATE TABLE course_chunk (
    id            BIGSERIAL   PRIMARY KEY,
    chapter_file  TEXT        NOT NULL,            -- 05-transactions.html
    chapter_title TEXT        NOT NULL,            -- Chapter 5: Transactions, for real
    section_id    TEXT        NOT NULL,            -- the <h2 id> / <h3 id> -> deep link "#section_id"
    section_title TEXT        NOT NULL,
    chunk_index   INT         NOT NULL,            -- order within the section
    content       TEXT        NOT NULL,
    -- Full-text search document, computed by Postgres itself on every INSERT/UPDATE.
    -- setweight: words in the section title count more (A) than words in the body (B).
    content_tsv   TSVECTOR    GENERATED ALWAYS AS (
                      setweight(to_tsvector('english', section_title), 'A') ||
                      setweight(to_tsvector('english', content), 'B')) STORED,
    -- all-MiniLM-L6-v2 produces 384 numbers per text
    embedding     VECTOR(384) NOT NULL,
    -- sha256 of what we embedded: re-ingesting unchanged text is a no-op (idempotent ingest)
    content_hash  TEXT        NOT NULL UNIQUE,
    created_at    TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- Approximate nearest neighbour index. vector_cosine_ops = the index answers ORDER BY embedding <=> :q
-- (cosine distance). m = links per node, ef_construction = candidate list size while building.
-- These are pgvector's defaults, spelled out so you can see the knobs.
CREATE INDEX course_chunk_embedding_hnsw ON course_chunk
    USING hnsw (embedding vector_cosine_ops) WITH (m = 16, ef_construction = 64);

-- Inverted index for the full-text half of hybrid search (content_tsv @@ query)
CREATE INDEX course_chunk_tsv_gin ON course_chunk USING gin (content_tsv);

-- ingest looks up "which hashes does this chapter have right now?"
CREATE INDEX course_chunk_chapter_file ON course_chunk (chapter_file);

-- One row per customer lifecycle event, as a sentence + its embedding (semantic activity search).
CREATE TABLE activity_event (
    event_id    UUID        PRIMARY KEY,           -- the Kafka event's id: the PK makes the consumer idempotent
    customer_id BIGINT      NOT NULL,
    type        TEXT        NOT NULL,              -- CUSTOMER_REGISTERED / _UPDATED / _DELETED
    text        TEXT        NOT NULL,              -- "Jamila (jamila@...) closed their account and left ..."
    embedding   VECTOR(384) NOT NULL,
    occurred_at TIMESTAMPTZ NOT NULL,
    recorded_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX activity_event_embedding_hnsw ON activity_event
    USING hnsw (embedding vector_cosine_ops);
CREATE INDEX activity_event_occurred_at ON activity_event (occurred_at DESC);
