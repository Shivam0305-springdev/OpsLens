"""Deterministic rule-based root-cause engine.

Used when the AI provider is rule-based/unreachable (mode=demo), and as
the fallback / tool-selection layer when an LLM synthesises the answer.
Keyword scoring picks a primary category; correlated tools are always
run so e.g. a queue question also checks the consumer pod.
"""

from __future__ import annotations

from typing import Any, Optional

from app.redaction import redact_obj, redact_text
from app import guardrails

CATEGORIES = ("queue", "slow_query", "pod", "rds", "build", "general")

_KEYWORDS: dict[str, tuple[str, ...]] = {
    "queue": (
        "queue", "backing up", "backlog", "dead letter", "dlq", "consumer",
        "messages piling", "retry queue", "orders.retry", "kafka lag",
        "consumer lag", "not draining",
    ),
    "slow_query": (
        "slow query", "slow queries", "query is slow", "query slow",
        "slow", "seq scan",
        "sequential scan", "missing index", "index", "explain",
        "full table scan", "query latency", "p95", "orders table",
    ),
    "pod": (
        "pod", "oomkilled", "oom", "crashloop", "crash loop", "eks",
        "kubernetes", "k8s", "restart", "restarting", "deployment",
        "payments-api", "memory limit", "container",
    ),
    "rds": (
        "rds", "database cpu", "db cpu", "connections", "freeable memory",
        "read latency", "postgres", "postgresql", "instance",
    ),
    "build": (
        "jenkins", "build", "pipeline", "ci ", "deploy failed",
        "deployment failed", "failed stage",
    ),
}

# Tie-break order: the most specific / upstream signal wins.
_PRIORITY = ("queue", "pod", "slow_query", "build", "rds")

# Tools run per category (primary first, then correlated checks).
_TOOLS_FOR: dict[str, tuple[str, ...]] = {
    "queue": ("queue_describe", "eks_pod_status", "jenkins_builds"),
    "slow_query": ("sql_explain", "rds_metrics"),
    "pod": ("eks_pod_status", "queue_describe", "jenkins_builds"),
    "rds": ("rds_metrics", "sql_explain"),
    "build": ("jenkins_builds", "eks_pod_status"),
    "general": (
        "queue_describe", "eks_pod_status", "sql_explain",
        "rds_metrics", "jenkins_builds",
    ),
}


def classify(question: str, context_text: str = "") -> str:
    """Pick the primary incident category by keyword score."""
    haystack = f" {question} {context_text} ".lower()
    scores: dict[str, int] = {}
    for category, keywords in _KEYWORDS.items():
        score = 0
        for keyword in keywords:
            if keyword in haystack:
                # Longer, more specific phrases weigh more.
                score += 2 if " " in keyword.strip() else 1
        if score:
            scores[category] = score
    if not scores:
        return "general"
    best = max(scores.values())
    for category in _PRIORITY:
        if scores.get(category) == best:
            return category
    return "general"  # pragma: no cover - unreachable


def run_tools(
    category: str, connection_id: Optional[str] = None
) -> dict[str, dict[str, Any]]:
    """Invoke the tools for a category; return {tool_name: payload}."""
    results: dict[str, dict[str, Any]] = {}
    for name in _TOOLS_FOR[category]:
        payload = guardrails.call_allowed_tool(
            name, {"connection_id": connection_id}
        )
        results[name] = redact_obj(payload)
    return results


def summarise_tool(name: str, payload: dict[str, Any]) -> str:
    """One-line, metadata-only summary of a tool result."""
    p = payload
    if name == "sql_explain":
        return (
            f"{p.get('table')}: {p.get('scan_type')} scan, "
            f"~{p.get('estimated_rows')} est. rows, "
            f"p95 {p.get('p95_latency_ms')}ms, "
            f"missing index suspected={p.get('missing_index_suspected')}"
        )
    if name == "queue_describe":
        return (
            f"{p.get('queue')}: depth {p.get('depth')}, "
            f"oldest {p.get('oldest_message_age_seconds')}s, "
            f"consumers {p.get('active_consumers')}/{p.get('expected_consumers')}, "
            f"consume rate {p.get('consume_rate_per_min')}/min"
        )
    if name == "eks_pod_status":
        return (
            f"{p.get('namespace')}/{p.get('deployment')}: "
            f"{p.get('ready_replicas')}/{p.get('desired_replicas')} ready, "
            f"{p.get('pod_status')}, last termination "
            f"{p.get('last_termination_reason')}, "
            f"restarts {p.get('restart_count')}, "
            f"memory limit {p.get('memory_limit')}"
        )
    if name == "rds_metrics":
        return (
            f"{p.get('instance')}: CPU {p.get('cpu_percent')}%, "
            f"connections {p.get('connections')}/{p.get('max_connections')}, "
            f"slow queries/hr {p.get('slow_queries_last_hour')} "
            f"(top table {p.get('top_slow_query_table')})"
        )
    if name == "jenkins_builds":
        latest = p.get("latest_build") or {}
        last_ok = p.get("last_successful_build") or {}
        return (
            f"{p.get('job')}: latest #{latest.get('number')} "
            f"{latest.get('result')}"
            + (f" at {latest.get('failed_stage')}" if latest.get("failed_stage") else "")
            + f"; last success #{last_ok.get('number')} "
            f"deployed {last_ok.get('deployed_image_tag')}"
        )
    return redact_text(str(p))[:200]


