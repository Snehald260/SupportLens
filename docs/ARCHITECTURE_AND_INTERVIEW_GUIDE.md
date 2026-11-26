# SupportLens architecture and interview guide

SupportLens turns support documentation into a searchable knowledge base and uses a language model to answer questions from retrieved passages. This guide explains the actual implementation, the concepts behind it, and the tradeoffs to discuss in an interview. Read it alongside the source and run the demo yourself before using the project on a resume.

## Project pitch

**Thirty seconds:** "I built a support knowledge assistant with Java, Spring Boot, Spring AI, Angular, and PostgreSQL with pgvector. It parses uploaded documents, embeds their chunks, retrieves relevant passages for each question, and generates answers with verifiable citations. It can abstain when evidence is missing, and an evaluation runner measures retrieval hits, answer keyword checks, abstention, latency, and token usage."

**Two minutes:** Explain a concrete order-support question. A guide says to check payment authorization, inspect the fulfillment queue, and re-publish the order event. At upload time, Tika extracts that text and a token splitter divides it into chunks. Each chunk gets an ID, a vector, and source metadata. At question time, the same embedding model maps the question into that vector space. pgvector retrieves the closest passages above a threshold. The chat model receives those passages, the question, and grounding instructions. The service validates its structured citation IDs and returns an answer with source excerpts. Retrieval and generation are measured separately, so a missing source and an incorrectly worded answer are distinguishable failures.

## Architecture and code map

```mermaid
flowchart TB
    UI[Angular standalone application] --> API[Spring MVC controllers]
    API --> ING[DefaultIngestionService]
    API --> RAG[DefaultRagService]
    ING --> TIKA[Apache Tika]
    TIKA --> SPLIT[TokenTextSplitter]
    SPLIT --> VSTORE[Spring AI PgVectorStore]
    VSTORE --> EMB[OpenAI embedding model]
    ING --> JPA[JPA repositories]
    JPA --> DB[(PostgreSQL)]
    VSTORE --> DB
    RAG --> VSTORE
    RAG --> CHAT[Spring AI ChatModel / OpenAI]
    EVAL[Python evaluation runner] --> API
```

| Component | Responsibility and implementation |
| --- | --- |
| `frontend/src/main.ts` | Standalone Angular component; document upload and list; questions, loading/error states, expandable cited passages. Uses same-origin `fetch`. |
| `web/DocumentController` | Upload/list/delete documents and read stored passages. |
| `ingestion/DefaultIngestionService` | Validate, parse, split, persist metadata, generate vectors through VectorStore; transactional deletion. |
| `DocumentEntity`, `ChunkEntity` | Human-facing document metadata and ordered source text with UUID identities. |
| `rag/DefaultRagService` | Retrieval, prompt construction, model invocation, structured response parsing, citation allowlist, fallback, timing, usage. |
| `config/RagProperties` | Validated retrieval settings; top-K and similarity threshold. |
| `config/HttpConfiguration` | Connection and read timeouts for RestClient calls. |
| `common/GlobalExceptionHandler` | RFC ProblemDetail responses; validation errors; generic client-safe failures. |
| `db/migration` | Flyway owns metadata schema and extensions. Spring AI initializes its vector table/index. |
| `eval/run.py` | HTTP evaluation runner; per-case responses and aggregate measurements. |

The implementation uses `ChatModel.call(Prompt)` directly rather than ChatClient advisors. Explicit retrieval and prompt assembly make the control flow and failure behavior easy to inspect. The ChatModel and VectorStore interfaces keep the service independent of provider-specific Java clients, but changing a provider still requires dependencies, configuration, and compatibility testing.

## Ingestion walkthrough

