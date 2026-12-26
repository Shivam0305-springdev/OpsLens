"""Metadata-only diagnostic tools (LangChain ``@tool``).

Each tool returns *metadata only* — plans, depths, statuses, aggregates.
Never row data, message bodies, or credentials.

Data source:
  1. If ``DOCTOROPS_BACKEND_URL`` is set, try
     ``GET {DOCTOROPS_BACKEND_URL}/api/v1/copilot/tools/{tool_name}``
     (``?connection_id=...`` when supplied) with a short timeout.
     A JSON object response is redacted and merged over the demo payload.
  2. On any error / timeout / non-200 / unset env var, fall back to the
     seeded demo data below, which tells one correlated incident story:

     * ``orders`` table is missing an index -> sequential scans, slow query
     * ``payments-api`` pod is OOMKilled (512Mi limit) -> consumers down
     * ``orders.retry`` queue is backing up because its consumer is down
     * RDS CPU / connections are elevated by the unindexed queries
     * The last successful Jenkins deploy raised the consumer batch size,
       which pushed payments-api over its memory limit
"""

from __future__ import annotations

import copy
import os
from typing import Any, Optional
from urllib.parse import urlparse

import httpx
from langchain_core.tools import tool

from app.redaction import redact_obj

# --------------------------------------------------------------------------
# Seeded demo data (metadata only)
# --------------------------------------------------------------------------

_DEMO: dict[str, dict[str, Any]] = {
    "sql_explain": {
        "source": "demo",
        "table": "orders",
        "estimated_rows": 2_400_000,
        "query_fingerprint": "SELECT ... FROM orders WHERE customer_id = ? AND created_at >= ? ORDER BY created_at DESC",
        "plan_summary": "Seq Scan on orders (cost=0.00..58412.33 rows=1842 width=128)",
        "scan_type": "sequential",
        "indexes_present": ["orders_pkey (id)"],
        "missing_index_suspected": True,
        "suggested_index": "composite index idx_orders_customer_created on orders (customer_id, created_at DESC), built concurrently",
        "p95_latency_ms": 3840,
        "calls_last_hour": 12_480,
        "rows_removed_by_filter_estimate": 2_398_158,
    },
    "queue_describe": {
        "source": "demo",
        "queue": "orders.retry",
        "depth": 18_432,
        "depth_trend_last_hour": "+6,210",
        "oldest_message_age_seconds": 2_520,
        "publish_rate_per_min": 96,
        "consume_rate_per_min": 0,
        "active_consumers": 0,
        "expected_consumers": 3,
        "consumer_service": "payments-api",
        "dead_letter_queue": "orders.retry.dlq",
        "dlq_depth": 37,
    },
    "eks_pod_status": {
        "source": "demo",
        "namespace": "prod",
        "deployment": "payments-api",
        "desired_replicas": 3,
        "ready_replicas": 0,
        "pod_status": "CrashLoopBackOff",
        "last_termination_reason": "OOMKilled",
        "restart_count": 7,
        "memory_limit": "512Mi",
        "memory_usage_at_oom": "498Mi",
        "cpu_request": "250m",
        "image_tag": "payments-api:1.42.0",
        "recent_change": "Consumer batch size raised 50 -> 500 in the last deploy",
    },
    "rds_metrics": {
        "source": "demo",
        "instance": "doctorops-prod-orders",
        "engine": "PostgreSQL 15",
        "cpu_percent": 78,
        "connections": 142,
        "max_connections": 200,
        "freeable_memory_mb": 412,
        "read_latency_ms": 18.6,
        "write_latency_ms": 4.2,
        "slow_queries_last_hour": 3_912,
        "top_slow_query_table": "orders",
        "storage_free_percent": 34,
    },
    "jenkins_builds": {
        "source": "demo",
        "job": "payments-api",
        "latest_build": {
            "number": 482,
            "result": "FAILURE",
            "failed_stage": "unit-tests",
            "age": "38m ago",
        },
        "last_successful_build": {
            "number": 481,
            "result": "SUCCESS",
            "age": "2h 05m ago",
            "deployed_image_tag": "payments-api:1.42.0",
            "notable_change": "Raised orders.retry consumer batch size 50 -> 500",
        },
        "builds_last_24h": {"success": 9, "failure": 3},
    },
}


