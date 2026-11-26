# SupportLens verification

Verification is split into deterministic engineering checks and live model-quality evaluation.

| Check | Local result |
| --- | --- |
| Java production/test compilation | Passed with Java 21 release target using installed JDK 25 |
| Offline JUnit/Mockito/MockMvc tests | 18 passed; no failures or errors |
| Maven application packaging | Passed |
| Python evaluation-logic tests | 2 passed |
| Testcontainers PostgreSQL/pgvector integration | 3 discovered and skipped; Docker unavailable locally |
| Browser interaction and visual QA | Browser access host unavailable; not completed |
| Angular 20 production build | Passed with Node 22.16.0; initial bundle 223.92 kB, estimated transfer 65.05 kB |
| Full Docker image/Compose runtime | Requires Docker; not executed locally |
| Real OpenAI ingestion and Q&A | Requires configured provider key; not executed locally |
| Live 11-case evaluation | Not run; no generated quality/latency figures bundled |

The local machine has JDK 25 rather than JDK 21; Mockito tests used `-Dnet.bytebuddy.experimental=true` for that runtime. CI and Docker explicitly use JDK 21. Project-local Maven/Node downloads and dependency caches live under ignored `.tools/`; they are implementation tooling, not project dependencies or distributable artifacts.

## Reproduce

```bash
mvn verify
cd frontend
npm ci
npm run build
cd ..
python -m unittest discover -s eval -p 'test_*.py'
docker compose config --quiet
docker compose up --build -d
python eval/seed.py
python eval/run.py --output eval/results.json
```

Inspect skipped tests as well as the Maven exit status. A Docker-enabled environment is needed for the integration suite. The local HTTP embedding stub tests persistence/search mechanics with a deterministic vector, so it cannot measure semantic retrieval quality. Live evaluation uses actual configured embeddings and chat models.

The CI workflow performs offline/unit/container checks, an Angular build, Python metric checks, Compose syntax validation, and a Docker build. Adding the workflow is not evidence that a hosted CI run has completed.
