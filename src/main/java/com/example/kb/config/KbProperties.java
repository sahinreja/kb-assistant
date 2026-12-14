package com.example.kb.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** Tuning knobs from the {@code kb.*} section of application.yml. */
@ConfigurationProperties(prefix = "kb")
public record KbProperties(Retrieval retrieval, Chunking chunking, Memory memory) {

    /** How many chunks to pull from pgvector, and how similar they must be (0..1). */
    public record Retrieval(int topK, double similarityThreshold) {}

    /** Chunk size and overlap, in tokens. */
    public record Chunking(int chunkSize, int chunkOverlap) {}

    /** How many past messages per conversation are sent back to the model. */
    public record Memory(int maxMessages) {}
}
