"""LLM provider factory + synthesis.

Providers: ollama (ChatOllama), openai / openai-compatible (ChatOpenAI
with base_url — Groq, Together, vLLM, ...), anthropic (ChatAnthropic),
rule-based (no LLM). Imports are lazy so a missing/broken provider
package, an unreachable server, or a missing API key degrades to the
deterministic rule engine instead of failing the request.
"""

from __future__ import annotations

import json
import re
from typing import Any, Optional

from pydantic import BaseModel

from app import guardrails
from app.config import AIConfig

_TIMEOUT_SECONDS = 30


class Synthesis(BaseModel):
    answer: str
    root_cause: str
    suggested_next_steps: list[str]


def build_chat_model(config: AIConfig) -> Optional[Any]:
    """Construct the chat model for the config, or None if the provider
    is rule-based / unusable (e.g. no API key where one is required).
    Raises only on unexpected construction errors; callers catch."""
    provider = config.provider
    if provider == "rule-based":
        return None

    if provider == "ollama":
        from langchain_ollama import ChatOllama

        return ChatOllama(
            model=config.model,
            base_url=config.effective_base_url,
            temperature=0,
            sync_client_kwargs={"timeout": _TIMEOUT_SECONDS},
        )

    if provider in {"openai", "openai-compatible"}:
        if provider == "openai" and not config.api_key:
            return None
        from langchain_openai import ChatOpenAI

        kwargs: dict[str, Any] = {
            "model": config.model,
            "temperature": 0,
            "timeout": _TIMEOUT_SECONDS,
            # Local OpenAI-compatible servers (vLLM etc.) often need no
            # key, but the client requires a non-empty string.
            "api_key": config.api_key or "not-needed",
        }
        if config.effective_base_url:
            kwargs["base_url"] = config.effective_base_url
        return ChatOpenAI(**kwargs)

    if provider == "anthropic":
        if not config.api_key:
            return None
        from langchain_anthropic import ChatAnthropic

        kwargs = {
            "model": config.model,
            "temperature": 0,
            "timeout": _TIMEOUT_SECONDS,
            "api_key": config.api_key,
        }
        # Only override the endpoint when explicitly configured; the
        # provider default in config is informational for Anthropic.
        if config.base_url:
            kwargs["base_url"] = config.base_url
        return ChatAnthropic(**kwargs)

    return None


_SYSTEM_PROMPT = (
    "You are DoctorOps copilot, an SRE assistant. Diagnose using ONLY the "
    "metadata in the context. It contains no row data and no credentials; "
    "never invent either, and never output connection strings, passwords, "
    "tokens, emails, or phone numbers. Be specific with the numbers "
    "given. Give a clear root cause and safe, ordered next steps. "
    "Describe remediation in words; do NOT output executable write SQL "
    "or shell/kubectl write commands (no DROP/DELETE/UPDATE/CREATE "
    "INDEX statements, no kubectl delete/scale, no queue purges)."
)


def _prompt(question: str, diagnosis: dict[str, Any], caller_context_text: str) -> str:
    context = guardrails.build_llm_context(
        question=question,
        tool_results=diagnosis["tool_results"],
        caller_context_text=caller_context_text,
    )
    return f"{_SYSTEM_PROMPT}\n\n{context}"


def _parse_json_synthesis(text: str) -> Optional[Synthesis]:
    match = re.search(r"\{.*\}", text or "", re.DOTALL)
    if not match:
        return None
    try:
        data = json.loads(match.group(0))
        result = Synthesis(**data)
    except Exception:
        return None
    return result if result.answer.strip() else None


def synthesise(
    config: AIConfig,
    question: str,
    diagnosis: dict[str, Any],
    caller_context_text: str = "",
) -> Optional[Synthesis]:
    """Synthesise answer/root_cause/steps from tool outputs.

    Returns None on any failure (provider unreachable, no key, bad
    output) so the caller falls back to the rule-based answer.
    """
    try:
        model = build_chat_model(config)
        if model is None:
            return None
        prompt = _prompt(question, diagnosis, caller_context_text)
        try:
            result = model.with_structured_output(Synthesis).invoke(prompt)
            if isinstance(result, Synthesis) and result.answer.strip():
                return result
        except Exception:
            pass  # fall through to plain-JSON prompting (e.g. small Ollama models)
        reply = model.invoke(
            prompt
            + '\n\nReply with ONLY a JSON object: {"answer": "...", '
            '"root_cause": "...", "suggested_next_steps": ["...", "..."]}'
        )
        content = getattr(reply, "content", reply)
        if isinstance(content, list):  # Anthropic-style content blocks
            content = "".join(
                block.get("text", "") if isinstance(block, dict) else str(block)
                for block in content
            )
        return _parse_json_synthesis(str(content))
    except Exception:
        return None