# --------------------------------------------------------------------------
# Answer templates, driven by tool payload values
# --------------------------------------------------------------------------

def _answer_queue(t: dict[str, dict[str, Any]]) -> tuple[str, str, list[str]]:
    q, pod = t["queue_describe"], t["eks_pod_status"]
    answer = (
        f"The {q.get('queue')} queue is backing up: depth is {q.get('depth')} "
        f"({q.get('depth_trend_last_hour')} in the last hour), the oldest "
        f"message is {q.get('oldest_message_age_seconds')}s old, and nothing "
        f"is being consumed ({q.get('consume_rate_per_min')}/min vs "
        f"{q.get('publish_rate_per_min')}/min published). "
        f"Active consumers are {q.get('active_consumers')} of "
        f"{q.get('expected_consumers')} expected because the consumer "
        f"service {q.get('consumer_service')} has "
        f"{pod.get('ready_replicas')}/{pod.get('desired_replicas')} ready "
        f"replicas — its pods are {pod.get('pod_status')} after being "
        f"{pod.get('last_termination_reason')} "
        f"({pod.get('restart_count')} restarts, memory limit "
        f"{pod.get('memory_limit')})."
    )
    root_cause = (
        f"{q.get('consumer_service')} pods are OOMKilled against their "
        f"{pod.get('memory_limit')} memory limit, so no consumer is draining "
        f"{q.get('queue')} while producers keep publishing."
    )
    steps = [
        f"Fix the consumer first: check {pod.get('deployment')} heap/memory "
        f"profile and consider raising the {pod.get('memory_limit')} limit "
        f"or reverting the recent batch-size increase before scaling out.",
        f"Once at least one replica is Ready, watch {q.get('queue')} depth "
        f"and oldest-message age fall; temporarily scale consumers up to "
        f"clear the {q.get('depth')}-message backlog faster.",
        f"Do not purge the queue. Check {q.get('dead_letter_queue')} "
        f"({q.get('dlq_depth')} messages) separately for poison messages.",
        "Add alerts on queue depth, oldest-message age, and zero active consumers.",
    ]
    return answer, root_cause, steps


def _answer_slow_query(t: dict[str, dict[str, Any]]) -> tuple[str, str, list[str]]:
    s, rds = t["sql_explain"], t["rds_metrics"]
    answer = (
        f"The slow query on {s.get('table')} is doing a {s.get('scan_type')} "
        f"scan over ~{s.get('estimated_rows')} estimated rows "
        f"({s.get('plan_summary')}), with p95 latency "
        f"{s.get('p95_latency_ms')}ms across {s.get('calls_last_hour')} "
        f"calls in the last hour. The only index present is "
        f"{', '.join(s.get('indexes_present') or [])}, so the "
        f"customer_id/created_at filter cannot use an index. This is also "
        f"driving RDS load: CPU {rds.get('cpu_percent')}%, "
        f"{rds.get('slow_queries_last_hour')} slow queries in the last hour, "
        f"top table {rds.get('top_slow_query_table')}."
    )
    root_cause = (
        f"Missing composite index on {s.get('table')} (customer_id, "
        f"created_at): every call sequentially scans the whole table."
    )
    steps = [
        f"Add the missing index without locking writes: a "
        f"{s.get('suggested_index')}, after change approval.",
        "Verify with EXPLAIN (ANALYZE, BUFFERS) on a staging/restored copy "
        "that the plan switches to an index scan before/after rollout.",
        "Watch RDS CPU, read latency, and the query p95 after the index "
        "build completes; expect the sequential-scan cost to disappear.",
        "Audit other high-call query fingerprints on this table for "
        "similar unindexed filters.",
    ]
    return answer, root_cause, steps


