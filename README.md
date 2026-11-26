# SupportLens

**A support knowledge assistant that answers from your documentation and shows its evidence.**

Upload a runbook, ask a question, and inspect the passages behind the answer. SupportLens combines semantic retrieval with an LLM using Retrieval-Augmented Generation (RAG). It includes a Java/Spring Boot API, Angular UI, PostgreSQL/pgvector storage, citation validation, and an evaluation runner.

For example, upload `sample-docs/order-troubleshooting.md` and ask: **"An order is stuck in Processing. What should I check?"** The expected evidence describes payment authorization, the fulfillment queue, and re-publishing the order event. Open the returned citations to verify the generated answer.

## What is implemented

- Parse TXT, Markdown, PDF, and DOCX uploads using Apache Tika, then split text into token-based chunks.
- Persist document metadata and ordered chunks; embed/index each chunk using Spring AI and pgvector.
- Retrieve with configurable top-K and a cosine-similarity threshold, then generate an answer from the retrieved evidence.
- Reject invalid model JSON, unknown citation IDs, and unsupported answers; skip chat generation when retrieval is empty.
- Inspect source passages, list documents, and delete documents together with their vectors.
- Use a responsive Angular UI with upload progress states, answer/error feedback, and expandable citations.
- Evaluate source-level retrieval hits, citation hits, keyword checks, abstention, latency, and reported chat token usage.
- Build the full stack with Docker Compose; run unit tests and a Testcontainers integration suite through CI.

