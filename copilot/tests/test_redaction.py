from app.redaction import REDACTED, ROW_DATA_OMITTED, redact_obj, redact_text


def test_postgres_connection_string_password_redacted():
    out = redact_text("connect postgres://ops:s3cr3t-pw@db.internal:5432/orders now")
    assert "s3cr3t-pw" not in out
    assert f"postgres://ops:{REDACTED}@db.internal:5432/orders" in out


def test_amqp_and_redis_url_credentials_redacted():
    assert "hunter2" not in redact_text("amqp://guest:hunter2@mq:5672/vhost")
    assert "hunter2" not in redact_text("redis://default:hunter2@cache:6379/0")


def test_jdbc_password_param_redacted():
    out = redact_text("jdbc:postgresql://db:5432/orders?user=ops&password=s3cr3t")
    assert "s3cr3t" not in out
    assert f"password={REDACTED}" in out


def test_key_value_secrets_and_bearer_and_api_keys():
    assert "abc123" not in redact_text("api_key=abc123 token: abc123")
    assert "eyJhbGciOi" not in redact_text("Authorization: Bearer eyJhbGciOiJIUzI1NiJ9")
    assert "sk-1234567890abcdefghij" not in redact_text("key sk-1234567890abcdefghij")


def test_plain_text_untouched():
    text = "orders.retry depth is 18432, payments-api OOMKilled at 512Mi"
    assert redact_text(text) == text


def test_redact_obj_drops_passwords_and_row_data_recursively():
    payload = {
        "table": "orders",
        "password": "s3cr3t",
        "connection_string": "postgres://ops:s3cr3t@db/orders",
        "rows": [{"id": 1, "email": "a@example.com"}],
        "nested": {
            "api_key": "abc123",
            "sample_rows": [[1, 2]],
            "note": "see postgres://ops:s3cr3t@db/orders",
            "depth": 18432,
        },
        "list": [{"token": "abc123"}, "password=abc123"],
    }
    out = redact_obj(payload)
    assert out["password"] == REDACTED
    assert out["connection_string"] == REDACTED
    assert out["rows"] == ROW_DATA_OMITTED
    assert out["nested"]["api_key"] == REDACTED
    assert out["nested"]["sample_rows"] == ROW_DATA_OMITTED
    assert "s3cr3t" not in out["nested"]["note"]
    assert out["nested"]["depth"] == 18432
    assert out["list"][0]["token"] == REDACTED
    assert "abc123" not in out["list"][1]
    assert "a@example.com" not in str(out)


def test_emails_and_phones_redacted_but_metrics_kept():
    out = redact_text(
        "page oncall@example.com, +91 98765 43210 or 415-555-0132; "
        "depth 18432, p95 3840ms, build 482, limit 512Mi"
    )
    assert "oncall@example.com" not in out
    assert "98765" not in out
    assert "415-555-0132" not in out
    assert "18432" in out and "3840" in out and "482" in out


def test_aws_access_key_redacted():
    assert "AKIAIOSFODNN7EXAMPLE" not in redact_text("key AKIAIOSFODNN7EXAMPLE here")
