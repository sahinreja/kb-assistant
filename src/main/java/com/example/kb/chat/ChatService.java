package com.example.kb.chat;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import com.example.kb.chat.ChatDtos.ChatResponse;
import com.example.kb.chat.ChatDtos.ConversationSummary;
import com.example.kb.chat.ChatDtos.HistoryMessage;
import com.example.kb.chat.ChatDtos.Done;
import com.example.kb.chat.ChatDtos.Failed;
import com.example.kb.chat.ChatDtos.Source;
import com.example.kb.chat.ChatDtos.Started;
import com.example.kb.chat.ChatDtos.StreamEvent;
import com.example.kb.chat.ChatDtos.Token;
import com.example.kb.ingest.IngestionService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.ChatClientResponse;
import org.springframework.ai.chat.client.advisor.vectorstore.QuestionAnswerAdvisor;
import org.springframework.ai.chat.messages.MessageType;
import org.springframework.ai.document.Document;
import org.springframework.ai.session.SessionService;
import org.springframework.ai.session.advisor.SessionMemoryAdvisor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

@Service
public class ChatService {

    private static final Logger log = LoggerFactory.getLogger(ChatService.class);

    private static final int SNIPPET_LENGTH = 240;
    private static final int TITLE_LENGTH = 60;
    private static final int MAX_CONVERSATIONS = 50;

    private final ChatClient chatClient;
    private final SessionService sessionService;
    private final JdbcClient jdbc;

    public ChatService(ChatClient chatClient, SessionService sessionService, JdbcClient jdbc) {
        this.chatClient = chatClient;
        this.sessionService = sessionService;
        this.jdbc = jdbc;
    }

    /**
     * Past conversations, newest first. Each conversation is a Spring AI session; this reads the tables
     * the JDBC session store writes to, because SessionService has no "list all sessions" method.
     */
    public List<ConversationSummary> conversations() {
        return jdbc.sql("""
                SELECT s.id,
                       (SELECT e.message_content FROM ai_session_event e
                         WHERE e.session_id = s.id AND e.event_type = 'MESSAGE' AND e.message_type = 'USER'
                         ORDER BY e.seq LIMIT 1) AS title,
                       COUNT(m.id) AS message_count,
                       COALESCE(MAX(m."timestamp"), s.created_at) AT TIME ZONE 'UTC' AS last_message_at -- stored in UTC
                  FROM ai_session s
                  LEFT JOIN ai_session_event m
                         ON m.session_id = s.id AND m.event_type = 'MESSAGE' AND NOT m.synthetic
                 GROUP BY s.id, s.created_at
                 ORDER BY last_message_at DESC
                 LIMIT :limit
                """)
                .param("limit", MAX_CONVERSATIONS)
                .query(ConversationSummary.class)
                .list()
                .stream()
                .map(c -> new ConversationSummary(c.id(), shorten(c.title()), c.messageCount(), c.lastMessageAt()))
                .toList();
    }

    private static String shorten(String text) {
        if (text == null || text.isBlank()) {
            return "Untitled conversation";
        }
        String oneLine = text.strip().replaceAll("\\s+", " ");
        return oneLine.length() > TITLE_LENGTH ? oneLine.substring(0, TITLE_LENGTH) + "…" : oneLine;
    }

    public ChatResponse ask(UUID conversationId, String message, UUID documentId) {
        UUID convId = conversationId != null ? conversationId : UUID.randomUUID();

        var response = chatClient.prompt()
                .user(message)
                .advisors(a -> configure(a, convId, documentId))
                .call()
                .chatClientResponse();

        return new ChatResponse(convId, text(response), sources(response.context()));
    }

