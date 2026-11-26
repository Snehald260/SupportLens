"""Run against a running app with all sample-docs/*.md ingested. Standard library only."""
import argparse
import json
import math
import statistics
import sys
import urllib.request
from datetime import datetime, timezone
from pathlib import Path


def assess(case, result):
    expected = case["source"]
    retrieved = {p["source"] for p in result.get("retrievedPassages", [])}
    cited = {p["source"] for p in result.get("citations", [])}
    answer = result.get("answer", "").lower()
    supported = result.get("grounded", False)
    return {
        "retrievalHit": expected in retrieved if expected else None,
        "citationHit": expected in cited if expected else None,
        "keywordPass": (supported and expected in cited and all(
            any(term.lower() in answer for term in alternatives)
            for alternatives in case["keywords"])) if expected else None,
        "correctAbstention": (not supported and not result.get("citations")) if not expected else None,
    }


def mean(values):
    values = [v for v in values if v is not None]
    return statistics.mean(values) if values else None


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--url", default="http://localhost:8080")
    parser.add_argument("--output", default="eval/results.json")
    parser.add_argument("--top-k", type=int, default=4, choices=range(1, 11))
    args = parser.parse_args()
    cases = json.loads(Path(__file__).with_name("cases.json").read_text(encoding="utf-8"))
    rows = []
    for case in cases:
        request = urllib.request.Request(args.url.rstrip("/") + "/api/chat",
            data=json.dumps({"question": case["question"], "topK": args.top_k}).encode(),
            headers={"Content-Type": "application/json"})
        try:
            with urllib.request.urlopen(request, timeout=120) as response:
                result = json.load(response)
            rows.append({"id": case["id"], "question": case["question"], **assess(case, result), "response": result})
        except Exception as error:
            rows.append({"id": case["id"], "error": str(error)})
    successful = [r for r in rows if "response" in r]
    latencies = sorted(r["response"]["latencyMs"] for r in successful)
    report = {"timestamp": datetime.now(timezone.utc).isoformat(), "topK": args.top_k,
        "total": len(rows), "completed": len(successful), "errors": len(rows) - len(successful),
        "retrievalHitRate": mean(r.get("retrievalHit") for r in successful),
        "citationHitRate": mean(r.get("citationHit") for r in successful),
        "keywordPassRate": mean(r.get("keywordPass") for r in successful),
        "abstentionAccuracy": mean(r.get("correctAbstention") for r in successful),
        "latencyMeanMs": mean(latencies),
        "latencyP95Ms": latencies[math.ceil(.95 * len(latencies)) - 1] if latencies else None,
        "inputTokens": sum(r["response"].get("inputTokens") or 0 for r in successful),
        "outputTokens": sum(r["response"].get("outputTokens") or 0 for r in successful),
        "usageReportedCases": sum(r["response"].get("inputTokens") is not None for r in successful),
        "cases": rows}
    output = Path(args.output)
    output.parent.mkdir(parents=True, exist_ok=True)
    output.write_text(json.dumps(report, indent=2), encoding="utf-8")
    print(json.dumps({k: v for k, v in report.items() if k != "cases"}, indent=2))
    return 1 if report["errors"] else 0


if __name__ == "__main__":
    sys.exit(main())
