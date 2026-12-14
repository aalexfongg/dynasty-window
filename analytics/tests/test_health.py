from fastapi.testclient import TestClient

from app.main import app

client = TestClient(app)


def test_health_reports_up() -> None:
    response = client.get("/health")
    assert response.status_code == 200
    assert response.json() == {"status": "UP"}


def test_openapi_docs_are_served() -> None:
    response = client.get("/openapi.json")
    assert response.status_code == 200
    assert response.json()["info"]["title"] == "Dynasty Window Analytics"