The original phases 0-7 have implementations. A demo recording and live-provider evaluation report remain portfolio steps; they are not replaced with invented screenshots or metrics. See [verification status](#verification-status) for checks actually run.

## Architecture

```mermaid
flowchart LR
    UI[Angular UI] --> API[Spring MVC API]
    API --> ING[Ingestion service]
    ING --> PARSE[Tika + token splitter]
    PARSE --> CHUNKS[Document/chunk records]
    PARSE --> VS[Spring AI VectorStore]
    VS --> EMB[OpenAI embeddings]
    VS <--> DB[(PostgreSQL + pgvector)]
    CHUNKS --> DB
    API --> RAG[RAG service]
    RAG -->|question + top-K + threshold| VS
    RAG -->|question + retrieved passages| LLM[Spring AI ChatModel / OpenAI]
    LLM --> VALIDATE[Parse JSON + validate citation IDs]
    VALIDATE --> UI
```

**Ingestion:** file validation → text extraction → token splitting → document/chunk persistence → embeddings and vector writes. Chunk UUIDs also identify vector rows. Metadata and vector writes share the PostgreSQL DataSource and transaction; external provider calls cannot be rolled back.

**Answering:** validate question → embed query → retrieve passages → return fallback if empty → send evidence and question to the chat model → parse its JSON → accept only retrieved citation IDs. The response separates retrieved candidates from model-selected citations and includes latency and chat usage.

`grounded=true` means the model reported support and its citation IDs passed validation. It is **not proof of factual entailment**. A real retrieved passage can still be misinterpreted. Similarity scores are not confidence probabilities.

Read the [architecture and interview guide](docs/ARCHITECTURE_AND_INTERVIEW_GUIDE.md) for the complete code map, data model, walkthroughs, AI concepts, tradeoffs, 52 interview questions, and demo script.

## Stack

| Layer | Implementation |
| --- | --- |
| Backend | Java 21 target, Spring Boot 3.4.5, Bean Validation, JPA, Flyway |
| AI | Spring AI 1.0.0, OpenAI ChatModel and embeddings |
| Defaults | `gpt-4o-mini`, `text-embedding-3-small`, 1536 dimensions |
| Search | PostgreSQL 16 with pgvector; HNSW and cosine distance |
| Parsing | Apache Tika through Spring AI; TokenTextSplitter defaults |
| Frontend | Angular 20 standalone component, TypeScript, same-origin API calls |
| Delivery | Multi-stage Dockerfile, Compose, GitHub Actions |
| Tests | JUnit/Mockito/MockMvc; Testcontainers with local fake embedding HTTP server |
| Evaluation | Python 3.10+ standard library; synthetic cases and source documents |

Versions are pinned in `pom.xml` and `frontend/package-lock.json`. Treat dependency upgrades as tested maintenance work rather than assuming version interchangeability.

## Run the complete demo

Prerequisites: Docker Engine/Desktop with Compose, an OpenAI API key with access to the configured models, and Python 3.10+ for seeding/evaluation.

```bash
cp .env.example .env
# Set OPENAI_API_KEY in .env before continuing.
docker compose up --build -d
```

PowerShell uses `Copy-Item .env.example .env` for the first command. Compose reads `.env` automatically. Provider calls incur usage charges. Keep keys out of Git.

Open **http://localhost:8080**. The Docker build compiles Angular and serves it from the Spring Boot JAR, so the browser and API share an origin.

```bash
python eval/seed.py
```

This uploads the three sample guides and skips filenames already present. You can also upload them from the UI. Try:

- "An order is stuck in Processing. What should I check?"
- "How should I fix a webhook delivery returning HTTP 401?"
- "How long is a password reset link valid?"
- "What is the enterprise subscription price in Indian rupees?" (absent from the guides; should abstain)

Useful links: [Swagger](http://localhost:8080/swagger-ui.html), [health](http://localhost:8080/actuator/health), [service info](http://localhost:8080/api).

Inspect startup with `docker compose logs -f app`. Stop with `docker compose down`; the named PostgreSQL volume retains knowledge-base data. A key is needed for ingestion and query embeddings; setting a placeholder only allows application startup.

## Local development

Prerequisites: JDK 21, Maven 3.9+, Node 22, Docker for PostgreSQL.

```bash
docker compose up -d postgres
```

Set `OPENAI_API_KEY` in the shell that runs Maven:

```powershell
$env:OPENAI_API_KEY = "your-key"
mvn spring-boot:run
```

On bash/zsh use `export OPENAI_API_KEY="your-key"`. Spring Boot does **not** automatically load the Compose `.env` file. If you change the database password in `.env`, also export `POSTGRES_PASSWORD` for local Maven runs. Changing a password on an existing PostgreSQL volume requires updating that database's role password as well.

In another terminal:

```bash
cd frontend
npm ci
npm start
```

Open **http://localhost:4200**. Angular proxies `/api` and `/actuator` to port 8080. Access Swagger directly at port 8080. A plain Maven run serves the API; the combined UI is packaged by the Docker build.

## API

| Method | Route | Result |
| --- | --- | --- |
| GET | `/api` | Service information and implemented roadmap |
| GET | `/actuator/health` | Health status |
| POST | `/api/documents` | Multipart `file` upload; returns document ID and chunk count |
| GET | `/api/documents` | Documents ordered by ingestion time |
| GET | `/api/documents/{id}/chunks` | Ordered stored passages for source inspection |
| DELETE | `/api/documents/{id}` | Deletes vectors and document/chunks; 204 on success |
| POST | `/api/chat` | Answer, grounding state, citations, retrieval candidates, latency, usage |

```bash
curl -F "file=@sample-docs/order-troubleshooting.md" http://localhost:8080/api/documents
curl -H "Content-Type: application/json" -d '{"question":"How long do refunds take?","topK":4}' http://localhost:8080/api/chat
```

Use `curl.exe` in PowerShell to avoid older PowerShell's `curl` alias. For chat in PowerShell:

```powershell
Invoke-RestMethod http://localhost:8080/api/chat -Method Post -ContentType 'application/json' -Body '{"question":"How long do refunds take?","topK":4}'
```

Response fields:

| Field | Meaning |
| --- | --- |
| `answer` | Generated text or the fixed documentation-insufficient fallback |
| `grounded` | Supported flag plus valid citation references; see grounding limitation above |
| `citations` | Selected evidence with `id`, `documentId`, `source`, `chunkIndex`, `snippet`, and `score` |
| `retrievedPassages` | Accepted search candidates, including candidates not cited by the model |
| `latencyMs` | End-to-end service duration measured using a monotonic clock |
| `inputTokens`, `outputTokens` | Provider-reported chat usage; null if chat was skipped/unreported; excludes embedding usage |

Errors use ProblemDetail: invalid input 400, missing document 404, oversized upload 413, AI provider errors 502, and unexpected failures 500 with a generic client-safe message. Uploads are synchronous and return only after indexing succeeds.

## Configuration

Use environment overrides or `src/main/resources/application.yml`.

| Property or environment variable | Default / purpose |
| --- | --- |
| `OPENAI_API_KEY` | Real key needed for provider calls |
| `POSTGRES_PASSWORD` | `supportlens` for the local demo |
| `SPRING_DATASOURCE_URL` | Local PostgreSQL connection; Compose points it to `postgres` |
| `spring.ai.openai.chat.options.model` | `gpt-4o-mini` |
| `spring.ai.openai.embedding.options.model` | `text-embedding-3-small` |
| `spring.ai.vectorstore.pgvector.dimensions` | `1536`; must match the embedding output |
| `supportlens.rag.top-k` | `4`; request override must be 1-10 |
| `supportlens.rag.similarity-threshold` | `0.5`; valid range 0-1 |
| `supportlens.rag.system-prompt` | Evidence-only answering instructions |

Questions are limited to 2000 characters. Uploads are limited to 25 MB, 500,000 extracted characters, and 200 chunks. Provider RestClient connection/read timeouts are 10/60 seconds per request. The splitter uses library defaults; no custom overlap algorithm is implemented. Changing embedding models requires re-embedding the corpus even if dimensions match.

## Tests and evaluation

```bash
mvn test
mvn verify
cd frontend
npm ci
npm run build
cd ..
python -m unittest discover -s eval -p 'test_*.py'
```

`mvn test` runs offline unit/API tests with no database or real key. `mvn verify` additionally packages the app and runs `SupportLensIT` against a real pgvector container with a local embedding HTTP stub. The integration tests skip when Docker is absent; a green exit with skips does not prove database behavior. CI runs on a Docker-enabled Ubuntu runner and also builds Angular and the Docker image.

After starting the app and seeding the corpus:

```bash
python eval/run.py --output eval/results.json
```

The 11-case set includes eight answerable and three unanswerable/adversarial questions. Reports contain source-level retrieval hit@K, citation hits, keyword pass rate, abstention accuracy, mean/p95 latency, chat token totals, and per-case answers. **Keyword checks are a correctness proxy, not semantic accuracy.** Report completion/error counts with quality rates. See [evaluation instructions](eval/README.md).

### Verification status

Local verification during implementation: 18 backend unit/API tests, Maven packaging, 2 Python evaluation-logic tests, and the Angular production build passed. The 3 real database tests were discovered and skipped because Docker is unavailable on the implementation machine. Browser visual/interaction QA could not run because the browser access host was unavailable. Live OpenAI evaluation needs a user-configured key and has no bundled performance/accuracy claims. Details are recorded in [verification notes](docs/VERIFICATION.md).

## Repository map

```text
src/main/java/com/supportlens/
  web/          API controllers and request/response records
  ingestion/    parsing, chunk persistence, vector indexing, deletion
  rag/          retrieval, prompting, citation validation, fallback
  config/       validated retrieval configuration and HTTP timeouts
  common/       ProblemDetail exception handling
src/main/resources/db/migration/  metadata schema and extensions
src/test/                        offline and container integration tests
frontend/                        Angular application and lockfile
sample-docs/                     three synthetic support guides
eval/                            seeding, evaluation cases, runner and checks
docs/                            architecture/interview guide and verification notes
Dockerfile                       Angular + Maven build, non-root JRE runtime
docker-compose.yml               app and persistent pgvector database
.github/workflows/ci.yml          backend, frontend, evaluation checks, image build
```

## Scope and next improvements

This is a local portfolio/demo application with a shared, unauthenticated knowledge base. Compose binds exposed ports to localhost. Use synthetic/public documents: extracted text is sent to the configured model provider. There is no OCR, conversation memory, original-file archive, tenant isolation, rate limiting, or automatic upload deduplication.

The most useful next steps are evidence-led:

1. Run live evaluation and manually label the answers; save configuration and real results, then record a short demo.
2. Compare the current vector baseline with hybrid keyword/vector search and reranking, especially for error codes and exact identifiers.
3. Add authentication, ownership checks, and tenant filters before exposing the service to multiple users.
4. Move large-document work to background jobs with progress, idempotency, retries, and versioned indexes when the workload justifies it.

## Resume wording

> Built a Java/Spring AI RAG assistant over support documentation using PostgreSQL/pgvector, with an Angular UI, validated source citations, abstention guardrails, transactional ingestion, and an evaluation runner for retrieval hits, latency, and token usage.

Add quantitative results only after running the evaluation and understanding its metric definitions. Prepare to explain the full upload/query paths and one measured design tradeoff using the [interview guide](docs/ARCHITECTURE_AND_INTERVIEW_GUIDE.md).
