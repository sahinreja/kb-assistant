package com.example.kb.chat;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import com.example.kb.chat.ChatDtos.ChatResponse;
import com.example.kb.chat.ChatDtos.ConversationSummary;
import com.example.kb.chat.ChatDtos.Done;
import com.example.kb.chat.ChatDtos.Failed;
import com.example.kb.chat.ChatDtos.Source;
import com.example.kb.chat.ChatDtos.Started;
import com.example.kb.chat.ChatDtos.Token;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import reactor.core.publisher.Flux;

import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(ChatController.class)
class ChatControllerTest {

    @Autowired
    MockMvc mvc;

    @MockitoBean
    ChatService chatService;

    @Test
    void returnsAnswerWithSources() throws Exception {
        UUID conv = UUID.randomUUID();
        when(chatService.ask(any(), eq("What is our refund policy?"), any()))
                .thenReturn(new ChatResponse(conv, "30 days.",
                        List.of(new Source("doc-1", "policy.pdf", 2, 0.82, "Refunds within 30 days…"))));

        mvc.perform(post("/api/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"message\":\"What is our refund policy?\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.conversationId").value(conv.toString()))
                .andExpect(jsonPath("$.answer").value("30 days."))
                .andExpect(jsonPath("$.sources[0].filename").value("policy.pdf"))
                .andExpect(jsonPath("$.sources[0].page").value(2));
    }

    @Test
    void streamsAnswerAsServerSentEvents() throws Exception {
        UUID conv = UUID.randomUUID();
        when(chatService.stream(any(), eq("Refunds?"), any())).thenReturn(Flux.just(
                new Started(conv),
                new Token("30 "),
                new Token("days."),
                new Done(List.of(new Source("doc-1", "policy.pdf", 2, 0.82, "Refunds within 30 days…")))));

        MvcResult result = mvc.perform(post("/api/chat/stream")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"message\":\"Refunds?\"}"))
                .andExpect(request().asyncStarted())
                .andReturn();

        mvc.perform(asyncDispatch(result))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.TEXT_EVENT_STREAM))
                .andExpect(content().string(containsString("event:start\ndata: {\"conversationId\":\"" + conv + "\"}")))
                .andExpect(content().string(containsString("event:token\ndata: {\"text\":\"30 \"}")))
                .andExpect(content().string(containsString("event:token\ndata: {\"text\":\"days.\"}")))
                .andExpect(content().string(containsString("event:done\ndata: {\"sources\":[{\"documentId\":\"doc-1\"")));
    }

    @Test
    void streamReportsModelFailureAsErrorEvent() throws Exception {
        when(chatService.stream(any(), any(), any())).thenReturn(Flux.just(
                new Started(UUID.randomUUID()), new Failed("The model call failed: quota exceeded")));

        MvcResult result = mvc.perform(post("/api/chat/stream")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"message\":\"Hi\"}"))
                .andReturn();

        mvc.perform(asyncDispatch(result))
                .andExpect(content().string(containsString(
                        "event:error\ndata: {\"detail\":\"The model call failed: quota exceeded\"}")));
    }

    @Test
    void listsPastConversations() throws Exception {
        when(chatService.conversations()).thenReturn(List.of(
                new ConversationSummary("c-1", "What is our refund policy?", 4,
                        OffsetDateTime.of(2026, 12, 11, 16, 27, 0, 0, ZoneOffset.UTC))));

        mvc.perform(get("/api/chat"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value("c-1"))
                .andExpect(jsonPath("$[0].title").value("What is our refund policy?"))
                .andExpect(jsonPath("$[0].messageCount").value(4));
    }

    @Test
    void rejectsBlankMessage() throws Exception {
        mvc.perform(post("/api/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"message\":\"  \"}"))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(chatService);
    }
}
