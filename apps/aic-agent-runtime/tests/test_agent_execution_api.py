from fastapi.testclient import TestClient

from app.main import app

client = TestClient(app)


def payload():
    return {
        "schemaVersion": "1.0",
        "messageId": "a9d8b30f-9005-44fd-89f3-b0d7e3f6b6d2",
        "correlationId": "d6ec6f9c-9e2c-4c0c-98f2-4c2ed60c9b0a",
        "agentKey": "CEO_AGENT",
        "agentVersion": 1,
        "workflowKey": "CEO_PLANNING",
        "config": {},
        "input": {"goal": "Validate a permitted online income opportunity"},
    }


def test_agent_execution_accepts_versioned_structured_message_in_local_mode(monkeypatch):
    monkeypatch.delenv("AIC_AGENT_RUNTIME_TOKEN", raising=False)
    monkeypatch.setenv("AIC_ENV", "local")

    response = client.post("/v1/agents/execute", json=payload())

    assert response.status_code == 200
    assert response.json()["workflowKey"] == "CEO_PLANNING"
    assert response.json()["status"] == "SUCCEEDED"


def test_local_agent_execution_ignores_service_token_even_when_configured(monkeypatch):
    monkeypatch.setenv("AIC_ENV", "local")
    monkeypatch.setenv("AIC_AGENT_RUNTIME_TOKEN", "test-core-token")

    response = client.post("/v1/agents/execute", json=payload())

    assert response.status_code == 200


def test_production_agent_execution_is_unprotected_when_runtime_auth_is_disabled(monkeypatch):
    monkeypatch.setenv("AIC_ENV", "production")
    monkeypatch.setenv("AIC_AGENT_RUNTIME_AUTH_ENABLED", "false")
    monkeypatch.delenv("AIC_AGENT_RUNTIME_TOKEN", raising=False)

    response = client.post("/v1/agents/execute", json=payload())

    assert response.status_code == 200


def test_agent_execution_auth_can_be_explicitly_enabled(monkeypatch):
    monkeypatch.setenv("AIC_ENV", "production")
    monkeypatch.setenv("AIC_AGENT_RUNTIME_AUTH_ENABLED", "true")
    monkeypatch.setenv("AIC_AGENT_RUNTIME_TOKEN", "expected-core-token")

    response = client.post("/v1/agents/execute", json=payload(),
                           headers={"X-AIC-Service-Token": "wrong-token"})

    assert response.status_code == 401


def test_non_local_agent_execution_requires_core_service_token_when_auth_is_enabled(monkeypatch):
    monkeypatch.setenv("AIC_ENV", "staging")
    monkeypatch.setenv("AIC_AGENT_RUNTIME_AUTH_ENABLED", "true")
    monkeypatch.setenv("AIC_AGENT_RUNTIME_TOKEN", "staging-core-token")

    denied = client.post("/v1/agents/execute", json=payload())
    accepted = client.post("/v1/agents/execute", json=payload(),
                           headers={"X-AIC-Service-Token": "staging-core-token"})

    assert denied.status_code == 401
    assert accepted.status_code == 200