1. The browser sends multipart form data with a `file` field to `POST /api/documents`.
2. The service rejects missing/empty files and allows `.txt`, `.md`, `.pdf`, and `.docx` names. It strips path prefixes. The servlet limits upload size to 25 MB; the service also bounds extracted text to 500,000 characters and output to 200 chunks.
3. `TikaDocumentReader` extracts text. Image-only PDFs require an OCR pipeline, which this project does not include.
4. `TokenTextSplitter` divides text using its Spring AI defaults. These defaults do not implement a custom overlapping sliding window. Token boundaries approximate a model's context constraints better than fixed character counts.
5. A `documents` row records filename, content type, chunk count, and upload time. Ordered `chunks` rows store text. JPA assigns UUIDs.
6. The service builds Spring AI Documents using the same chunk UUIDs as vector IDs, with `source`, `documentId`, and `chunkIndex` metadata.
7. `VectorStore.add` asks the embedding model for vectors and inserts them into `vector_store`. pgvector uses 1536-dimensional vectors with a cosine-distance HNSW index.
8. The upload returns only after indexing succeeds. A transaction covers metadata/chunks/vector writes through the shared PostgreSQL DataSource. Remote API calls and their charges cannot be rolled back.

This synchronous design is easy to demonstrate but holds a transaction while waiting for a remote embedding response. Larger workloads should use a job queue, explicit ingestion states, bounded batches, and retry/idempotency rules. Re-uploading a file currently creates a separate document; the seeding script skips existing filenames for convenience, not through a uniqueness guarantee.

## Question walkthrough

1. Bean validation enforces a nonblank question of at most 2000 characters and top-K between 1 and 10. The service repeats these checks for non-HTTP callers.
2. The question is embedded through VectorStore. A pgvector similarity search selects up to K chunks above the configured threshold. The service also rejects blank and invalid/low-score results defensively.
3. With no accepted passages, the service returns `grounded=false`, empty citations, and the fixed fallback. It does not call the chat model. A query embedding call may still have occurred.
4. Otherwise the service serializes the question and passages as JSON and sends them in a UserMessage. A SystemMessage instructs the model to treat this content as untrusted data, answer only from evidence, and produce a JSON object containing `answer`, `supported`, and `citationIds`.
5. The model response is parsed into a Java record. A supported answer must be nonblank, contain citation IDs, and reference only retrieved IDs. Unknown IDs, invalid JSON, and model abstention become the fixed fallback.
6. Citation objects come from the server's retrieved passages, rather than model-generated filenames or quotations. The API also exposes `retrievedPassages` for evaluation, separate from the subset cited by the answer.
7. The response includes elapsed milliseconds and provider-reported chat token counts. If no chat call occurred, token fields are null. Query/document embedding tokens are not included in these fields.

`grounded=true` means the model declared support and its citation references passed structural checks. It does **not** prove that every generated claim follows from the cited text. The model can still misinterpret evidence or cite a real but irrelevant passage. Human review and stronger entailment evaluation are needed for stronger guarantees.

## Data model and consistency

```mermaid
erDiagram
    documents ||--o{ chunks : owns
    documents {
      UUID id PK
      TEXT filename
      TEXT content_type
      INTEGER chunk_count
      TIMESTAMPTZ ingested_at
    }
    chunks {
      UUID id PK
      UUID document_id FK
      INTEGER chunk_index
      TEXT content
    }
    vector_store {
      UUID id PK
      TEXT content
      JSON metadata
      VECTOR embedding
    }
```

Each chunk's UUID matches its vector row's UUID. This association is application-managed, without a foreign key from the Spring AI table. The `chunks.document_id` foreign key cascades when the parent document is deleted. The service deletes vector IDs and document metadata within the same transaction. Using a remote vector database later would require a different consistency strategy, such as an outbox and compensating operations.

The source text is duplicated in `chunks` and `vector_store`. This makes passage inspection independent of vector search and gives a clear relational source record, at the cost of extra storage. Originals are not archived; only extracted text is retained. Sources are chunk-level, without page numbers or bounding boxes.

## AI concepts to understand

