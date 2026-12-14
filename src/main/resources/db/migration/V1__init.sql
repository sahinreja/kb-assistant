-- pgvector extension (the pgvector/pgvector Docker image ships it)
CREATE EXTENSION IF NOT EXISTS vector;

-- Chunks + embeddings. Column names/types match Spring AI's PgVectorStore.
CREATE TABLE IF NOT EXISTS vector_store (
    id        uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    content   text,
    metadata  json,
    embedding vector(1536)
);

-- HNSW index for fast approximate cosine-similarity search
CREATE INDEX IF NOT EXISTS vector_store_embedding_hnsw_idx
    ON vector_store USING hnsw (embedding vector_cosine_ops);

-- Speeds up "delete all chunks of a document" and per-document filtering
CREATE INDEX IF NOT EXISTS vector_store_document_id_idx
    ON vector_store ((metadata ->> 'document_id'));

-- Conversation memory. Matches Spring AI's JdbcChatMemoryRepository (PostgreSQL dialect).
CREATE TABLE IF NOT EXISTS spring_ai_chat_memory (
    conversation_id VARCHAR(36) NOT NULL,
    content         TEXT        NOT NULL,
    type            VARCHAR(10) NOT NULL CHECK (type IN ('USER', 'ASSISTANT', 'SYSTEM', 'TOOL')),
    "timestamp"     TIMESTAMP   NOT NULL,
    sequence_id     BIGINT      NOT NULL
);

CREATE INDEX IF NOT EXISTS spring_ai_chat_memory_conversation_id_timestamp_idx
    ON spring_ai_chat_memory (conversation_id, "timestamp");

CREATE INDEX IF NOT EXISTS spring_ai_chat_memory_conversation_id_sequence_id_idx
    ON spring_ai_chat_memory (conversation_id, sequence_id);

-- One row per uploaded file, so we can list and delete documents.
CREATE TABLE IF NOT EXISTS kb_document (
    id           uuid PRIMARY KEY,
    filename     TEXT        NOT NULL,
    content_type TEXT,
    size_bytes   BIGINT      NOT NULL,
    chunk_count  INT         NOT NULL,
    uploaded_at  TIMESTAMPTZ NOT NULL DEFAULT now()
);