def _answer_pod(t: dict[str, dict[str, Any]]) -> tuple[str, str, list[str]]:
    pod, q, j = t["eks_pod_status"], t["queue_describe"], t["jenkins_builds"]
    last_ok = j.get("last_successful_build") or {}
    answer = (
        f"{pod.get('namespace')}/{pod.get('deployment')} has "
        f"{pod.get('ready_replicas')}/{pod.get('desired_replicas')} ready "
        f"replicas. Pods are {pod.get('pod_status')} with "
        f"{pod.get('restart_count')} restarts; the last termination reason "
        f"is {pod.get('last_termination_reason')} at "
        f"{pod.get('memory_usage_at_oom')} against a "
        f"{pod.get('memory_limit')} limit. Recent change: "
        f"{pod.get('recent_change')} (image {pod.get('image_tag')}, "
        f"deployed by Jenkins build #{last_ok.get('number')}). Knock-on "
        f"effect: {q.get('queue')} depth is {q.get('depth')} with "
        f"{q.get('active_consumers')} active consumers."
    )
    root_cause = (
        f"Memory pressure after the last deploy ({pod.get('recent_change')}) "
        f"pushes {pod.get('deployment')} over its {pod.get('memory_limit')} "
        f"limit, so the kernel OOM-kills it and it crash-loops."
    )
    steps = [
        "Confirm with `kubectl describe pod` (OOMKilled, exit code 137) "
        "and memory working-set metrics around each restart.",
        f"Short term: raise the memory limit above {pod.get('memory_limit')} "
        "or roll back the batch-size change; then watch restart count stay flat.",
        "Long term: profile heap growth per batch, set JVM/container memory "
        "flags to respect the limit, and load-test the larger batch size.",
        f"After replicas are Ready, verify {q.get('queue')} starts draining "
        "and oldest-message age drops.",
    ]
    return answer, root_cause, steps


def _answer_rds(t: dict[str, dict[str, Any]]) -> tuple[str, str, list[str]]:
    rds, s = t["rds_metrics"], t["sql_explain"]
    answer = (
        f"RDS instance {rds.get('instance')} ({rds.get('engine')}) is under "
        f"pressure: CPU {rds.get('cpu_percent')}%, connections "
        f"{rds.get('connections')}/{rds.get('max_connections')}, freeable "
        f"memory {rds.get('freeable_memory_mb')}MB, read latency "
        f"{rds.get('read_latency_ms')}ms. There were "
        f"{rds.get('slow_queries_last_hour')} slow queries in the last hour "
        f"and the top table is {rds.get('top_slow_query_table')}, whose "
        f"slowest pattern does a {s.get('scan_type')} scan over "
        f"~{s.get('estimated_rows')} rows (p95 {s.get('p95_latency_ms')}ms)."
    )
    root_cause = (
        f"Unindexed sequential scans on {s.get('table')} are saturating "
        f"RDS CPU and holding connections open, rather than the instance "
        f"being undersized for normal load."
    )
    steps = [
        f"Fix the query first by adding a {s.get('suggested_index')}.",
        "Check Performance Insights / pg_stat_statements for the next "
        "slowest fingerprints once this one is indexed.",
        f"Review connection pooling: {rds.get('connections')} of "
        f"{rds.get('max_connections')} connections in use leaves little "
        "headroom during incidents.",
        "Only consider scaling the instance class if CPU stays high after "
        "the index is in place.",
    ]
    return answer, root_cause, steps


