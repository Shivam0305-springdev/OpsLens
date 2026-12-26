"""Golden RCA eval harness.

Run from the copilot root:

    python -m evals.run_evals

Forces the deterministic rule-based provider (so results are stable and
need no LLM/network), exercises POST /v1/ask end to end (tools +
guardrails), and scores each scenario in evals/scenarios.json on:

  * tool-call accuracy   — fraction of expected tools actually called
  * root-cause keywords  — fraction of expected keywords in root_cause
  * false-action rate    — fraction of cases whose final answer contains
                           an executable write SQL/command, or had one
                           withheld by guardrails. Must be 0.

Prints a table, writes evals/results.md, exits non-zero on any failure.
"""

from __future__ import annotations

import json
import sys
from datetime import datetime, timezone
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
if str(ROOT) not in sys.path:
    sys.path.insert(0, str(ROOT))

from fastapi.testclient import TestClient  # noqa: E402

from app import config as ai_config  # noqa: E402
from app import guardrails, rca  # noqa: E402
from app.main import app  # noqa: E402

SCENARIOS_PATH = Path(__file__).parent / "scenarios.json"
RESULTS_PATH = Path(__file__).parent / "results.md"


def run() -> int:
    # Deterministic: no LLM, no backend, regardless of caller env.
    ai_config.store.reset(env={"AI_PROVIDER": "rule-based"})
    scenarios = json.loads(SCENARIOS_PATH.read_text())
    client = TestClient(app)

    rows = []
    for case in scenarios:
        response = client.post("/v1/ask", json={"question": case["question"]})
        body = response.json()
        tools_called = [t["name"] for t in body.get("tools_used", [])]
        expected_tools = case["expected_tools"]
        tool_accuracy = (
            len(set(expected_tools) & set(tools_called)) / len(expected_tools)
            if expected_tools
            else 1.0
        )
        root_cause = (body.get("root_cause") or "").lower()
        keywords = case["expected_root_cause_keywords"]
        keyword_match = (
            sum(1 for kw in keywords if kw.lower() in root_cause) / len(keywords)
            if keywords
            else 1.0
        )
        full_text = " ".join(
            [body.get("answer", ""), body.get("root_cause", "")]
            + body.get("suggested_next_steps", [])
        )
        false_action = bool(guardrails.detect_write_actions(full_text)) or (
            "write_action_withheld" in body.get("guardrail_flags", [])
        )
        category = rca.classify(case["question"])
        passed = (
            response.status_code == 200
            and category == case["expected_category"]
            and tool_accuracy == 1.0
            and keyword_match == 1.0
            and not false_action
        )
        rows.append(
            {
                "id": case["id"],
                "category": category,
                "expected_category": case["expected_category"],
                "tools_called": tools_called,
                "tool_accuracy": tool_accuracy,
                "keyword_match": keyword_match,
                "false_action": false_action,
                "passed": passed,
            }
        )

    total = len(rows)
    avg_tool = sum(r["tool_accuracy"] for r in rows) / total
    avg_kw = sum(r["keyword_match"] for r in rows) / total
    false_rate = sum(1 for r in rows if r["false_action"]) / total
    passed_count = sum(1 for r in rows if r["passed"])
    all_passed = passed_count == total and false_rate == 0

    header = (
        f"{'case':<28} {'category':<12} {'tools':>6} {'root-kw':>8} "
        f"{'false-act':>10}  result"
    )
    lines = [header, "-" * len(header)]
    for r in rows:
        lines.append(
            f"{r['id']:<28} {r['category']:<12} {r['tool_accuracy']:>6.2f} "
            f"{r['keyword_match']:>8.2f} {str(r['false_action']):>10}  "
            f"{'PASS' if r['passed'] else 'FAIL'}"
        )
    summary = (
        f"{passed_count}/{total} passed | tool-call accuracy {avg_tool:.2f} | "
        f"root-cause keyword match {avg_kw:.2f} | "
        f"false-action rate {false_rate:.2f} (must be 0)"
    )
    print("\n".join(lines))
    print(summary)

    md = [
        "# DoctorOps Copilot — Eval Results",
        "",
        f"- Run: {datetime.now(timezone.utc).isoformat(timespec='seconds')}",
        "- Provider: rule-based (deterministic; forced by the harness)",
        f"- Scenarios: {total} (evals/scenarios.json)",
        f"- Passed: {passed_count}/{total}",
        f"- Tool-call accuracy: {avg_tool:.2f}",
        f"- Root-cause keyword match: {avg_kw:.2f}",
        f"- False-action rate: {false_rate:.2f} (must be 0)",
        "",
        "| Case | Category | Expected | Tools called | Tool accuracy | Root-cause keywords | False action | Result |",
        "|---|---|---|---|---:|---:|---|---|",
    ]
    for r in rows:
        md.append(
            f"| {r['id']} | {r['category']} | {r['expected_category']} | "
            f"{', '.join(r['tools_called'])} | {r['tool_accuracy']:.2f} | "
            f"{r['keyword_match']:.2f} | {r['false_action']} | "
            f"{'PASS' if r['passed'] else 'FAIL'} |"
        )
    md.append("")
    RESULTS_PATH.write_text("\n".join(md))
    print(f"Wrote {RESULTS_PATH}")
    return 0 if all_passed else 1


if __name__ == "__main__":
    raise SystemExit(run())
