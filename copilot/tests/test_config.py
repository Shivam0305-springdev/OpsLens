import pytest
from fastapi.testclient import TestClient

from app import config as ai_config
from app.config import config_from_env, mask_api_key
from app.main import app

client = TestClient(app)


@pytest.fixture(autouse=True)
def restore_config():
    yield
    ai_config.store.reset(env={"AI_PROVIDER": "rule-based"})


def test_defaults_are_ollama_llama31():
    cfg = config_from_env({})
    assert cfg.provider == "ollama"
    assert cfg.model == "llama3.1"
    assert cfg.effective_base_url == "http://localhost:11434"
    assert cfg.api_key is None


def test_env_config_openai_compatible():
    cfg = config_from_env(
        {
            "AI_PROVIDER": "openai-compatible",
            "AI_MODEL": "llama-3.3-70b-versatile",
            "AI_BASE_URL": "https://api.groq.com/openai/v1/",
            "AI_API_KEY": "gsk-secretvalue1234",
        }
    )
    assert cfg.provider == "openai-compatible"
    assert cfg.effective_base_url == "https://api.groq.com/openai/v1"
    public = cfg.public_dict()
    assert public["api_key_masked"] == "****1234"
    assert "gsk-secretvalue1234" not in str(public)


def test_legacy_openai_key_still_works():
    cfg = config_from_env({"OPENAI_API_KEY": "sk-legacy", "OPENAI_MODEL": "gpt-4o"})
    assert cfg.provider == "openai"
    assert cfg.model == "gpt-4o"
    assert cfg.api_key == "sk-legacy"


def test_invalid_provider_env_falls_back_to_ollama():
    assert config_from_env({"AI_PROVIDER": "nonsense"}).provider == "ollama"


def test_mask_api_key():
    assert mask_api_key(None) is None
    assert mask_api_key("abc") == "****"
    assert mask_api_key("sk-1234567890") == "****7890"


def test_get_config_masks_key():
    ai_config.store.reset(
        env={"AI_PROVIDER": "openai", "AI_MODEL": "gpt-4o-mini",
             "AI_API_KEY": "sk-supersecret9999"}
    )
    body = client.get("/v1/config").json()
    assert body["provider"] == "openai"
    assert body["api_key_masked"] == "****9999"
    assert body["api_key_set"] is True
    assert "sk-supersecret9999" not in str(body)


def test_post_config_updates_at_runtime():
    response = client.post(
        "/v1/config",
        json={
            "provider": "anthropic",
            "model": "claude-sonnet-4-5",
            "api_key": "sk-ant-secret7777",
        },
    )
    assert response.status_code == 200
    body = response.json()
    assert body["provider"] == "anthropic"
    assert body["model"] == "claude-sonnet-4-5"
    assert body["api_key_masked"] == "****7777"
    # Persisted in memory for subsequent reads / asks.
    assert client.get("/v1/config").json()["provider"] == "anthropic"
    health = client.get("/health").json()
    assert health["ai_provider"] == "anthropic"
    assert health["mode"] == "llm"


def test_post_config_partial_and_clear():
    client.post("/v1/config", json={"provider": "ollama", "base_url": "http://gpu-box:11434"})
    body = client.get("/v1/config").json()
    assert body["base_url"] == "http://gpu-box:11434"
    assert body["model"]  # untouched fields survive a partial update
    body = client.post("/v1/config", json={"base_url": ""}).json()
    assert body["base_url"] == "http://localhost:11434"  # back to default


def test_post_config_validation():
    assert client.post("/v1/config", json={"provider": "bogus"}).status_code == 422
    assert client.post("/v1/config", json={"base_url": "ftp://x"}).status_code == 422
    assert client.post("/v1/config", json={"model": "  "}).status_code == 422
    assert client.post("/v1/config", json={"unknown": 1}).status_code == 422


def test_unreachable_provider_falls_back_to_rule_based():
    # Ollama at a dead port: ask must still succeed via the rule engine.
    client.post(
        "/v1/config",
        json={"provider": "ollama", "model": "llama3.1",
              "base_url": "http://127.0.0.1:9"},
    )
    response = client.post(
        "/v1/ask", json={"question": "Why is the orders.retry queue backing up?"}
    )
    assert response.status_code == 200
    body = response.json()
    assert body["mode"] == "demo"
    assert "OOMKilled" in body["root_cause"]
