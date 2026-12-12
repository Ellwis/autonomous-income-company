import httpx
from app.llm import begin_task, end_task, call_model, get_last_error

def test_budget_rejection_never_contacts_provider(monkeypatch):
    monkeypatch.setenv("LLM_API_KEY", "test")
    monkeypatch.setenv("LLM_DEFAULT_MODEL", "test-model")
    monkeypatch.setenv("AIC_AGENT_RUNTIME_TOKEN", "test")
    calls=[]
    def post(url, **kwargs):
        calls.append(url)
        return httpx.Response(429)
    monkeypatch.setattr("app.llm.httpx.post", post)
    assert call_model("system","input") is None
    assert get_last_error()=="LLM_RESERVATION_HTTP_429"
    assert len(calls)==1 and calls[0].endswith("/reserve")

def test_model_usage_is_settled_and_task_is_shared(monkeypatch):
    monkeypatch.setenv("LLM_API_KEY", "test")
    monkeypatch.setenv("LLM_DEFAULT_MODEL", "test-model")
    monkeypatch.setenv("AIC_AGENT_RUNTIME_TOKEN", "test")
    calls=[]
    def post(url, **kwargs):
        calls.append((url,kwargs["json"]))
        if url.endswith("/reserve"):
            return httpx.Response(200,json={"reserved":True})
        if url.endswith("/settle"):
            return httpx.Response(200,json={"status":"CONFIRMED"})
        return httpx.Response(200,json={"choices":[{"message":{"content":"ok"}}],
                    "usage":{"prompt_tokens":5,"completion_tokens":1}},request=httpx.Request("POST",url))
    monkeypatch.setattr("app.llm.httpx.post", post)
    token=begin_task()
    try:
        assert call_model("system","input")=="ok"
        assert call_model("system","input")=="ok"
    finally:
        end_task(token)
    assert calls[0][1]["taskId"]==calls[3][1]["taskId"]
    assert calls[2][1]=={"inputTokens":5,"outputTokens":1}
    assert calls[1][1]["max_tokens"]==2000

def test_missing_usage_cannot_be_reported_as_success(monkeypatch):
    monkeypatch.setenv("LLM_API_KEY","test")
    monkeypatch.setenv("LLM_DEFAULT_MODEL","test-model")
    monkeypatch.setenv("AIC_AGENT_RUNTIME_TOKEN","test")
    def post(url, **kwargs):
        if url.endswith("/reserve"):
            return httpx.Response(200,json={"reserved":True})
        if url.endswith("/settle"):
            assert kwargs["json"]=={}
            return httpx.Response(200,json={"status":"UNKNOWN"})
        return httpx.Response(200,json={"choices":[{"message":{"content":"ok"}}]},request=httpx.Request("POST",url))
    monkeypatch.setattr("app.llm.httpx.post",post)
    assert call_model("system","input") is None
    assert get_last_error()=="LLM_USAGE_UNAVAILABLE"
