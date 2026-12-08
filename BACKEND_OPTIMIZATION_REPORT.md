# ORKA backend optimization report

## Follow-up conversation context

The server scopes memory to the conversation ID sent in each chat request. The first SSE metadata chunk returns `metadata.conversationId`. The client must send that same ID with subsequent requests in the thread. Omitting it starts a new conversation. Independent conversations have separate context.

Assistant text now commits before the server sends `COMPLETE`, so the next turn can read it even while embedding and summary work is pending. Existing conversations include up to ten prior messages, with the incoming question supplied separately. Project requests now pass conversation context through the agent workflow too.

## Deployment readiness follow-up

**Production rollout remains on hold.** The backend started with Hibernate schema validation enabled against Neon, and all 11 Maven checks passed in the final run with live-provider checks enabled. Rotate the database password and provider keys shared in chat, and deploy with a freshly generated JWT signing secret. Rotating the JWT secret invalidates existing sessions.

| Check | Result |
| --- | --- |
| Neon connection and schema | PostgreSQL 18.7, pgvector 0.8.1, and both embedding columns are `vector(3072)`. Verified a read-only transaction and ran the three context queries through the actual Spring repositories using a synthetic conversation ID. |
| HTTP startup and authentication | Started embedded Tomcat against Neon. Public health returned 200. Unauthenticated NVIDIA diagnostics and chat with an invalid bearer token returned 401. |
| Providers | NVIDIA model catalog and a one-turn request returned 200. Groq model catalog returned 200. Gemini returned a 3,072-element embedding. The application additionally verified nonblank NVIDIA and Gemini summary responses through its own adapters. |
| Index rollout | The two indexes in the supplied script were absent on Neon. The database was left unchanged. Capture representative query plans on a staging copy before rollout. |
| Dependency support | The smoke run confirmed Spring Boot 3.5.0 with Tomcat 10.1.41. Spring Boot's 3.5.x line has reached its final OSS release, and Apache lists fixes in subsequent Tomcat 10.1 versions. Upgrade to a supported Spring Boot distribution and rerun the smoke suite before an internet-facing release. Applicability of individual advisories depends on deployment configuration. [Spring Boot release announcement](https://spring.io/blog/2026/06/25/spring-boot-3-5-16-available-now/) · [Tomcat security advisories](https://tomcat.apache.org/security-10) |
| Remaining release gate | Exercise authenticated SSE and verify user/assistant writes, subsequent retrieval, and disconnect handling through the target proxy against a disposable staging database. Full project generation, generated-code quality, and production load also still need verification. |

The follow-up fixes the Gemini embedding request's model mismatch and moves the Google key to a request header. It adds a default NVIDIA endpoint consistent with the hosted API, changes the retired Gemini summary model to a configurable Flash-Lite model, and makes DeepSeek credentials optional unless that provider is used. The JWT filter verifies the signed token once, requires expiration, and handles invalid credentials without logging email addresses. The NVIDIA diagnostic now requires authentication. Conversation and message pagination reject sizes outside 1 through 100 and return generic server-error bodies. Missing or unowned conversations return the same 404 from the message endpoint.

For production, explicitly set `SPRING_JPA_HIBERNATE_DDL_AUTO=validate` after provisioning the schema. The application currently defaults to Hibernate's update mode. The smoke test forces schema validation and a read-only Hikari pool. Set `ORKA_LIVE_PROVIDER_SMOKE=true` only when the test should send small synthetic requests using configured provider credentials. The new provider settings are `GEMINI_SUMMARY_MODEL` (default `gemini-3.5-flash-lite`), `NVIDIA_BASE_URL` (default `https://integrate.api.nvidia.com/v1`), and optional `DEEPSEEK_API_KEY`. [NVIDIA API docs](https://docs.api.nvidia.com/nim/reference/llm-apis) · [Gemini model deprecations](https://ai.google.dev/gemini-api/docs/deprecations)

## Original architecture

ORKA uses Spring Boot 3.5.0, Spring MVC, JPA, and PostgreSQL with pgvector. Maven targets Java 19 and the Dockerfile builds and runs on Java 21. WebClient handles provider HTTP calls and Reactor exposes the SSE publisher. The repository has NVIDIA, Gemini, Groq, and DeepSeek integration code. The capability router and active project agents select NVIDIA. The live embedding and memory summary paths use Gemini.

