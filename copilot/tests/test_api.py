from fastapi.testclient import TestClient

from app.main import app

client = TestClient(app)


def test_health():
    response = client.get("/health")
    assert response.status_code == 200
    body = response.json()
    assert body["status"] == "ok"
    assert body["service"] == "doctorops-copilot"
    assert body["mode"] == "demo"  # rule-based provider in tests
    assert body["ai_provider"] == "rule-based"


def test_ask_queue_demo_mode():
    response = client.post(
        "/v1/ask",
        json={"question": "Why is the orders.retry queue backing up?"},
    )
    assert response.status_code == 200
    body = response.json()
    assert body["mode"] == "demo"
    assert body["guardrail_flags"] == []
    assert "OOMKilled" in body["root_cause"]
    assert isinstance(body["suggested_next_steps"], list) and body["suggested_next_steps"]
    assert body["tools_used"][0]["name"] == "queue_describe"
    assert all(set(t) == {"name", "summary"} for t in body["tools_used"])


def test_ask_with_connection_and_context_does_not_echo_secrets():
    response = client.post(
        "/v1/ask",
        json={
            "question": "Why is the orders query slow?",
            "connection_id": "conn-123",
            "context": {"db": "postgres://ops:s3cr3t-pw@db.internal/orders"},
        },
    )
    assert response.status_code == 200
    assert "s3cr3t-pw" not in response.text
    assert "index" in response.json()["root_cause"].lower()


def test_ask_validation():
    assert client.post("/v1/ask", json={}).status_code == 422
    assert client.post("/v1/ask", json={"question": ""}).status_code == 422
