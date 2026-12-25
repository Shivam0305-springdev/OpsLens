"""Runtime AI provider configuration.

Env vars (initial values):
  AI_PROVIDER  ollama | openai | openai-compatible | anthropic | rule-based
               (default: ollama)
  AI_MODEL     model name (default: llama3.1)
  AI_BASE_URL  provider base URL (default: http://localhost:11434 for
               Ollama; provider default otherwise). Point
               openai-compatible at Groq / Together / vLLM / etc.
  AI_API_KEY   provider API key (never returned unmasked)

Legacy fallback: if AI_PROVIDER/AI_API_KEY are unset but OPENAI_API_KEY is
set, provider defaults to openai with OPENAI_MODEL / gpt-4o-mini, so v0.1
deployments keep working.

POST /v1/config updates this in memory only (lost on restart, and it is
unauthenticated — put auth in front before exposing beyond localhost).
"""

from __future__ import annotations

import os
import threading
from dataclasses import dataclass, field
from typing import Any, Literal, Optional
from urllib.parse import urlparse

Provider = Literal["ollama", "openai", "openai-compatible", "anthropic", "rule-based"]
PROVIDERS: tuple[str, ...] = (
    "ollama",
    "openai",
    "openai-compatible",
    "anthropic",
    "rule-based",
)

_PROVIDER_DEFAULT_BASE_URL: dict[str, Optional[str]] = {
    "ollama": "http://localhost:11434",
    "openai": "https://api.openai.com/v1",
    "openai-compatible": None,  # must be supplied (Groq/Together/vLLM/...)
    "anthropic": "https://api.anthropic.com",
    "rule-based": None,
}


def mask_api_key(api_key: Optional[str]) -> Optional[str]:
    if not api_key:
        return None
    if len(api_key) <= 4:
        return "****"
    return f"****{api_key[-4:]}"


@dataclass
class AIConfig:
    provider: str = "ollama"
    model: str = "llama3.1"
    # None means "use the provider default" (see effective_base_url).
    base_url: Optional[str] = None
    api_key: Optional[str] = field(default=None, repr=False)

    @property
    def effective_base_url(self) -> Optional[str]:
        return self.base_url or _PROVIDER_DEFAULT_BASE_URL.get(self.provider)

    @property
    def uses_llm(self) -> bool:
        return self.provider != "rule-based"

    def public_dict(self) -> dict[str, Any]:
        """Config as returned by GET/POST /v1/config — key masked."""
        return {
            "provider": self.provider,
            "model": self.model,
            "base_url": self.effective_base_url,
            "api_key_masked": mask_api_key(self.api_key),
            "api_key_set": bool(self.api_key),
            "fallback": "rule-based",
        }


def config_from_env(env: Optional[dict[str, str]] = None) -> AIConfig:
    env = os.environ if env is None else env
    provider = (env.get("AI_PROVIDER") or "").strip().lower()
    api_key = (env.get("AI_API_KEY") or "").strip() or None
    model = (env.get("AI_MODEL") or "").strip()
    base_url = (env.get("AI_BASE_URL") or "").strip().rstrip("/") or None

    if not provider and (env.get("OPENAI_API_KEY") or "").strip():
        # Legacy v0.1 behaviour.
        provider = "openai"
        api_key = api_key or env["OPENAI_API_KEY"].strip()
        model = model or (env.get("OPENAI_MODEL") or "").strip() or "gpt-4o-mini"
    if provider not in PROVIDERS:
        provider = "ollama"
    if not api_key and provider == "anthropic":
        api_key = (env.get("ANTHROPIC_API_KEY") or "").strip() or None
    if not api_key and provider in {"openai", "openai-compatible"}:
        api_key = (env.get("OPENAI_API_KEY") or "").strip() or None

    return AIConfig(
        provider=provider,
        model=model or "llama3.1",
        base_url=base_url,
        api_key=api_key,
    )


class ConfigStore:
    """Thread-safe in-memory config, seeded from env at startup."""

    def __init__(self) -> None:
        self._lock = threading.Lock()
        self._config = config_from_env()

    def get(self) -> AIConfig:
        with self._lock:
            # Copy so callers can't mutate the stored config (or its key).
            return AIConfig(**vars(self._config))

    def update(
        self,
        *,
        provider: Optional[str] = None,
        model: Optional[str] = None,
        base_url: Optional[str] = None,
        api_key: Optional[str] = None,
        clear_base_url: bool = False,
        clear_api_key: bool = False,
    ) -> AIConfig:
        """Partial update. Empty string for base_url/api_key clears it."""
        with self._lock:
            cfg = self._config
            if provider is not None:
                if provider not in PROVIDERS:
                    raise ValueError(
                        f"provider must be one of {', '.join(PROVIDERS)}"
                    )
                cfg.provider = provider
            if model is not None:
                if not model.strip():
                    raise ValueError("model must not be empty")
                cfg.model = model.strip()
            if clear_base_url or base_url == "":
                cfg.base_url = None
            elif base_url is not None:
                cleaned = base_url.strip().rstrip("/")
                if urlparse(cleaned).scheme not in {"http", "https"} or not urlparse(
                    cleaned
                ).netloc:
                    raise ValueError("base_url must be an http(s) URL")
                cfg.base_url = cleaned
            if clear_api_key or api_key == "":
                cfg.api_key = None
            elif api_key is not None:
                cfg.api_key = api_key.strip() or None
            return AIConfig(**vars(cfg))

    def reset(self, env: Optional[dict[str, str]] = None) -> AIConfig:
        """Re-seed from env (used by tests and the eval harness)."""
        with self._lock:
            self._config = config_from_env(env)
            return AIConfig(**vars(self._config))


store = ConfigStore()
