# Sample documents

Drop the documents you want SupportLens to answer from into this folder
(PDF, Markdown, or plain text).

Use **synthetic or public** documentation only — never confidential or
employer-owned material. The included `order-troubleshooting.md` is a small,
made-up support guide you can use to test the ingestion and chat pipeline while
the application is running. `webhook-recovery.md` and `account-access.md` provide
two additional support domains for evaluation.

With the app running and a provider key configured, upload a file with:

```bash
curl -F "file=@sample-docs/order-troubleshooting.md" http://localhost:8080/api/documents
```

To upload all three bundled guides from the repository root, use
`python eval/seed.py`. Putting a file in this directory alone does not ingest it.
