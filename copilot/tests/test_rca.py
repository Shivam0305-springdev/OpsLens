import pytest

from app import rca
from app.tools import ALL_TOOLS, TOOLS_BY_NAME


@pytest.mark.parametrize(
    "question,expected",
    [
        ("Why is the orders.retry queue backing up?", "queue"),
        ("The queue depth keeps growing and consumers are at zero", "queue"),
        ("Why is the query on the orders table so slow?", "slow_query"),
        ("Is there a missing index causing a seq scan?", "slow_query"),
        ("payments-api pod keeps getting OOMKilled in EKS", "pod"),
        ("Why is the pod in CrashLoopBackOff and restarting?", "pod"),
        ("RDS CPU is high and connections are climbing", "rds"),
        ("The Jenkins build failed again", "build"),
        ("Which pipeline stage failed in the last build?", "build"),
        ("What is going on with the system?", "general"),
        ("hello", "general"),
    ],
)
def test_classify(question, expected):
    assert rca.classify(question) == expected


def test_all_five_tools_defined():
    assert {t.name for t in ALL_TOOLS} == {
        "sql_explain",
        "queue_describe",
        "eks_pod_status",
        "rds_metrics",
        "jenkins_builds",
    }


def test_tools_return_metadata_only_demo_data():
    queue = TOOLS_BY_NAME["queue_describe"].invoke({})
    assert queue["queue"] == "orders.retry"
    assert queue["depth"] > 0
    assert queue["active_consumers"] == 0

    pod = TOOLS_BY_NAME["eks_pod_status"].invoke({})
    assert pod["last_termination_reason"] == "OOMKilled"

    explain = TOOLS_BY_NAME["sql_explain"].invoke({})
    assert explain["table"] == "orders"
    assert explain["missing_index_suspected"] is True

    for tool in ALL_TOOLS:
        payload = tool.invoke({})
        assert "rows" not in payload
        assert "password" not in str(payload).lower()


def test_queue_diagnosis_blames_oomkilled_consumer():
    result = rca.diagnose("Why is orders.retry backing up?")
    assert result["category"] == "queue"
    assert "OOMKilled" in result["root_cause"]
    assert "orders.retry" in result["answer"]
    assert result["suggested_next_steps"]
    names = [t["name"] for t in result["tools_used"]]
    assert names[0] == "queue_describe"
    assert "eks_pod_status" in names  # correlated consumer check
    assert all(t["summary"] for t in result["tools_used"])


def test_slow_query_diagnosis_blames_missing_index():
    result = rca.diagnose("Why is the orders query slow?")
    assert result["category"] == "slow_query"
    assert "index" in result["root_cause"].lower()
    assert any("composite index" in s for s in result["suggested_next_steps"])
    # Descriptive remediation only: no executable write SQL by default.
    assert not any("CREATE INDEX" in s for s in result["suggested_next_steps"])


def test_pod_rds_build_general_diagnoses():
    pod = rca.diagnose("Why does the payments-api pod keep restarting?")
    assert pod["category"] == "pod"
    assert "OOM" in pod["answer"] or "OOM" in pod["root_cause"]

    rds = rca.diagnose("RDS CPU and connections look bad")
    assert rds["category"] == "rds"
    assert "orders" in rds["root_cause"]

    build = rca.diagnose("Why did the Jenkins build fail?")
    assert build["category"] == "build"
    assert "482" in build["answer"]

    general = rca.diagnose("Give me a status overview")
    assert general["category"] == "general"
    assert len(general["tools_used"]) == 5


def test_diagnosis_is_deterministic():
    q = "Why is the queue backing up?"
    first, second = rca.diagnose(q), rca.diagnose(q)
    assert first["answer"] == second["answer"]
    assert first["root_cause"] == second["root_cause"]
    assert first["suggested_next_steps"] == second["suggested_next_steps"]


def test_context_secret_never_leaks_into_diagnosis():
    result = rca.diagnose(
        "Why is the queue backing up?",
        context_text="db is postgres://ops:s3cr3t-pw@db.internal/orders",
    )
    assert "s3cr3t-pw" not in str(result)