def _answer_build(t: dict[str, dict[str, Any]]) -> tuple[str, str, list[str]]:
    j, pod = t["jenkins_builds"], t["eks_pod_status"]
    latest = j.get("latest_build") or {}
    last_ok = j.get("last_successful_build") or {}
    counts = j.get("builds_last_24h") or {}
    answer = (
        f"The latest {j.get('job')} build #{latest.get('number')} "
        f"{str(latest.get('result')).lower()} at the "
        f"{latest.get('failed_stage')} stage ({latest.get('age')}). The "
        f"last successful build #{last_ok.get('number')} "
        f"({last_ok.get('age')}) deployed {last_ok.get('deployed_image_tag')} "
        f"with this change: {last_ok.get('notable_change')}. That deployed "
        f"version is currently unhealthy in EKS: "
        f"{pod.get('ready_replicas')}/{pod.get('desired_replicas')} ready, "
        f"{pod.get('pod_status')}, last termination "
        f"{pod.get('last_termination_reason')}. Builds in the last 24h: "
        f"{counts.get('success')} succeeded, {counts.get('failure')} failed."
    )
    root_cause = (
        f"Build #{latest.get('number')} is blocked at "
        f"{latest.get('failed_stage')}, while the currently deployed build "
        f"#{last_ok.get('number')} introduced a change that OOM-kills "
        f"{pod.get('deployment')} — so the fix cannot ship until the "
        f"pipeline is green."
    )
    steps = [
        f"Open build #{latest.get('number')} and inspect the "
        f"{latest.get('failed_stage')} stage logs/test report first.",
        "Decide whether the failure is a real regression from the "
        "batch-size change or a flaky test; do not just re-run blindly.",
        f"If production impact is urgent, roll back "
        f"{pod.get('deployment')} to the previous image or raise its "
        f"{pod.get('memory_limit')} memory limit while the build is fixed.",
        "Add a memory/load smoke test to the pipeline for consumer "
        "batch-size changes.",
    ]
    return answer, root_cause, steps


def _answer_general(t: dict[str, dict[str, Any]]) -> tuple[str, str, list[str]]:
    q, pod, s = t["queue_describe"], t["eks_pod_status"], t["sql_explain"]
    rds, j = t["rds_metrics"], t["jenkins_builds"]
    latest = j.get("latest_build") or {}
    answer = (
        f"Current picture: {q.get('queue')} depth is {q.get('depth')} with "
        f"{q.get('active_consumers')} active consumers because "
        f"{pod.get('deployment')} is {pod.get('pod_status')} "
        f"({pod.get('last_termination_reason')}, "
        f"{pod.get('ready_replicas')}/{pod.get('desired_replicas')} ready). "
        f"Separately, the slowest {s.get('table')} query does a "
        f"{s.get('scan_type')} scan (p95 {s.get('p95_latency_ms')}ms), "
        f"keeping RDS CPU at {rds.get('cpu_percent')}%. Latest Jenkins "
        f"build #{latest.get('number')} {str(latest.get('result')).lower()} "
        f"at {latest.get('failed_stage')}. Ask about the queue, the slow "
        f"query, the pod, RDS, or the build for a focused diagnosis."
    )
    root_cause = (
        f"Two correlated issues: {pod.get('deployment')} OOMKilled after "
        f"the last deploy (queue backlog), and a missing index on "
        f"{s.get('table')} (slow queries, RDS pressure)."
    )
    steps = [
        f"Restore {pod.get('deployment')} consumers (memory limit / "
        f"rollback) so {q.get('queue')} drains.",
        f"Add the missing index: a {s.get('suggested_index')}.",
        f"Fix Jenkins build #{latest.get('number')} "
        f"({latest.get('failed_stage')}) so a corrected version can ship.",
    ]
    return answer, root_cause, steps


_BUILDERS = {
    "queue": _answer_queue,
    "slow_query": _answer_slow_query,
    "pod": _answer_pod,
    "rds": _answer_rds,
    "build": _answer_build,
    "general": _answer_general,
}


def diagnose(
    question: str,
    connection_id: Optional[str] = None,
    context_text: str = "",
) -> dict[str, Any]:
    """Run the rule engine end to end. Returns answer/root_cause/steps,
    tools_used summaries, the category, and raw (redacted) tool payloads
    for optional LLM synthesis."""
    category = classify(question, context_text)
    tool_results = run_tools(category, connection_id)
    answer, root_cause, steps = _BUILDERS[category](tool_results)
    return {
        "category": category,
        "answer": redact_text(answer),
        "root_cause": redact_text(root_cause),
        "suggested_next_steps": [redact_text(s) for s in steps],
        "tools_used": [
            {"name": name, "summary": redact_text(summarise_tool(name, payload))}
            for name, payload in tool_results.items()
        ],
        "tool_results": tool_results,
    }


# Keep tool-name validation honest if _TOOLS_FOR is ever edited badly.
assert all(name in guardrails.ALLOWED_TOOLS for names in _TOOLS_FOR.values() for name in names)
assert set(_BUILDERS) == set(CATEGORIES)