# --------------------------------------------------------------------------
# Optional backend fetch (fallback: demo)
# --------------------------------------------------------------------------

def _fetch_backend(tool_name: str, connection_id: Optional[str]) -> Optional[dict[str, Any]]:
    base = (os.getenv("DOCTOROPS_BACKEND_URL") or os.getenv("OPSLENS_BACKEND_URL", "")).strip().rstrip("/")  # OPSLENS_ = legacy alias
    if not base or urlparse(base).scheme not in {"http", "https"}:
        return None
    try:
        timeout = float(os.getenv("DOCTOROPS_BACKEND_TIMEOUT_SECONDS") or os.getenv("OPSLENS_BACKEND_TIMEOUT_SECONDS", "2"))
    except ValueError:
        timeout = 2.0
    params = {"connection_id": connection_id} if connection_id else {}
    try:
        response = httpx.get(
            f"{base}/api/v1/copilot/tools/{tool_name}",
            params=params,
            timeout=timeout,
            headers={"Accept": "application/json"},
        )
        response.raise_for_status()
        payload = response.json()
    except Exception:
        return None  # any backend problem -> demo fallback, never fail the ask
    if not isinstance(payload, dict):
        return None
    if isinstance(payload.get("data"), dict):
        payload = payload["data"]
    return redact_obj(payload)


def _payload(tool_name: str, connection_id: Optional[str], **overrides: Any) -> dict[str, Any]:
    demo = copy.deepcopy(_DEMO[tool_name])
    demo.update({k: v for k, v in overrides.items() if v is not None})
    backend = _fetch_backend(tool_name, connection_id)
    if backend:
        demo.update(backend)
        demo["source"] = "backend"
    return redact_obj(demo)


# --------------------------------------------------------------------------
# Tools
# --------------------------------------------------------------------------

@tool
def sql_explain(table: str = "orders", connection_id: Optional[str] = None) -> dict:
    """Explain-plan metadata for a table's slowest query pattern.

    Returns scan type, indexes present, estimated rows and latency
    aggregates only — never row data.
    """
    return _payload("sql_explain", connection_id, table=table)


@tool
def queue_describe(queue_name: str = "orders.retry", connection_id: Optional[str] = None) -> dict:
    """Queue metadata: depth, oldest-message age, publish/consume rates,
    and consumer counts. Never message bodies."""
    return _payload("queue_describe", connection_id, queue=queue_name)


@tool
def eks_pod_status(
    namespace: str = "prod",
    deployment: str = "payments-api",
    connection_id: Optional[str] = None,
) -> dict:
    """EKS pod/deployment metadata: replica readiness, restart count,
    last termination reason, and resource limits."""
    return _payload(
        "eks_pod_status", connection_id, namespace=namespace, deployment=deployment
    )


@tool
def rds_metrics(instance_id: str = "doctorops-prod-orders", connection_id: Optional[str] = None) -> dict:
    """RDS aggregate metrics: CPU, connections, memory, latency and
    slow-query counts. Aggregates only."""
    return _payload("rds_metrics", connection_id, instance=instance_id)


@tool
def jenkins_builds(job_name: str = "payments-api", connection_id: Optional[str] = None) -> dict:
    """Recent Jenkins build metadata for a job: latest result, failed
    stage, and last successful deploy."""
    return _payload("jenkins_builds", connection_id, job=job_name)


ALL_TOOLS = [sql_explain, queue_describe, eks_pod_status, rds_metrics, jenkins_builds]
TOOLS_BY_NAME = {t.name: t for t in ALL_TOOLS}