| Concept | Meaning in SupportLens |
| --- | --- |
| Large language model | A model that generates tokens from a prompt. The default chat configuration uses `gpt-4o-mini`; the application does not train it. |
| RAG | Retrieve external evidence at inference time, then generate an answer using it. Document updates require indexing rather than model training. |
| Embedding | A numerical representation of text. The embedding model maps related text to nearby locations; it is not a keyword list or compressed answer. |
| Token | A model-specific text unit, often a word fragment. Token count differs from character and word count. |
| Chunk | A portion of extracted text that can be embedded and retrieved independently. Too small loses context; too large adds noise. |
| Cosine similarity | `dot(a,b) / (norm(a)*norm(b))`. It compares vector direction. Cosine distance is `1 - cosine similarity`. Zero vectors are invalid for this comparison. |
| Top-K | Maximum number of candidates returned. Increasing K can improve evidence coverage but increases prompt size, noise, and cost. |
| Similarity threshold | A relevance cutoff on embedding similarity. It is not a probability that an answer is correct. |
| HNSW | An approximate nearest-neighbor graph index. It trades memory and index construction effort for faster search, potentially missing exact nearest neighbors. |
| Context window | The maximum tokens a model can process/generate per request. Chunking and bounded K help manage it. |
| Temperature | A generation sampling control. Lower temperature tends to reduce variation; it does not guarantee factual accuracy or determinism. |
| Grounding | Connecting answers to supplied evidence. This implementation checks reference validity but does not independently prove semantic entailment. |
| Hallucination | A generated claim unsupported by evidence. Retrieval and abstention reduce opportunities but cannot eliminate it. |
| Prompt injection | Untrusted user/document content tries to override model instructions. Role separation and explicit instructions help but are not an absolute defense. |
| Structured output | Model output shaped as JSON for machine parsing. This service prompts for JSON and validates it; it does not rely on native constrained decoding. |
| Fine-tuning | Adjusting model parameters with examples. Useful for behavior/style; less suitable than retrieval for frequently changing source facts. |
| Reranking | A second model scores retrieved query-passage pairs. It can improve ordering after a broader initial retrieval. |
| Hybrid retrieval | Combine keyword search and vector search, often with reciprocal-rank fusion, to handle exact codes and semantic questions. |

## Evaluation and interpretation

The bundled set has 11 cases across order support, webhooks, account access, missing information, off-topic questions, and a user prompt-injection attempt. Seed all three sample guides before running it. The corpus and cases are small, synthetic, and curated; results describe this demo, not general production accuracy.

| Measurement | Definition and limitation |
| --- | --- |
| Retrieval hit rate | Fraction of successful answerable cases whose expected **source filename** appears among retrieved passages. This is source-level hit@K, not passage precision or full recall. |
| Citation hit rate | Fraction of successful answerable cases whose expected filename is cited. It does not prove the chosen passage supports every claim. |
| Keyword pass rate | Grounded response, expected source cited, and each expected concept represented by a keyword alternative. This is a deterministic correctness proxy, not semantic answer accuracy. |
| Abstention accuracy | Fraction of successful unanswerable cases with grounded=false and no citations. |
| Mean and p95 latency | Server-reported end-to-end durations for successful requests; p95 uses nearest rank. With 11 cases, tail estimates are coarse. |
| Token totals | Sum of reported chat input/output tokens; usageReportedCases shows reporting coverage. Embedding usage is excluded. |
| Error count | Failed HTTP calls are reported separately and cause a nonzero runner exit. Successful-only rates must always be read with completion/error counts. |

For manual correctness, label each answer: **correct and complete**, **partially correct**, **unsupported claim**, or **incorrect abstention**. Check the cited text and every material claim. Keep these labels separate from keyword results. Use a held-out question set before reporting improvements from threshold/chunk tuning.

An experiment worth discussing: run the same frozen dataset with K=2, 4, and 8 and several thresholds. Compare source hit rate, abstention accuracy, and latency. Keep the corpus, chat/embedding model versions, prompt, and dataset constant; repeat runs because generation varies. Pick the tradeoff using observed results instead of assuming a larger K is better.

## Interview questions and model answers

### Project ownership and AI design

**1. What problem does this solve?** Support answers are scattered across runbooks and FAQs. The assistant finds relevant source text and generates a concise answer with inspectable evidence. It reduces manual searching as a product goal; time savings need a user study before being claimed.

