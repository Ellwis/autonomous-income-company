"""All model calls pass through Core's durable, atomic reservation ledger."""
from __future__ import annotations

import os
from contextvars import ContextVar
from uuid import uuid4
import httpx

_task_id: ContextVar[str | None] = ContextVar("llm_task_id", default=None)
_last_error: ContextVar[str | None] = ContextVar("llm_last_error", default=None)


def begin_task(task_id: str | None = None):
    _last_error.set(None)
    return _task_id.set(task_id or str(uuid4()))


def end_task(token):
    _task_id.reset(token)


def get_last_error() -> str | None:
    return _last_error.get()


def _fail(code: str) -> None:
    _last_error.set(code)


def _gateway(path: str, payload: dict) -> httpx.Response:
    base = os.getenv("AIC_CORE_INTERNAL_URL", "http://core-api:8080").rstrip("/")
    token = os.getenv("AIC_AGENT_RUNTIME_TOKEN", "").strip()
    if not token:
        raise ValueError("GATEWAY_AUTH_NOT_CONFIGURED")
    return httpx.post(base + "/internal/llm/" + path,
                      headers={"X-AIC-Service-Token": token}, json=payload,
                      timeout=10, follow_redirects=False)


def call_model(system_prompt: str, user_prompt: str) -> str | None:
    _last_error.set(None)
    api_key = os.getenv("LLM_API_KEY", "").strip()
    model = os.getenv("LLM_DEFAULT_MODEL", "").strip()
    if not (api_key and model):
        return _fail("LLM_NOT_CONFIGURED")
    try:
        max_in = int(os.getenv("LLM_MAX_INPUT_TOKENS", "8000"))
        max_out = int(os.getenv("LLM_MAX_OUTPUT_TOKENS", "2000"))
        # UTF-8 bytes plus conservative message framing allowance; do not rely on a
        # chars/4 heuristic to reserve money. Only bounded, text-only calls allowed.
        input_bound = len(system_prompt.encode()) + len(user_prompt.encode()) + 256
        if input_bound > max_in or max_out <= 0:
            return _fail("LLM_TOKEN_LIMIT")
        reservation = str(uuid4())
        res = _gateway("reserve", {"id": reservation, "taskId": _task_id.get() or str(uuid4()),
              "model": model, "inputTokens": input_bound, "outputTokens": max_out})
        if res.status_code != 200 or res.json().get("reserved") is not True:
            return _fail(f"LLM_RESERVATION_HTTP_{res.status_code}")
    except (httpx.HTTPError, ValueError, TypeError, AttributeError):
        return _fail("LLM_GATEWAY_UNAVAILABLE")

    content = None
    usage = {}
    try:
        base_url = os.getenv("LLM_API_BASE_URL", "https://api.openai.com/v1").rstrip("/")
        response = httpx.post(
            f"{base_url}/chat/completions",
            headers={"Authorization": f"Bearer {api_key}"},
            json={"model": model, "temperature": 0.1, "max_tokens": max_out,
                  "messages": [{"role": "system", "content": system_prompt},
                               {"role": "user", "content": user_prompt}]},
            timeout=float(os.getenv("LLM_TIMEOUT_SECONDS", "45")), follow_redirects=False,
        )
        response.raise_for_status()
        payload = response.json()
        reported = payload.get("usage", {})
        if isinstance(reported, dict):
            inp, out = reported.get("prompt_tokens"), reported.get("completion_tokens")
            if type(inp) is int and type(out) is int and inp >= 0 and out >= 0:
                usage = {"inputTokens": inp, "outputTokens": out}
        content = payload["choices"][0]["message"]["content"]
        if not isinstance(content, str) or not content.strip():
            content = None
            _fail("LLM_EMPTY_RESPONSE")
        if not usage:
            content = None
            _fail("LLM_USAGE_UNAVAILABLE")
        elif inp > input_bound or out > max_out:
            content = None
            _fail("LLM_PROVIDER_EXCEEDED_RESERVATION")
    except httpx.HTTPStatusError as exc:
        _fail(f"LLM_HTTP_{exc.response.status_code}")
    except (httpx.HTTPError, ValueError, TypeError, AttributeError, KeyError, IndexError):
        _fail("LLM_PROVIDER_UNAVAILABLE_OR_INVALID")
    finally:
        try:
            settled = _gateway(f"{reservation}/settle", usage)
            if settled.status_code != 200:
                _fail("LLM_SETTLEMENT_FAILED")
                content = None
        except (httpx.HTTPError, ValueError, TypeError):
            _fail("LLM_SETTLEMENT_UNAVAILABLE")
            content = None
    return content
