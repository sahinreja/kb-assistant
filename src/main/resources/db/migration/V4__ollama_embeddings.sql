-- Embeddings now come from a local Ollama model (nomic-embed-text, 768 dims) instead of Gemini (1536 dims).
-- Vectors from different models are not comparable, so existing chunks are removed: re-upload documents.
DROP INDEX IF EXISTS vector_store_embedding_hnsw_idx;
DELETE FROM vector_store;
DELETE FROM kb_document;

ALTER TABLE vector_store ALTER COLUMN embedding TYPE vector(768);

CREATE INDEX IF NOT EXISTS vector_store_embedding_hnsw_idx
    ON vector_store USING hnsw (embedding vector_cosine_ops);
