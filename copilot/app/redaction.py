"""Redaction helpers.

DoctorOps copilot is metadata-only: it must never surface row data,
passwords, tokens, or connection-string credentials, whether they come
from the caller, a backend payload, a tool, or an LLM response.
Everything that leaves the service passes through here.
"""

from __future__ import annotations

import re
from typing import Any

REDACTED = "[REDACTED]"
ROW_DATA_OMITTED = "[REDACTED: row data omitted]"

# Keys whose values are always dropped/redacted, at any nesting depth.
_SENSITIVE_KEYS = {
    "password",
    "passwd",
    "pwd",
    "secret",
    "client_secret",
    "token",
    "access_token",
    "refresh_token",
    "api_key",
    "apikey",
    "authorization",
    "auth",
    "credentials",
    "private_key",
    "connection_string",
    "connectionstring",
    "database_url",
    "dsn",
}

# Keys that would carry actual table/queue row contents.
_ROW_DATA_KEYS = {
    "rows",
    "row_data",
    "rowdata",
    "records",
    "sample_rows",
    "sample_data",
    "result_rows",
    "payload_body",
    "message_body",
    "message_bodies",
}

# scheme://user:password@host  (postgres, mysql, mongodb, redis, amqp, ...)
_URL_CREDENTIALS = re.compile(
    r"(?P<scheme>[a-zA-Z][a-zA-Z0-9+.\-]*://)(?P<user>[^:/@\s]+):[^@/\s]+@"
)
# jdbc:postgresql://host/db?user=x&password=y  and plain key=value pairs.
_KV_SECRET = re.compile(
    r"(?i)\b(password|passwd|pwd|secret|client_secret|token|access_token|"
    r"refresh_token|api[_-]?key|authorization)\s*[:=]\s*([^\s&;,'\"]+)"
)
_BEARER = re.compile(r"(?i)\bBearer\s+[A-Za-z0-9._\-]+")
_AWS_KEY = re.compile(r"\bAKIA[0-9A-Z]{16}\b")
_OPENAI_KEY = re.compile(r"\bsk-[A-Za-z0-9_\-]{16,}\b")
_PEM = re.compile(
    r"-----BEGIN [A-Z ]*PRIVATE KEY-----.*?-----END [A-Z ]*PRIVATE KEY-----",
    re.DOTALL,
)
_EMAIL = re.compile(r"\b[A-Za-z0-9._%+\-]+@[A-Za-z0-9.\-]+\.[A-Za-z]{2,}\b")
# Phone numbers, conservatively: international (+91 98765 43210,
# +1-415-555-0132), grouped national (415-555-0132 / 415.555.0132), and
# bare Indian mobiles (10 digits starting 6-9). Plain metrics such as
# queue depth 18432 or p95 3840 must not match.
_PHONE = re.compile(
    r"(?:\+\d{1,3}[\s\-]?)?(?:\(\d{3}\)[\s\-]?|\d{3}[\s.\-])\d{3}[\s.\-]\d{4}\b"
    r"|\+\d{1,3}[\s\-]\d{5}[\s\-]\d{5}\b"
    r"|\b[6-9]\d{9}\b"
)


def redact_text(text: str) -> str:
    """Strip credentials/secrets from a free-text string."""
    if not text:
        return text
    text = _PEM.sub(REDACTED, text)
    text = _URL_CREDENTIALS.sub(rf"\g<scheme>\g<user>:{REDACTED}@", text)
    # Bearer first, else the key=value pass eats "Bearer" as the
    # Authorization value and leaves the actual token behind.
    text = _BEARER.sub(f"Bearer {REDACTED}", text)
    text = _KV_SECRET.sub(rf"\1={REDACTED}", text)
    text = _AWS_KEY.sub(REDACTED, text)
    text = _OPENAI_KEY.sub(REDACTED, text)
    text = _EMAIL.sub("[REDACTED: email]", text)
    text = _PHONE.sub("[REDACTED: phone]", text)
    return text


def redact_obj(value: Any) -> Any:
    """Recursively redact secrets and row data from dicts/lists/strings."""
    if isinstance(value, dict):
        out: dict[str, Any] = {}
        for key, item in value.items():
            normalised = str(key).strip().lower().replace("-", "_")
            if normalised in _ROW_DATA_KEYS:
                out[key] = ROW_DATA_OMITTED
            elif normalised in _SENSITIVE_KEYS:
                out[key] = REDACTED
            else:
                out[key] = redact_obj(item)
        return out
    if isinstance(value, (list, tuple)):
        return [redact_obj(item) for item in value]
    if isinstance(value, str):
        return redact_text(value)
    return value
