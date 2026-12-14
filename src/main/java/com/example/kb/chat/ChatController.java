package com.example.kb.chat;

import java.util.List;
import java.util.UUID;

import com.example.kb.chat.ChatDtos.ChatRequest;
import com.example.kb.chat.ChatDtos.ChatResponse;
import com.example.kb.chat.ChatDtos.ConversationSummary;
import com.example.kb.chat.ChatDtos.Done;
import com.example.kb.chat.ChatDtos.Failed;
import com.example.kb.chat.ChatDtos.HistoryMessage;
import com.example.kb.chat.ChatDtos.Started;
import com.example.kb.chat.ChatDtos.StreamEvent;
import com.example.kb.chat.ChatDtos.Token;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Flux;

@RestController
@RequestMapping("/api/chat")
public class ChatController {

    private final ChatService chatService;

    public ChatController(ChatService chatService) {
        this.chatService = chatService;
    }

    @PostMapping
    public ChatResponse chat(@Valid @RequestBody ChatRequest request) {
        return chatService.ask(request.conversationId(), request.message(), request.documentId());
    }

    /**
     * Streams the answer as Server-Sent Events (text/event-stream): "start", then many "token" events, then
     * "done" with the sources, or "error". Spring MVC writes each Flux element to the response as it arrives.
     */
    @PostMapping(path = "/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public Flux<ServerSentEvent<StreamEvent>> stream(@Valid @RequestBody ChatRequest request) {
        return chatService.stream(request.conversationId(), request.message(), request.documentId())
                .map(event -> ServerSentEvent.<StreamEvent>builder(event).event(eventName(event)).build());
    }

    private static String eventName(StreamEvent event) {
        return switch (event) {
            case Started s -> "start";
            case Token t -> "token";
            case Done d -> "done";
            case Failed f -> "error";
        };
    }

    @GetMapping
    public List<ConversationSummary> conversations() {
        return chatService.conversations();
    }

    @GetMapping("/{conversationId}")
    public List<HistoryMessage> history(@PathVariable UUID conversationId) {
        return chatService.history(conversationId);
    }

    @DeleteMapping("/{conversationId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void clear(@PathVariable UUID conversationId) {
        chatService.clear(conversationId);
    }
}
