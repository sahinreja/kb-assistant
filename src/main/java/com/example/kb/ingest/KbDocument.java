package com.example.kb.ingest;

import java.time.OffsetDateTime;
import java.util.UUID;

/** An uploaded file, as stored in the kb_document table. */
public record KbDocument(UUID id, String filename, String contentType, long sizeBytes,
                         int chunkCount, OffsetDateTime uploadedAt) {}