    /**
     * Same as {@link #ask}, but the answer arrives in pieces while the model writes it.
     *
     * <p>{@code .stream()} returns a Flux (a reactive stream) of partial responses instead of one response.
     * The advisors still run: the question is saved and the pgvector search happens before the model starts,
     * and the session advisor joins the pieces and saves the full answer when the stream completes.
     * The retrieved chunks travel in each piece's context, so the sources are sent once at the end.
     */
    public Flux<StreamEvent> stream(UUID conversationId, String message, UUID documentId) {
        UUID convId = conversationId != null ? conversationId : UUID.randomUUID();
        var sources = new AtomicReference<List<Source>>(List.of());

        Flux<StreamEvent> tokens = chatClient.prompt()
                .user(message)
                .advisors(a -> configure(a, convId, documentId))
                .stream()
                .chatClientResponse()
                .doOnNext(piece -> {
                    List<Source> found = sources(piece.context());
                    if (!found.isEmpty()) {
                        sources.set(found);
                    }
                })
                .map(ChatService::text)
                .filter(text -> !text.isEmpty())
                .map(Token::new);

        // concat runs these one after another: Started first, then the tokens, then Done (built only at the end).
        return Flux.concat(
                        Mono.<StreamEvent>just(new Started(convId)),
                        tokens,
                        Mono.fromSupplier(() -> new Done(sources.get())))
                .onErrorResume(e -> {
                    log.warn("Streaming answer failed for conversation {}", convId, e);
                    return Mono.just(new Failed("The model call failed: " + rootMessage(e)));
                });
    }

    private static void configure(ChatClient.AdvisorSpec advisors, UUID convId, UUID documentId) {
        // Which session (conversation) to load and save; created on first use.
        advisors.param(SessionMemoryAdvisor.SESSION_ID_CONTEXT_KEY, convId.toString());
        if (documentId != null) {
            // Restrict the pgvector search to one document's chunks.
            advisors.param(QuestionAnswerAdvisor.FILTER_EXPRESSION,
                    IngestionService.DOCUMENT_ID + " == '" + documentId + "'");
        }
    }

    /** The answer text of a response, or of one streamed piece of it. */
    private static String text(ChatClientResponse response) {
        if (response.chatResponse() == null || response.chatResponse().getResult() == null) {
            return "";
        }
        String text = response.chatResponse().getResult().getOutput().getText();
        return text == null ? "" : text;
    }

    private static String rootMessage(Throwable e) {
        Throwable root = e;
        while (root.getCause() != null && root.getCause() != root) {
            root = root.getCause();
        }
        return root.getMessage() == null ? root.getClass().getSimpleName() : root.getMessage();
    }

    public List<HistoryMessage> history(UUID conversationId) {
        String id = conversationId.toString();
        if (sessionService.findById(id) == null) {
            return List.of();
        }
        return sessionService.getMessages(id).stream()
                .filter(m -> m.getMessageType() == MessageType.USER || m.getMessageType() == MessageType.ASSISTANT)
                .map(m -> new HistoryMessage(m.getMessageType().getValue(), m.getText()))
                .toList();
    }

    public void clear(UUID conversationId) {
        sessionService.delete(conversationId.toString());
    }

    /** QuestionAnswerAdvisor puts the chunks it retrieved into the response context. */
    @SuppressWarnings("unchecked")
    private static List<Source> sources(Map<String, Object> context) {
        Object retrieved = context.get(QuestionAnswerAdvisor.RETRIEVED_DOCUMENTS);
        if (!(retrieved instanceof List<?> docs)) {
            return List.of();
        }
        return ((List<Document>) docs).stream().map(ChatService::toSource).toList();
    }

    private static Source toSource(Document doc) {
        Map<String, Object> md = doc.getMetadata();
        String text = doc.getText() == null ? "" : doc.getText().strip();
        String snippet = text.length() > SNIPPET_LENGTH ? text.substring(0, SNIPPET_LENGTH) + "…" : text;
        return new Source(
                (String) md.get(IngestionService.DOCUMENT_ID),
                (String) md.get(IngestionService.FILENAME),
                md.get("page_number") instanceof Number n ? n.intValue() : null,
                doc.getScore(),
                snippet);
    }
}
