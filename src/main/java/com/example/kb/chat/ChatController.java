package com.example.kb.chat;

import java.util.List;
import java.util.UUID;

import com.example.kb.chat.ChatDtos.ChatRequest;
import com.example.kb.chat.ChatDtos.ChatResponse;
import com.example.kb.chat.ChatDtos.ConversationSummary;
import com.example.kb.chat.ChatDtos.HistoryMessage;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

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