`POST /api/gemini/chat` resolves the authenticated user and delegates to the chat orchestrator. The orchestrator resolves an owned conversation or creates one, embeds and stores the user turn, loads recent messages and conversation-scoped semantic memory, detects capability and intent, and builds the model input. A recognized project request invokes Architect, then Developer using the plan. For code-domain projects, Reviewer consumes the generated project, and Refactorer runs if the review score falls below 90. The normal response path issues one generation call. The code parser extracts artifacts and assembles the project tree. SSE sends metadata, text, optional sections, artifacts, the tree, and completion. A background task persists assistant text and periodically consolidates conversation memory.

The checked-in retrieval path scopes candidates by conversation and enters through an owner check. Project-wide and cross-session retrieval were described in the brief but are absent from the active path. The active project generation input uses the user request and architecture plan. It previously assembled memory and a general-purpose prompt that the Developer branch discarded.

## Bottlenecks and changes

The ordering below reflects the request path and expected impact. Only the SSE pacing experiment quantified latency.

| Rank | Bottleneck | Change and evidence |
| --- | --- | --- |
| 1 | Blocking model calls before the first SSE event, plus an explicit 30 ms delay per event | Emit metadata before embedding and inference, subscribe to execution lazily, and emit the existing ordered chunks without scheduled pacing. The table below measures the pacing change. |
| 2 | Worker contention and providers without explicit blocking limits | Move blocking chat orchestration onto a dedicated scheduler with 16 workers and up to 8 queued tasks per backing worker. Enforce a whole-request deadline and 90-second provider call limits. A fixture with 24 requests verified a peak of 16 inference workers. |
| 3 | Discarded or redundant memory work | Skip the recent-message and two vector lookups for new conversations and when a successful architecture plan selects the Developer input path. Deduplicate semantic matches already represented in the recent window. Bound each memory section and retain more recent turns first when trimming. |
| 4 | Conversation scans, NULL scores, and unstable SQL ties | Keep exact weighted cosine ranking within the authorized conversation. Exclude rows with no vector from semantic ranking and add deterministic tie-breaking. Supply separate concurrent PostgreSQL indexes for deployment. |
| 5 | Response copies and verbose logs | Accumulate assistant text with a subscriber-local string builder. Reuse one initialized NVIDIA client, remove response dumps from the main execution and Architect paths, make SQL logging opt-in, and record inference timing and request lifecycle timing at debug level. |

An embedding failure now permits generation with recent text and stores the affected message with a nullable vector. A client that disconnects immediately after receiving metadata can leave a newly created empty conversation. Assistant writes and consolidation continue as best-effort asynchronous work. The subscriber cancellation test covers stopping before inference. JDBC and synchronous HTTP cancellation during an in-flight operation remain dependent on the underlying client.

## Configuration

| Setting | Default | Purpose |
| --- | --- | --- |
| `ORKA_CHAT_DEADLINE` | `120s` | Deadline from subscription to completion, including scheduler wait. |
| `ORKA_MVC_ASYNC_TIMEOUT` | `125s` | Servlet async timeout. Keep this above the application deadline to allow the terminal SSE error to be sent. |
| `ORKA_CHAT_MEMORY_SECTION_CHARACTERS` | `12000` | UTF-16 character budget per recent, relevant, or summary memory section. This is a payload guard for memory, independent of model tokenization. |
| `SHOW_SQL` | `false` | Enables Hibernate SQL output when needed. |

The new settings are optional. Existing database, JWT, and provider environment variables are still required for the configured integrations. Enable DEBUG for the orchestrator and AI service to collect request IDs, first-text timing, completion, and provider/model duration. The provider timer excludes persistence and retrieval.

## PostgreSQL rollout

Run [conversation_indexes.sql](ops/postgresql/conversation_indexes.sql) against the existing schema in a maintenance window with autocommit and stop-on-error enabled. The script adds a composite B-tree for latest-message retrieval and a partial B-tree to narrow embedded summary candidates. It does not run at application startup. Inspect any invalid index before rerunning a failed concurrent build. On staging, check `pg_extension.extversion` for `vector` and capture `EXPLAIN (ANALYZE, BUFFERS)` for the two semantic queries and latest-message query using representative conversation sizes.

The rank expression combines cosine distance with importance and, for messages, recency. Its order is different from the raw ascending distance order required by an ANN index scan. Pgvector also documents a 2,000-dimension limit for ANN indexes on `vector`, below ORKA's 3,072 dimensions. An ANN candidate-and-rerank design would require measuring recall with conversation filters and the weighted ranking. This change ships exact search and leaves stored vectors and embedding configuration intact. [pgvector indexing and query requirements](https://github.com/pgvector/pgvector#querying)