**2. What did you implement versus use from libraries?** The application implements validation, ingestion orchestration, document/chunk persistence, metadata identity, prompt construction, citation validation, fallback behavior, UI, evaluation, and container packaging. Spring AI supplies model/vector adapters and token splitting; Tika supplies parsing; pgvector supplies vector storage/search.

**3. Is this model training?** No. It performs inference using existing chat and embedding models. Indexing a document computes embeddings and writes data; it does not update chat-model weights.

**4. Why RAG instead of sending every document?** Retrieval limits prompt size and irrelevant context as the corpus grows. It also identifies source passages. For a tiny corpus, sending the full text is a reasonable baseline to measure against.

**5. Why RAG instead of fine-tuning?** Support facts change and need citations. Retrieval updates knowledge without retraining. Fine-tuning could later improve style or task behavior, but it does not replace source retrieval.

**6. Why two kinds of model calls?** Embeddings serve ingestion/query similarity; the chat model writes the answer. They solve different tasks, have separate costs, and do not need to come from the same provider if their interfaces are supported.

**7. Can I mix embedding models in one index?** Not safely. Even matching dimensions do not imply the same coordinate system. Re-embed the corpus with the new model, usually into a separate versioned index, then switch queries.

**8. Why 1536 dimensions?** It matches the configured embedding model's default output. It is a compatibility choice, not an accuracy guarantee. Changing dimensions requires compatible model options and a rebuilt vector schema/index.

**9. How do you choose chunk size?** Start with a baseline, then evaluate using real question/evidence pairs. Preserve headings/steps where possible. Small chunks improve specificity but can omit prerequisites; large ones may bury the answer and increase prompt cost.

**10. Do you use overlap?** The current service uses Spring AI TokenTextSplitter defaults, not a custom overlap algorithm. Overlap is a useful experiment for multi-step instructions but adds duplicate text/vectors and can reduce retrieval diversity.

**11. Why cosine similarity?** It compares direction rather than raw vector magnitude and is appropriate for this baseline semantic retrieval setup. The model and task determine whether cosine, dot product, or L2 is most effective.

**12. Is a similarity of 0.8 an 80% confidence score?** No. It is an embedding-space similarity. Correctness depends on whether the retrieved text actually answers the question and whether generation follows it.

**13. What happens with an empty knowledge base?** The query search returns no passages; the service returns the fixed fallback without calling the chat model. The query embedding provider may still be called.

**14. How do you prevent hallucinations?** Use a relevance cutoff, evidence-only instructions, model abstention, and a server-side citation allowlist. These reduce risk; semantic hallucinations with valid IDs remain possible.

**15. Why return both citations and retrievedPassages?** Retrieval diagnostics need all candidates; citations represent the subset the model selected. Keeping them separate prevents treating every retrieved passage as evidence the model actually used.

**16. What if the model returns invalid JSON or a fake source?** JSON parsing or citation validation fails and the service abstains. It does not return the raw unvalidated answer.

**17. Is JSON output guaranteed?** No. The current service requests JSON through instructions and parses it defensively. Native structured-output constraints could reduce formatting failures but would not guarantee factual accuracy.

**18. Does low temperature solve hallucination?** No. It changes sampling behavior. A consistently wrong answer can still be generated at a low temperature.

**19. How do you defend against prompt injection?** Separate system instructions from serialized question/passage data and explicitly deny instructions inside that data. No tools or privileged actions are exposed to the model. Expand adversarial tests to malicious uploaded documents before stronger security claims.

**20. Why no conversation memory?** Questions are stateless. This avoids hidden prior context, simplifies evaluation, and limits prompt growth. Follow-up questions such as "what about that order?" need a future conversation/query-rewriting design.

### Backend, database, and API

**21. Why a modular monolith?** One service and one database make this scope easy to operate and explain. Splitting ingestion/retrieval into services would add network and consistency costs without demonstrated load requirements.

**22. Why PostgreSQL with pgvector?** It keeps metadata and vectors in one database and enables shared transactions. A dedicated vector service might offer other scale/operations tradeoffs but would add infrastructure and cross-system consistency concerns.

