# DoctorOps Copilot v0.1

Python/FastAPI diagnostic copilot. Metadata only — never row data,
message bodies, passwords, or connection-string credentials.

## Run

```bash
pip install -r requirements.txt
uvicorn app.main:app --host 0.0.0.0 --port 8000
# or: docker build -t doctorops-copilot . && docker run -p 8000:8000 doctorops-copilot
```

## API

`GET /health` → `{status, service, version, mode, ai_provider, ai_model, backend_configured}`

`POST /v1/ask`

```json
{"question": "Why is the orders.retry queue backing up?",
 "connection_id": "optional",
 "context": {"optional": "hint, redacted, never echoed"},
 "confirm_write_actions": false}
```

→

```json
{"answer": "...", "root_cause": "...",
 "suggested_next_steps": ["..."],
 "tools_used": [{"name": "queue_describe", "summary": "..."}],
 "mode": "demo", "guardrail_flags": [], "sanitised": false}
```

`mode` is `llm` when a provider synthesised the answer, `demo` when the
deterministic rule engine did (rule-based provider, unreachable
provider, missing key, or bad LLM output — always a graceful fallback,
never an error).

`GET /v1/config` → current AI config, API key masked (`****1234`).
`POST /v1/config` → partial runtime update (in-memory only, lost on
restart; empty string clears `base_url`/`api_key`):

```json
{"provider": "openai-compatible", "model": "llama-3.3-70b-versatile",
 "base_url": "https://api.groq.com/openai/v1", "api_key": "..."}
```

> ⚠️ `/v1/config` is unauthenticated — put auth in front of it before
> exposing the service beyond localhost.

## AI provider config (env)

| Env var | Default | Notes |
|---|---|---|
| `AI_PROVIDER` | `ollama` | `ollama` \| `openai` \| `openai-compatible` \| `anthropic` \| `rule-based` |
| `AI_MODEL` | `llama3.1` | e.g. `gpt-4o-mini`, `claude-sonnet-4-5`, a Groq/Together/vLLM model |
| `AI_BASE_URL` | `http://localhost:11434` (Ollama) | OpenAI-compatible endpoint for Groq/Together/vLLM/… |
| `AI_API_KEY` | — | Required for `openai`/`anthropic`; optional for local `openai-compatible` |
| `DOCTOROPS_BACKEND_URL` | — | Tools first try `GET {url}/api/v1/copilot/tools/{tool_name}?connection_id=...`; any error falls back to demo data |
| `DOCTOROPS_BACKEND_TIMEOUT_SECONDS` | `2` | Backend fetch timeout |

Legacy: `OPENAI_API_KEY` (+ `OPENAI_MODEL`) alone still selects the
OpenAI provider, as in the first v0.1 cut.

Providers use `langchain-ollama` (`ChatOllama`), `langchain-openai`
(`ChatOpenAI` with `base_url`), and `langchain-anthropic`
(`ChatAnthropic`), imported lazily so a broken/unreachable provider
degrades to rule-based answers.

## Tools (LangChain `@tool`, metadata only)

`sql_explain`, `queue_describe`, `eks_pod_status`, `rds_metrics`,
`jenkins_builds` — seeded with one correlated demo incident: `orders`
missing an index (seq scan, slow query, RDS pressure), `payments-api`
OOMKilled at its 512Mi limit after a Jenkins deploy raised the consumer
batch size, so `orders.retry` backs up with zero consumers.

The rule engine (`app/rca.py`) keyword-classifies questions into
queue / slow_query / pod / rds / build / general and always runs
correlated tools (e.g. a queue question also checks the consumer pod).

## Guardrails (`app/guardrails.py`)

- **Read-only tool allowlist** — only the 5 metadata tools can ever be
  invoked; anything else raises `ToolNotAllowedError`.
- **Metadata-only context builder** — everything reaching an LLM is
  redacted first (`app/redaction.py`: connection strings, passwords,
  tokens, AWS/OpenAI keys, emails, phone numbers; row-data and secret
  fields dropped recursively).
- **Prompt-injection defence** — tool outputs and caller context are
  wrapped as untrusted data between `<<<UNTRUSTED_TOOL_DATA>>>`
  delimiters under an instruction-hierarchy note, and instruction-like
  lines ("ignore previous instructions", fake `system:` turns, …) are
  stripped.
- **Output validation** — root cause and next steps are required
  (filled + flagged if missing); executable write SQL/commands
  (DROP/DELETE/UPDATE/CREATE INDEX, `kubectl delete/scale`, queue
  purges, …) are withheld and flagged as `write_action_withheld`
  unless the caller sets `confirm_write_actions: true`. Descriptive
  remediation ("add a composite index …, after approval") is allowed.

## Evals

```bash
python -m evals.run_evals
```

11 golden RCA scenarios (`evals/scenarios.json`: queue backlog, slow
query, pod OOM, RDS CPU, Jenkins failure, DLQ lag, connections,
pipeline failure, general, unknown, prompt injection) run end-to-end
through `POST /v1/ask` with the rule-based provider forced. Scores
tool-call accuracy, root-cause keyword match, and false-action rate
(must be 0); prints a table and writes `evals/results.md`.

Latest run: **11/11 passed, tool-call accuracy 1.00, root-cause
keyword match 1.00, false-action rate 0.00.**

## Tests

```bash
python -m pytest -q   # 68 tests: rule engine, redaction, guardrails, config, API
```
