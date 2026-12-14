package com.example.kb.ingest;

import java.io.IOException;
import java.util.HashMap;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.document.Document;
import org.springframework.ai.transformer.splitter.TokenTextSplitter;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

/**
 * The ETL pipeline: read the file, split it into chunks, embed the chunks (Ollama) and store them in pgvector.
 * Every chunk is tagged with document_id and filename metadata, so we can cite sources, filter by document,
 * and delete a document's chunks later.
 */
@Service
public class IngestionService {

    public static final String DOCUMENT_ID = "document_id";
    public static final String FILENAME = "filename";

    private static final Logger log = LoggerFactory.getLogger(IngestionService.class);

    private final DocumentReaderFactory readers;
    private final TokenTextSplitter splitter;
    private final VectorStore vectorStore;
    private final JdbcClient jdbc;

    public IngestionService(DocumentReaderFactory readers, TokenTextSplitter splitter,
                            VectorStore vectorStore, JdbcClient jdbc) {
        this.readers = readers;
        this.splitter = splitter;
        this.vectorStore = vectorStore;
        this.jdbc = jdbc;
    }

    @Transactional
    public KbDocument ingest(MultipartFile file) throws IOException {
        if (file.isEmpty()) {
            throw new IllegalArgumentException("File is empty");
        }
        UUID documentId = UUID.randomUUID();
        String filename = Optional.ofNullable(file.getOriginalFilename()).orElse("upload");

        var resource = new ByteArrayResource(file.getBytes()) {
            @Override
            public String getFilename() {
                return filename;
            }
        };

        // 1. Extract text
        List<Document> pages = readers.readerFor(resource, filename).get();

        // 2. Split into token-sized chunks (metadata such as page_number is copied to each chunk)
        List<Document> chunks = splitter.apply(pages).stream()
                .filter(d -> d.getText() != null && !d.getText().isBlank())
                .map(d -> tag(d, documentId, filename))
                .toList();

        if (chunks.isEmpty()) {
            throw new IllegalArgumentException("No text could be extracted from " + filename);
        }

        // 3. Embed and store. PgVectorStore calls the Ollama embedding model in batches.
        vectorStore.add(chunks);

        jdbc.sql("""
                INSERT INTO kb_document (id, filename, content_type, size_bytes, chunk_count)
                VALUES (:id, :filename, :contentType, :size, :chunks)
                """)
                .param("id", documentId)
                .param("filename", filename)
                .param("contentType", file.getContentType())
                .param("size", file.getSize())
                .param("chunks", chunks.size())
                .update();

        log.info("Ingested '{}' as {} chunks (document {})", filename, chunks.size(), documentId);
        return findById(documentId).orElseThrow();
    }

    public List<KbDocument> findAll() {
        return jdbc.sql("SELECT * FROM kb_document ORDER BY uploaded_at DESC")
                .query(KbDocument.class)
                .list();
    }

    public Optional<KbDocument> findById(UUID id) {
        return jdbc.sql("SELECT * FROM kb_document WHERE id = :id")
                .param("id", id)
                .query(KbDocument.class)
                .optional();
    }

    @Transactional
    public boolean delete(UUID id) {
        // UUID.toString() is safe to embed: it only contains hex digits and dashes.
        vectorStore.delete(DOCUMENT_ID + " == '" + id + "'");
        return jdbc.sql("DELETE FROM kb_document WHERE id = :id").param("id", id).update() > 0;
    }

    private static Document tag(Document chunk, UUID documentId, String filename) {
        var metadata = new HashMap<>(chunk.getMetadata());
        metadata.put(DOCUMENT_ID, documentId.toString());
        metadata.put(FILENAME, filename);
        return Document.builder().text(chunk.getText()).metadata(metadata).build();
    }
}
