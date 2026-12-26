import os
import sys

sys.path.insert(0, os.path.join(os.path.dirname(__file__), ".."))

# Tests must exercise the deterministic rule-based path, never a real
# LLM/backend. Set before app.config seeds its store from env.
for var in (
    "OPENAI_API_KEY",
    "OPENAI_MODEL",
    "ANTHROPIC_API_KEY",
    "AI_MODEL",
    "AI_BASE_URL",
    "AI_API_KEY",
    "DOCTOROPS_BACKEND_URL",
):
    os.environ.pop(var, None)
os.environ["AI_PROVIDER"] = "rule-based"
