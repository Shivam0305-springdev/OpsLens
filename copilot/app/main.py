"""DoctorOps copilot v0.1 — FastAPI app.

POST /v1/ask    {question, connection_id?, context?,
                 confirm_write_actions?}
             -> {answer, root_cause, suggested_next_steps[],
                 tools_used[{name, summary}], mode: "demo"|"llm",
                 guardrail_flags[], sanitised}
GET  /health   -> {status, service, version, mode, ai_provider,
                   ai_model, backend_configured}
GET  /v1/config  -> current AI config (API key masked)
POST /v1/config  -> partial runtime update (in-memory), returns config

AI layer is configurable (see app/config.py): AI_PROVIDER =
ollama|openai|openai-compatible|anthropic|rule-based (default ollama,
model llama3.1). If the provider is unreachable or has no key, answers
fall back gracefully to the deterministic rule engine (mode=demo).

Guardrails (app/guardrails.py): metadata-only context, PII/secret
redaction before any LLM call, read-only tool allowlist, tool outputs
wrapped as untrusted data, and output validation that withholds
executable write SQL/commands unless confirm_write_actions=true.
"""

from __future__ import annotations

import json
import os
from typing import Any, Literal, Optional, Union

from fastapi import FastAPI, HTTPException
from pydantic import BaseModel, ConfigDict, Field

from app import config as ai_config
from app import guardrails, llm, rca
from app.redaction import redact_obj, redact_text

VERSION = "0.1.0"

app = FastAPI(title="DoctorOps Copilot", version=VERSION)


# --------------------------------------------------------------------------
# Schemas
# --------------------------------------------------------------------------

class AskRequest(BaseModel):
    question: str = Field(min_length=1, max_length=4000)
    connection_id: Optional[str] = Field(default=None, max_length=256)
    # Free-form caller context (dict or string). Used only as a keyword
    # hint / untrusted metadata; redacted and never echoed back.
    context: Optional[Union[dict[str, Any], str]] = None
    # Explicit confirmation required before any executable write
    # SQL/command may appear in the answer (see guardrails).
    confirm_write_actions: bool = False


class ToolUsed(BaseModel):
    name: str
    summary: str


class AskResponse(BaseModel):
    answer: str
    root_cause: str
    suggested_next_steps: list[str]
    tools_used: list[ToolUsed]
    mode: Literal["demo", "llm"]
    guardrail_flags: list[str] = []
    sanitised: bool = False


class ConfigUpdate(BaseModel):
    model_config = ConfigDict(extra="forbid")

    provider: Optional[
        Literal["ollama", "openai", "openai-compatible", "anthropic", "rule-based"]
    ] = None
    model: Optional[str] = Field(default=None, max_length=256)
    # Empty string clears back to the provider default.
    base_url: Optional[str] = Field(default=None, max_length=512)
    # Write-only; empty string clears. Never returned unmasked.
    api_key: Optional[str] = Field(default=None, max_length=512)


class ConfigResponse(BaseModel):
    provider: str
    model: str
    base_url: Optional[str]
    api_key_masked: Optional[str]
    api_key_set: bool
    fallback: str


# --------------------------------------------------------------------------
# Helpers
# --------------------------------------------------------------------------

def _context_text(context: Optional[Union[dict[str, Any], str]]) -> str:
    if context is None:
        return ""
    if isinstance(context, str):
        return redact_text(context)[:2000]
    return json.dumps(redact_obj(context), default=str)[:2000]


# --------------------------------------------------------------------------
# Routes
# --------------------------------------------------------------------------

@app.get("/health")
def health() -> dict[str, Any]:
    cfg = ai_config.store.get()
    return {
        "status": "ok",
        "service": "doctorops-copilot",
        "version": VERSION,
        # Configured mode; an unreachable LLM still falls back per-request.
        "mode": "llm" if cfg.uses_llm else "demo",
        "ai_provider": cfg.provider,
        "ai_model": cfg.model,
        "backend_configured": bool((os.getenv("DOCTOROPS_BACKEND_URL") or os.getenv("OPSLENS_BACKEND_URL", "")).strip()),
    }


@app.get("/")
def root() -> dict[str, Any]:
    return {
        "service": "doctorops-copilot",
        "version": VERSION,
        "endpoints": ["GET /health", "POST /v1/ask", "GET /v1/config", "POST /v1/config"],
    }


@app.get("/v1/config", response_model=ConfigResponse)
def get_config() -> ConfigResponse:
    return ConfigResponse(**ai_config.store.get().public_dict())


@app.post("/v1/config", response_model=ConfigResponse)
def update_config(update: ConfigUpdate) -> ConfigResponse:
    try:
        cfg = ai_config.store.update(
            provider=update.provider,
            model=update.model,
            base_url=update.base_url,
            api_key=update.api_key,
        )
    except ValueError as exc:
        raise HTTPException(status_code=422, detail=str(exc)) from exc
    return ConfigResponse(**cfg.public_dict())


@app.post("/v1/ask", response_model=AskResponse)
def ask(request: AskRequest) -> AskResponse:
    context_text = _context_text(request.context)
    diagnosis = rca.diagnose(
        question=request.question,
        connection_id=request.connection_id,
        context_text=context_text,
    )

    answer = diagnosis["answer"]
    root_cause = diagnosis["root_cause"]
    steps = diagnosis["suggested_next_steps"]
    mode: Literal["demo", "llm"] = "demo"

    cfg = ai_config.store.get()
    if cfg.uses_llm:
        synthesis = llm.synthesise(cfg, request.question, diagnosis, context_text)
        if synthesis is not None:
            answer = synthesis.answer
            root_cause = synthesis.root_cause
            steps = synthesis.suggested_next_steps[:8]
            mode = "llm"
        # else: provider unreachable / no key / bad output -> rule-based.

    validated = guardrails.validate_output(
        answer,
        root_cause,
        steps,
        confirm_write_actions=request.confirm_write_actions,
    )

    return AskResponse(
        answer=validated.answer,
        root_cause=validated.root_cause,
        suggested_next_steps=validated.suggested_next_steps,
        tools_used=[
            ToolUsed(name=t["name"], summary=redact_text(t["summary"]))
            for t in diagnosis["tools_used"]
        ],
        mode=mode,
        guardrail_flags=validated.flags,
        sanitised=validated.sanitised,
    )
