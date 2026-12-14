package com.example.kb;

import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;

import com.example.kb.chat.ChatService;
import com.example.kb.ingest.IngestionService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.mock.web.MockMultipartFile;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * End-to-end: real Postgres + pgvector in Docker, real calls to the local Ollama models.
 * Skipped automatically when Docker or Ollama (localhost:11434) is not running.
 */
@SpringBootTest
@Testcontainers(disabledWithoutDocker = true)
@EnabledIf("ollamaIsRunning")
class KbAssistantIntegrationTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer(
            DockerImageName.parse("pgvector/pgvector:pg17").asCompatibleSubstituteFor("postgres"));

    static boolean ollamaIsRunning() {
        try (var socket = new Socket()) {
            socket.connect(new InetSocketAddress("localhost", 11434), 500);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    @Autowired
    IngestionService ingestion;

    @Autowired
    ChatService chat;

    @Test
    void ingestsAndAnswersFromTheDocument() throws Exception {
        var file = new MockMultipartFile("file", "office.md", "text/markdown", """
                # Office facts
                The office wifi network is called **Nebula-5G**.
                The coffee machine is on the third floor, next to room 3.14.
                """.getBytes(StandardCharsets.UTF_8));

        var doc = ingestion.ingest(file);
        assertThat(doc.chunkCount()).isPositive();

        var response = chat.ask(null, "What is the office wifi network called?", null);

        assertThat(response.answer()).contains("Nebula-5G");
        assertThat(response.sources()).isNotEmpty()
                .allSatisfy(s -> assertThat(s.filename()).isEqualTo("office.md"));

        // Follow-up uses the session (conversation memory): "it" refers to the wifi network.
        var followUp = chat.ask(response.conversationId(), "Repeat its name in lowercase.", null);
        assertThat(followUp.answer().toLowerCase()).contains("nebula-5g");

        assertThat(ingestion.delete(doc.id())).isTrue();
        assertThat(ingestion.findAll()).isEmpty();
    }
}
