from fastapi.testclient import TestClient

from app.main import app

client = TestClient(app)


def test_health_endpoint_reports_langgraph_demo_mode() -> None:
    response = client.get("/health")

    assert response.status_code == 200
    body = response.json()
    assert body["status"] == "UP"
    assert body["mode"] == "demo"
    assert body["langGraphEnabled"] is True
    assert body["executionEnabled"] is False
