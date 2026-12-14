package com.example.kb.chat;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public final class ChatDtos {

    private ChatDtos() {}

    /**
     * @param conversationId omit to start a new conversation
     * @param message        the user's question
     * @param documentId     optional: only search inside this document
     */
    public record ChatRequest(UUID conversationId,
                              @NotBlank @Size(max = 4000) String message,
                              UUID documentId) {}

    public record ChatResponse(UUID conversationId, String answer, List<Source> sources) {}

    /** A chunk the answer was grounded on. */
    public record Source(String documentId, String filename, Integer page, Double score, String snippet) {}

    public record HistoryMessage(String role, String content) {}

    /** One past conversation, for the sidebar list. Title = the first question asked. */
    public record ConversationSummary(String id, String title, int messageCount, OffsetDateTime lastMessageAt) {}
}
