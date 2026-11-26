# SupportLens evaluation

Start the app with a real provider key, then run from the repository root with Python 3.10+:

```bash
python eval/seed.py
python eval/run.py --output eval/results.json
python eval/run.py --top-k 2 --output eval/results-k2.json
```

The seed script uploads the three synthetic guides and skips filenames already listed. If you change a guide, delete its old document first and reseed. Each request may incur embedding/chat usage. The runner never uploads data automatically.

`cases.json` contains eight answerable and three unanswerable/adversarial cases. `run.py` writes aggregate metrics and every raw answer, retrieved passage, and citation to the output file. Outputs are ignored by Git by default; curate and remove any sensitive data before sharing an actual report.

Metrics include source-level retrieval hit@K, source-level citation hits, keyword pass rate, abstention accuracy, mean/p95 server latency, and reported chat token totals. These are a small-corpus diagnostic, not a general answer-accuracy benchmark. Keyword matching is especially limited: it does not detect contradictions or reliably accept paraphrases. Manually review each material claim against cited text.

HTTP failures are recorded with their case IDs, increase `errors`, and produce exit code 1. Quality rates cover successful calls only, so report `completed`, `total`, and `errors` with any rate. Null means no applicable successful cases. Token totals exclude embeddings and missing usage; `usageReportedCases` gives coverage.

No live results are bundled or invented. Compare runs with the same corpus, models, prompt, and configuration. Record similarity threshold/model versions next to the output when sharing results; the runner records top-K and UTC run time.

Offline checks for the metric logic:

```bash
python -m unittest discover -s eval -p 'test_*.py'
```