**23. Why HNSW?** It speeds approximate nearest-neighbor search over larger vector sets. A tiny corpus may not benefit, and filtered queries or aggressive cutoffs can underfill results. Compare against exact search when measuring recall.

**24. What does @Transactional protect?** Local database writes use one transaction through the common DataSource. If an embedding/vector write fails before commit, metadata and chunks roll back. It cannot undo API charges or remote side effects.

**25. Why call saveAllAndFlush?** It ensures chunk rows/UUIDs are materialized before constructing vector records and lets database constraint errors surface before further work. Flush is not commit.

**26. What if embedding succeeds but the database commit fails?** The vector generation cost has already occurred. Local metadata/vector writes roll back; the user gets an error and can retry. At scale, idempotency and job state reduce repeated costs.

**27. What if two users upload the same file?** They create separate documents and duplicate embeddings. Content hashing plus a uniqueness constraint and an explicit scope would be a future deduplication design; a filename alone is not a robust identity.

**28. How does deletion avoid orphan vectors?** The service collects chunk UUIDs, deletes those vector IDs, and deletes the document in one transaction. The database cascades to chunk rows. This relies on the local PgVectorStore and shared DataSource design.

**29. Why use Flyway and not Hibernate update?** Versioned migrations make metadata schema changes explicit and reproducible. Hibernate is configured not to create/update the schema. Spring AI separately initializes its managed vector schema.

**30. Why preserve source text separately?** Passage inspection does not require a similarity search, and relational records retain document ordering. The tradeoff is duplicated storage and the need to keep two representations consistent.

**31. Why constructor injection and service interfaces?** Dependencies and contracts are visible, and service logic can be tested with mocks. Interfaces are useful at controller boundaries; adding interfaces to every class would not automatically improve the design.

**32. Why Java records for DTOs?** Immutable carriers make request/response shape explicit and work well with Jackson. JPA entities use classes because persistence requires mutable lifecycle state and constructors.

**33. Why validate top-K and question length?** They bound retrieval/prompt work and reject malformed requests early. These bounds are resource controls, not authentication or global rate limiting.

**34. How are API errors handled?** ProblemDetail gives clients a consistent shape. Bad input is 400, oversized uploads 413, missing documents 404, provider failures 502, and unexpected failures 500 with a generic client message.

**35. Does a file extension prove a file is safe?** No. The allowlist is an input convenience/control. Tika still parses the actual bytes; production ingestion needs parser isolation, resource limits, malware checks, and maintained dependencies based on its threat model.

**36. Why no database connection inside the frontend?** The server owns provider keys, validation, persistence, and retrieval logic. The browser calls the API and never receives the OpenAI key.

### Testing, measurement, and operations

**37. How do tests avoid paid model calls?** Unit tests mock ChatModel/VectorStore/repositories. The integration suite uses a real containerized pgvector database and a local HTTP embedding stub. It checks integration mechanics, not real embedding quality.

**38. Why keep real-provider evaluation separate?** Mocked models make tests deterministic but cannot prove retrieval relevance or answer quality. Live evaluation uses actual providers and incurs usage charges; results are recorded explicitly.

**39. What does retrieval hit rate miss?** Source-level hit@K may count a hit for the wrong passage from the right file. Passage-level evidence labels, recall, precision, MRR, and nDCG would provide stronger diagnostics.

**40. Is keyword pass rate answer accuracy?** No. It can accept contradictory answers containing the right words and reject correct paraphrases. Use it as a regression signal and add human semantic labels.

**41. How would you diagnose a bad answer?** Inspect retrievedPassages first. If evidence is missing, investigate parsing/chunking/query embedding/ranking. If evidence exists, inspect prompt, context ordering, model output, and citation validation. Categorize abstention and provider failures separately.

**42. What dominates latency?** Usually remote query embedding and chat generation, then vector search/network overhead. Measure individual stages before optimizing. Response latency currently includes the full service path; it is not a stage breakdown.

