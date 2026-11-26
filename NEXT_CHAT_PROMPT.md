# SupportLens maintenance context

SupportLens now implements the original phases 0-7: ingestion, embeddings, retrieval/generation, guardrails, evaluation, Angular, and container packaging. The old phase-by-phase continuation prompt is obsolete.

Read `README.md`, `docs/ARCHITECTURE_AND_INTERVIEW_GUIDE.md`, and `docs/VERIFICATION.md` before changing it. Keep Java 21 / Spring Boot / Spring AI compatibility in mind and verify against the dependency versions in the POM and frontend lockfile.

Run `mvn test`, `mvn verify` with Docker available, the Angular production build, and the Python evaluation checks as appropriate. Skipped container tests do not establish database correctness. Live evaluation requires a configured OpenAI key and uses paid provider calls.

Preserve synthetic data, source identity, citation validation, and fallback behavior. Do not invent accuracy, cost, or performance figures. Prioritize measured retrieval improvements, then authentication/tenant boundaries before any shared deployment.
