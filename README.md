# KB Assistant

A knowledge-base chatbot built with **Spring Boot 4**, **Spring AI 2**, **Ollama (local Qwen3)** and **PostgreSQL + pgvector**.
You upload documents, and the assistant answers questions from them, cites the chunks it used, and remembers each conversation.

## How it works

```
Upload (PDF, Markdown, DOCX, TXT, …)
  → DocumentReader (PDF / Markdown / Tika)       extract text
  → TokenTextSplitter                            ~800-token chunks, 100 overlap
  → Ollama nomic-embed-text                      768-dim vectors
  → pgvector (vector_store table, HNSW index)

Question
  → SessionAdvisors (Spring AI Session API)      adds recent turns, saves new ones (ai_session tables)
  → QuestionAnswerAdvisor                        embeds question, top-5 similar chunks from pgvector
  → Ollama chat model (qwen3:1.7b)               answers from that context only
  → answer + sources (filename, page, score, snippet)
```

## Project layout

| Path | What it does |
|---|---|
| `config/AiConfig.java` | ChatClient with the RAG and session (memory) advisors, system prompt, text splitter |
| `config/KbProperties.java` | Tuning knobs (`kb.*` in application.yml): top-k, similarity threshold, chunk size, memory size |
| `ingest/IngestionService.java` | ETL: read → split → tag with `document_id` → embed + store. Also list/delete |
| `ingest/DocumentReaderFactory.java` | Picks a reader by file extension |
| `chat/ChatService.java` | Asks the question, returns the answer plus the retrieved sources; `stream()` sends the answer in pieces |
| `db/migration/V1..V4` | Flyway schema: pgvector table + HNSW index, documents, session (conversation) tables, 768-dim embeddings |
| `static/index.html` | Minimal web UI |

## Run it

**You need:** Java 21+, [Ollama](https://ollama.com) (`brew install ollama`), and PostgreSQL with the pgvector extension.

1. Have Postgres with pgvector running. Pick one:

   - **Local Postgres (default, port 5432).** Install pgvector (`brew install pgvector` for Homebrew Postgres 18/19),
     then create the database once. The app logs in as `postgres` by default (see `application.yml`):

     ```bash
     psql -d postgres -c "CREATE DATABASE kb;"
     psql -d kb -c "CREATE EXTENSION IF NOT EXISTS vector;"
     ```

   - **Docker (port 5433).** Start the bundled container, and point the app at it:

     ```bash
     docker compose up -d
     export DB_URL=jdbc:postgresql://localhost:5433/kb DB_USER=kb DB_PASSWORD=kb
     ```

2. Start Ollama and pull the models (the app also pulls missing ones at startup, which can take a few minutes):

   ```bash
   ollama serve                  # or open the Ollama app
   ollama pull qwen3:1.7b
   ollama pull nomic-embed-text
   ```

   To use other models, set the variables below in your shell or in a `.env` file in the project folder
   (copy `.env.example`). The app loads it automatically, and Git ignores it.

3. Start the app (Flyway creates the tables on first start):

   ```bash
   ./mvnw spring-boot:run
   ```

4. Open http://localhost:8080, upload a document and ask questions.

Any other Postgres 13+ with [pgvector](https://github.com/pgvector/pgvector#installation) works too:
set `DB_URL`, `DB_USER` and `DB_PASSWORD`.

## API

```bash
# Upload and index a document
curl -F "file=@handbook.pdf" localhost:8080/api/documents

# List / delete documents
curl localhost:8080/api/documents
curl -X DELETE localhost:8080/api/documents/{id}

# Ask (omit conversationId to start a new conversation; documentId is optional)
curl -H 'Content-Type: application/json' localhost:8080/api/chat \
  -d '{"message":"How many vacation days do new hires get?"}'

# Follow-up in the same conversation
curl -H 'Content-Type: application/json' localhost:8080/api/chat \
  -d '{"conversationId":"<id from previous answer>","message":"And after 3 years?"}'

# Streamed answer (Server-Sent Events: start, token…, done with sources; the UI uses this)
curl -N -H 'Content-Type: application/json' localhost:8080/api/chat/stream \
  -d '{"message":"What is our refund policy?"}'

# Conversation history / clear it
curl localhost:8080/api/chat/{conversationId}
curl -X DELETE localhost:8080/api/chat/{conversationId}
```

## Configuration

| Setting | Default | Notes |
|---|---|---|
| `OLLAMA_BASE_URL` | `http://localhost:11434` | Where Ollama runs |
| `OLLAMA_CHAT_MODEL` | `qwen3:1.7b` | Any Ollama chat model, e.g. `qwen3:8b` for better answers |
| `OLLAMA_EMBEDDING_MODEL` | `nomic-embed-text` | Must produce 768-dim vectors (see below) |
| `DB_URL` / `DB_USER` / `DB_PASSWORD` | `localhost:5432/kb`, `postgres`, `password` | |
| `kb.retrieval.top-k` | 5 | Chunks sent to the model per question |
| `kb.retrieval.similarity-threshold` | 0.35 | Raise it for stricter matches, lower it if answers say "I don't know" too often |
| `kb.chunking.chunk-size` / `chunk-overlap` | 800 / 100 | Tokens |
| `kb.memory.max-messages` | 6 | Recent messages sent back to the model (the full history stays stored) |
| `spring.ai.session.time-to-live` | 60d | How long a conversation is kept |

> The embedding size (768) appears in `application.yml` **and** in `V4__ollama_embeddings.sql`.
> If you switch to an embedding model with another size, change both (in a new migration) and re-ingest your documents.

## Tests

```bash
./mvnw test
```

- `ChatControllerTest` and `DocumentReaderFactoryTest` run anywhere.
- `KbAssistantIntegrationTest` runs the full flow against a real pgvector container and the local Ollama models.
  It is skipped unless Docker and Ollama are running.

## Ideas for next steps

1. **Better retrieval:** query rewriting with `RetrievalAugmentationAdvisor`, hybrid search (pgvector + Postgres full-text `tsvector`), re-ranking.
2. **Async ingestion:** move embedding off the request thread so big files don't time out.
3. **Access control:** add `owner`/`team` metadata to chunks and filter on it per user.
4. **Tools / agents:** expose `@Tool` methods (for example "create a support ticket") to the ChatClient.
5. **Evaluation:** use Spring AI's `RelevancyEvaluator` on a set of question/answer pairs to measure quality.
6. **Observability:** Spring AI emits Micrometer metrics for token usage and latency. Hook up Prometheus/Grafana.
7. **MCP server:** expose your knowledge base as an MCP tool so other AI apps can search it.