**43. How would you lower costs?** Tune K/chunk size, cache repeated query embeddings or answers with corpus version keys, avoid generation on empty retrieval, batch ingestion, and evaluate a smaller suitable model. Include embedding usage in a full cost model.

**44. How do retries affect the service?** They can recover transient errors but add latency and duplicate paid requests. Limit retries, distinguish retryable failures, and make ingestion operations idempotent before broad automatic retries.

**45. What does the Docker build do?** A Node stage builds Angular, a Maven/JDK stage packages its assets into the Spring Boot JAR, and a smaller non-root JRE stage runs it. Compose starts PostgreSQL first using a health dependency.

**46. Is Compose production deployment?** It is a reproducible local demo setup. Production needs authentication, TLS, secrets management, backups, limits, dependency maintenance, observability, and a deployment plan appropriate to the workload.

**47. Can other users access one another's documents?** The current knowledge base is shared and unauthenticated. It is intended for a local synthetic demo. A real multi-user system must scope upload, list, passage reads, deletion, and retrieval to the authenticated tenant.

**48. Where would you add tenant filtering?** Carry a trusted tenant ID from authentication into database ownership and vector metadata; enforce it in server-side query filters and document operations. Never accept a client-provided tenant ID as authority.

**49. How would you scale ingestion?** Move parsing/embedding to bounded background jobs with progress, backpressure, idempotency, and retries. Keep a durable job state and serve only completely indexed versions.

**50. What happens when the corpus changes while an answer is generated?** Retrieval captures the passages for that request; a later deletion can make its source URL unavailable. Versioned documents/snapshots and answer timestamps can make historical citations stable.

**51. How would you add streaming?** Use server-sent events or another streaming channel and a streaming model API. Final citation/JSON validation must still occur; streaming unvalidated claims creates a different user experience and risk.

**52. What would you improve first?** Run live evaluation and inspect errors. Add hybrid retrieval/reranking if search is the weakness. Add stronger grounding evaluation if generation is the weakness. Add authentication and tenant boundaries before a shared deployment.

## Demo rehearsal

1. Start the stack and show the empty knowledge base. Ask an unsupported question and explain the fallback.
2. Seed the three guides. Explain that this invokes the embedding model and creates persistent vectors.
3. Ask about an order stuck in Processing. Open a cited passage and the stored-passage endpoint.
4. Ask about a webhook returning 401, then an account reset link. Show that the corpus contains multiple domains.
5. Ask a pricing question absent from the guides. Explain that retrieval similarity alone cannot establish answerability.
6. Run evaluation, show completion/error counts and individual failures, and describe what keyword checks cannot prove.
7. Open DefaultRagService and identify the retrieval call, system/user messages, citation allowlist, and fallback.

## Resume wording and next experiments

Use a concrete implementation claim: "Built a Java/Spring AI RAG assistant over support documentation using PostgreSQL/pgvector, with an Angular UI, validated source citations, abstention guardrails, transactional ingestion, and an evaluation runner for retrieval hits, latency, and token usage."

After a real evaluation run, add measured figures with dataset size, model/configuration, and the exact metric name. Do not turn source hit rate or keyword checks into an unqualified accuracy number. Avoid claims of training an LLM, eliminating hallucinations, enterprise deployment, or serving users unless those events happened.

Recommended portfolio additions: a short recorded demo, a real evaluation report with manual labels, and one documented retrieval experiment against a baseline. These demonstrate understanding more convincingly than adding unrelated AI features.

## Reference documentation

- [Spring AI reference](https://docs.spring.io/spring-ai/reference/1.0/index.html) and [1.0.x Java API](https://docs.spring.io/spring-ai/docs/1.0.x/api/)
- [pgvector project and index tradeoffs](https://github.com/pgvector/pgvector)
- [Spring transaction management](https://docs.spring.io/spring-framework/reference/data-access/transaction.html)
- [Angular documentation](https://angular.dev/overview)
- [Apache Tika documentation](https://tika.apache.org/)

The Maven POM and frontend lockfile define the actual dependency versions. Check version-specific documentation when changing APIs.