## Original validation and benchmark

The original and updated backends compiled. In the final full-suite run, ten checks passed and the existing Spring context test failed during datasource initialization because `DB_URL` was unset. The baseline failed for the same reason. This environment had no configured PostgreSQL/pgvector instance or Docker executable for integration, planner, and migration validation.

The focused suite ran ten checks, including the opt-in benchmark, with zero failures. It covers metadata before inference, early cancellation, ownership failure before retrieval, operation during embedding outage, deadline handling, concurrent worker limits, empty and truncated context, and SSE event order. Run the same suite on Windows with:

```powershell
.\mvnw.cmd -B '-Dtest=ChatOrchestratorServiceTest,ContextAssemblyServiceTest,StreamingResponseBuilderServiceTest' '-Dorka.benchmark=true' test
```

The in-process SSE benchmark used the original 30 ms Reactor pacing operator and the optimized publisher with identical 12-sentence inputs and 13 events. Each implementation had two warmups and 20 timed subscriptions on Windows with Java 26.0.2. Values are milliseconds. With 20 samples, p99 is the observed maximum.

| Measurement | Original p50 / p95 / p99 | Optimized p50 / p95 / p99 |
| --- | --- | --- |
| First TEXT after subscribing to the response builder | 33.669 / 46.369 / 47.826 | 0.053 / 0.071 / 0.146 |
| Response builder completion | 428.109 / 442.976 / 451.205 | 0.062 / 0.079 / 0.160 |

The benchmark isolates response chunk delivery after generation. It excludes model inference, network and proxy buffering, servlet serialization, and database time. The query savings are derived from the code path. Production latency, retrieval relevance, vector query plans, generated-code quality, and real-provider costs remain unmeasured.

## Remaining work

- Add provider-native token streaming for a verified model and preserve structured section and artifact fidelity. Current useful text still follows complete provider generation and parsing.
- Benchmark single-agent engineering, multi-agent projects, history-heavy retrieval, large artifacts, real slow-provider scenarios, and real socket disconnects against a versioned staging workload. Use a labeled retrieval set and compile generated projects to verify quality.
- Verify the installed pgvector extension and the existing embedding request configuration against the live model. Check whether projections, session-local caching, and candidate reranking justify their costs on representative data.
- Evaluate prompt tokenization, provider availability and fallback policy, quotas, rate limits, timers and histograms, and connection-pool saturation under load before setting production limits. No new cache, retry, circuit-breaker, or fallback policy was introduced in this pass.
- Make assistant memory persistence durable and ensure summary checkpoints are idempotent under concurrent requests.

## Modified files

Production Java paths are relative to `src/main/java/com/arijit/nexus_backend/`.

- `ai/agent/architect/service/ArchitectAgentService.java`
- `ai/embedding/service/EmbeddingService.java`
- `ai/executor/service/CapabilityExecutionService.java`
- `ai/executor/service/ContextAssemblyService.java`
- `ai/orchestrator/ChatOrchestratorService.java`
- `ai/provider/deepseek/service/DeepSeekService.java`
- `ai/provider/gemini/service/GeminiService.java`
- `ai/provider/groq/service/GroqProvider.java`
- `ai/provider/groq/service/GroqService.java`
- `ai/provider/nvidia/service/NvidiaProvider.java`
- `ai/provider/service/AIService.java`
- `ai/stream/service/StreamingResponseBuilderService.java`
- `conversation/controller/ConversationController.java`
- `memory/repository/MemorySummaryRepository.java`
- `message/controller/MessageController.java`
- `message/repository/MessageRepository.java`
- `message/service/MessageService.java`
- `security/config/SecurityConfig.java`
- `security/filter/JwtAuthenticationFilter.java`
- `security/service/JwtService.java`
- `user/controller/UserController.java`

Other paths are relative to the repository root.

- `src/main/resources/application.properties`
- `src/test/java/com/arijit/nexus_backend/NexusBackendApplicationTests.java`
- `src/test/java/com/arijit/nexus_backend/ai/executor/service/ContextAssemblyServiceTest.java`
- `src/test/java/com/arijit/nexus_backend/ai/orchestrator/ChatOrchestratorServiceTest.java`
- `src/test/java/com/arijit/nexus_backend/ai/stream/service/StreamingResponseBuilderServiceTest.java`
- `ops/postgresql/conversation_indexes.sql`
- `BACKEND_OPTIMIZATION_REPORT.md`
