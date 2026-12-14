package com.example.kb.config;

import java.util.ArrayList;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.advisor.api.Advisor;
import org.springframework.ai.chat.client.advisor.vectorstore.QuestionAnswerAdvisor;
import org.springframework.ai.session.EventFilter;
import org.springframework.ai.session.SessionService;
import org.springframework.ai.session.advisor.SessionAdvisors;
import org.springframework.ai.transformer.splitter.TokenTextSplitter;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class AiConfig {

    static final String SYSTEM_PROMPT = """
            You are a helpful assistant for an internal knowledge base.
            Answer using ONLY the context documents provided with each question.
            The context is searched again for every question, and documents may have been uploaded since
            your earlier answers. Always answer from the context provided with the current question, even if
            earlier answers in this conversation said no data or no documents were available.
            Use the earlier conversation only to understand what the user is referring to.
            If the current context does not contain the answer, say you don't know. Do not make things up.
            Keep answers concise. When useful, mention which document the answer came from.
            """;

    /**
     * The RAG chat client. Every call goes through these advisors:
     * 1. Session advisors (Spring AI Session API): load the conversation's recent messages from Postgres
     *    (ai_session / ai_session_event tables), add them to the prompt, and save the new question and answer.
     *    SessionService is auto-configured by spring-ai-starter-model-session-jdbc.
     * 2. QuestionAnswerAdvisor: embeds the question, searches pgvector and adds the top chunks as context.
     */
    @Bean
    ChatClient chatClient(ChatClient.Builder builder, SessionService sessionService,
                          VectorStore vectorStore, KbProperties props) {
        var search = SearchRequest.builder()
                .topK(props.retrieval().topK())
                .similarityThreshold(props.retrieval().similarityThreshold())
                .build();

        // The whole conversation stays in the database (the UI shows it), but only the last N messages
        // are sent to the model, to keep prompts small.
        var advisors = new ArrayList<Advisor>(SessionAdvisors.builder(sessionService)
                .memory(memory -> memory.eventFilter(EventFilter.lastN(props.memory().maxMessages())))
                .build());
        advisors.add(QuestionAnswerAdvisor.builder(vectorStore).searchRequest(search).build());

        return builder
                .defaultSystem(SYSTEM_PROMPT)
                .defaultAdvisors(advisors)
                .build();
    }

    @Bean
    TokenTextSplitter textSplitter(KbProperties props) {
        return TokenTextSplitter.builder()
                .withChunkSize(props.chunking().chunkSize())
                .withChunkOverlap(props.chunking().chunkOverlap())
                .build();
    }
}
