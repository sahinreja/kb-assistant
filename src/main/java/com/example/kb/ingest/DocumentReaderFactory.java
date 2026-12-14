package com.example.kb.ingest;

import java.util.Locale;

import org.springframework.ai.document.DocumentReader;
import org.springframework.ai.reader.markdown.MarkdownDocumentReader;
import org.springframework.ai.reader.markdown.config.MarkdownDocumentReaderConfig;
import org.springframework.ai.reader.pdf.PagePdfDocumentReader;
import org.springframework.ai.reader.tika.TikaDocumentReader;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Component;

/**
 * Picks a Spring AI DocumentReader based on the file extension.
 * PDFs keep page numbers (handy for citations); Markdown keeps headings; everything else goes through Apache Tika
 * (DOCX, PPTX, HTML, TXT, ...).
 */
@Component
public class DocumentReaderFactory {

    public DocumentReader readerFor(Resource resource, String filename) {
        String name = filename == null ? "" : filename.toLowerCase(Locale.ROOT);
        if (name.endsWith(".pdf")) {
            return new PagePdfDocumentReader(resource);
        }
        if (name.endsWith(".md") || name.endsWith(".markdown")) {
            return new MarkdownDocumentReader(resource, MarkdownDocumentReaderConfig.defaultConfig());
        }
        return new TikaDocumentReader(resource);
    }
}
