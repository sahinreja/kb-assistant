package com.example.kb.ingest;

import java.nio.charset.StandardCharsets;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.ai.document.Document;
import org.springframework.ai.reader.markdown.MarkdownDocumentReader;
import org.springframework.ai.reader.tika.TikaDocumentReader;
import org.springframework.core.io.ByteArrayResource;

import static org.assertj.core.api.Assertions.assertThat;

class DocumentReaderFactoryTest {

    private final DocumentReaderFactory factory = new DocumentReaderFactory();

    @Test
    void readsMarkdownWithTheMarkdownReader() {
        var resource = resource("# Onboarding\n\nNew hires get a laptop on day one.");

        var reader = factory.readerFor(resource, "Onboarding.MD");
        List<Document> docs = reader.get();

        assertThat(reader).isInstanceOf(MarkdownDocumentReader.class);
        assertThat(docs).extracting(Document::getText).anyMatch(t -> t.contains("laptop on day one"));
    }

    @Test
    void fallsBackToTikaForOtherFormats() {
        var resource = resource("Plain text notes about the VPN setup.");

        var reader = factory.readerFor(resource, "notes.txt");
        List<Document> docs = reader.get();

        assertThat(reader).isInstanceOf(TikaDocumentReader.class);
        assertThat(docs).extracting(Document::getText).anyMatch(t -> t.contains("VPN setup"));
    }

    private static ByteArrayResource resource(String text) {
        return new ByteArrayResource(text.getBytes(StandardCharsets.UTF_8));
    }
}
