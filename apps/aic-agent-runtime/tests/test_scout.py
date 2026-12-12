from __future__ import annotations

import httpx
from fastapi.testclient import TestClient

from app import main
from app.scout import discover_opportunities


def _mock_client() -> httpx.Client:
    def handler(request: httpx.Request) -> httpx.Response:
        if request.url.host == "remotive.com":
            return httpx.Response(200, json={
                "job-count": 2,
                "jobs": [
                    {
                        "id": 101,
                        "title": "Java Spring Boot Developer",
                        "url": "https://remotive.com/remote-jobs/software-dev/java-spring-boot-developer-101",
                        "company_name": "Example Labs",
                        "category": "Software Development",
                        "job_type": "contract",
                        "publication_date": "2026-12-10T10:00:00",
                        "candidate_required_location": "Worldwide",
                        "salary": "$40,000 - $60,000",
                        "description": "<p>Build a <b>Spring Boot</b> REST API with Java and PostgreSQL.</p>",
                    },
                    {
                        "id": 102,
                        "title": "Sales Representative",
                        "url": "https://remotive.com/remote-jobs/sales/sales-representative-102",
                        "company_name": "Sales Example",
                        "category": "Sales",
                        "description": "Sell subscriptions to customers.",
                    },
                ],
            })
        if request.url.host == "www.arbeitnow.com":
            return httpx.Response(200, json={
                "data": [
                    {
                        "slug": "react-contract-engineer-123",
                        "title": "React Contract Engineer",
                        "company_name": "Web Example",
                        "location": "Remote - Worldwide",
                        "remote": True,
                        "url": "https://www.arbeitnow.com/jobs/companies/web-example/react-contract-engineer-123",
                        "created_at": 1796896800,
                        "tags": ["React", "TypeScript"],
                        "job_types": ["Contract"],
                        "description": "Build a React and TypeScript dashboard for an API platform.",
                    },
                    {
                        "slug": "local-java-engineer-124",
                        "title": "Java Engineer",
                        "company_name": "Local Example",
                        "location": "Berlin",
                        "remote": False,
                        "url": "https://www.arbeitnow.com/jobs/companies/local-example/java-engineer-124",
                        "created_at": 1796896800,
                        "tags": ["Java", "Spring"],
                        "job_types": ["Full-time"],
                        "description": "Build a Java Spring application in Berlin.",
                    },
                ],
                "links": {"next": None},
                "meta": {"current_page": 1},
            })
        return httpx.Response(404)

    return httpx.Client(transport=httpx.MockTransport(handler))


def test_scout_collects_attributed_remote_technical_opportunities_only(monkeypatch):
    monkeypatch.delenv("LLM_API_KEY", raising=False)
    monkeypatch.setenv("AIC_SCOUT_ARBEITNOW_ENABLED", "true")
    with _mock_client() as client:
        result = discover_opportunities(
            client=client,
            profile_skills=["Java", "Spring Boot", "React", "TypeScript"],
            min_fit_score=40,
            max_candidates=20,
        )

    candidates = result["candidates"]
    assert {candidate["sourceName"] for candidate in candidates} == {"REMOTIVE", "ARBEITNOW"}
    assert all(candidate["sourceUrl"].startswith("https://") for candidate in candidates)
    assert all(candidate["analysis"]["fitScore"] >= 40 for candidate in candidates)
    assert all(candidate["analysis"]["provider"] == "deterministic-demo" for candidate in candidates)
    remotive = next(candidate for candidate in candidates if candidate["sourceName"] == "REMOTIVE")
    assert "Spring Boot" in remotive["description"]
    assert remotive["metadata"]["salary"] == "$40,000 - $60,000"
    assert result["mode"] == "demo"


def test_scout_deduplicates_same_canonical_listing(monkeypatch):
    monkeypatch.delenv("LLM_API_KEY", raising=False)

    def handler(request: httpx.Request) -> httpx.Response:
        if request.url.host == "remotive.com":
            return httpx.Response(200, json={"jobs": [
                {
                    "id": 1,
                    "title": "Spring Boot Java Engineer",
                    "url": "https://remotive.com/remote-jobs/java-engineer-1",
                    "company_name": "One Company",
                    "description": "Develop Java Spring Boot REST APIs for a SaaS platform.",
                    "candidate_required_location": "Worldwide",
                },
                {
                    "id": 2,
                    "title": "Spring Boot Java Engineer duplicate",
                    "url": "https://remotive.com/remote-jobs/java-engineer-1?utm_source=duplicate",
                    "company_name": "One Company",
                    "description": "Develop Java Spring Boot REST APIs for a SaaS platform.",
                    "candidate_required_location": "Worldwide",
                },
            ]})
        return httpx.Response(200, json={"data": []})

    with httpx.Client(transport=httpx.MockTransport(handler)) as client:
        result = discover_opportunities(
            client=client,
            profile_skills=["Java", "Spring Boot"],
            min_fit_score=30,
            max_candidates=20,
        )

    assert len(result["candidates"]) == 1
    assert result["duplicatesRemoved"] == 1


def test_scout_uses_llm_assessment_when_a_valid_response_is_available(monkeypatch):
    monkeypatch.setenv("AIC_SCOUT_ARBEITNOW_ENABLED", "true")
    monkeypatch.setenv("LLM_API_KEY", "test-key")
    monkeypatch.setenv("LLM_DEFAULT_MODEL", "test-model")
    monkeypatch.setattr(
        "app.scout._call_model",
        lambda _system, _user: (
            '{"candidates":['
            '{"sourceKey":"REMOTIVE:101","fitScore":91,"riskScore":12,'
            '"estimatedHours":80,"summary":"Strong Java fit.",'
            '"matchedSkills":["Java","Spring Boot"],"redFlags":[],"recommended":true},'
            '{"sourceKey":"ARBEITNOW:react-contract-engineer-123","fitScore":82,"riskScore":15,'
            '"estimatedHours":64,"summary":"Strong React fit.",'
            '"matchedSkills":["React","TypeScript"],"redFlags":[],"recommended":true}'
            ']}'
        ),
    )
    with _mock_client() as client:
        result = discover_opportunities(
            client=client,
            profile_skills=["Java", "Spring Boot", "React", "TypeScript"],
            min_fit_score=40,
            max_candidates=20,
        )

    assert result["mode"] == "live"
    remotive = next(candidate for candidate in result["candidates"] if candidate["sourceName"] == "REMOTIVE")
    assert remotive["analysis"]["fitScore"] == 91
    assert remotive["analysis"]["provider"] == "llm"



def test_partial_llm_batch_is_explicitly_marked_mixed(monkeypatch):
    monkeypatch.setenv("AIC_SCOUT_ARBEITNOW_ENABLED", "true")
    monkeypatch.setenv("LLM_API_KEY", "test-key")
    monkeypatch.setenv("LLM_DEFAULT_MODEL", "test-model")
    monkeypatch.setattr(
        "app.scout._call_model",
        lambda _system, _user: (
            '{"candidates":[{"sourceKey":"REMOTIVE:101","fitScore":91,'
            '"riskScore":12,"estimatedHours":80,"summary":"Strong Java fit.",'
            '"matchedSkills":["Java","Spring Boot"],"redFlags":[],"recommended":true}]}'
        ),
    )
    with _mock_client() as client:
        result = discover_opportunities(
            client=client,
            profile_skills=["Java", "Spring Boot", "React", "TypeScript"],
            min_fit_score=40,
            max_candidates=20,
        )

    assert result["mode"] == "mixed"
    remotive = next(candidate for candidate in result["candidates"] if candidate["sourceName"] == "REMOTIVE")
    arbeitnow = next(candidate for candidate in result["candidates"] if candidate["sourceName"] == "ARBEITNOW")
    assert remotive["analysis"]["provider"] == "llm"
    assert arbeitnow["analysis"]["provider"] == "deterministic-demo"


def test_scout_endpoint_exposes_discovery_without_enabling_execution(monkeypatch):

    monkeypatch.setattr(
        main,
        "discover_opportunities",
        lambda **_kwargs: {
            "mode": "demo",
            "candidates": [],
            "sources": {"REMOTIVE": {"status": "OK", "count": 0}},
            "duplicatesRemoved": 0,
            "rejected": 0,
        },
    )
    client = TestClient(main.app)

    response = client.post("/v1/scout/discover", json={"profileSkills": ["Java"]})

    assert response.status_code == 200
    assert response.json()["mode"] == "demo"
    assert response.json()["candidates"] == []
    assert response.json()["executionEnabled"] is False


def test_country_eligibility_ineligible_listing_is_not_recommended(monkeypatch):
    monkeypatch.setenv("LLM_API_KEY", "test-key")
    monkeypatch.setenv("LLM_DEFAULT_MODEL", "test-model")
    monkeypatch.delenv("AIC_SCOUT_ARBEITNOW_ENABLED", raising=False)
    captured = {}

    def model(_system, user_prompt):
        captured.update(__import__("json").loads(user_prompt))
        return (
            '{"candidates":[{"sourceKey":"REMOTIVE:101","fitScore":95,'
            '"riskScore":10,"estimatedHours":60,"summary":"Strong fit but country blocked.",'
            '"matchedSkills":["Java","Spring Boot"],"redFlags":["Country not eligible"],'
            '"countryEligibility":"INELIGIBLE","recommended":true}]}'
        )

    monkeypatch.setattr("app.scout._call_model", model)
    with _mock_client() as client:
        result = discover_opportunities(
            client=client,
            profile_skills=["Java", "Spring Boot"],
            country_code="IR",
            min_fit_score=40,
            max_candidates=20,
        )

    assert captured["ownerCountryCode"] == "IR"
    assert result["ownerCountryCode"] == "IR"
    assert result["candidates"] == []
    assert result["rejected"] == 1


def test_arbeitnow_is_disabled_by_default_until_terms_review(monkeypatch):
    monkeypatch.delenv("AIC_SCOUT_ARBEITNOW_ENABLED", raising=False)
    monkeypatch.delenv("LLM_API_KEY", raising=False)
    with _mock_client() as client:
        result = discover_opportunities(
            client=client,
            profile_skills=["Java", "Spring Boot"],
            country_code="IR",
        )

    assert result["sources"]["REMOTIVE"]["status"] == "OK"
    assert result["sources"]["ARBEITNOW"]["status"] == "DISABLED"
    assert result["ownerCountryCode"] == "IR"


def test_llm_json_markdown_fence_is_parsed(monkeypatch):
    monkeypatch.setenv("LLM_API_KEY", "test-key")
    monkeypatch.setenv("LLM_DEFAULT_MODEL", "test-model")
    monkeypatch.delenv("AIC_SCOUT_ARBEITNOW_ENABLED", raising=False)
    monkeypatch.setattr(
        "app.scout._call_model",
        lambda _system, _user: (
            "```json\n"
            '{"candidates":[{"sourceKey":"REMOTIVE:101","fitScore":90,'
            '"riskScore":10,"estimatedHours":50,"summary":"Good match.",'
            '"matchedSkills":["Java","Spring Boot"],"redFlags":[],"recommended":true}]}'
            "\n```"
        ),
    )
    with _mock_client() as client:
        result = discover_opportunities(
            client=client,
            profile_skills=["Java", "Spring Boot"],
            min_fit_score=40,
        )

    assert result["mode"] == "live"
    assert result["candidates"][0]["analysis"]["provider"] == "llm"


def test_hard_scam_signals_override_an_llm_positive_recommendation(monkeypatch):
    monkeypatch.setenv("LLM_API_KEY", "test-key")
    monkeypatch.setenv("LLM_DEFAULT_MODEL", "test-model")
    monkeypatch.delenv("AIC_SCOUT_ARBEITNOW_ENABLED", raising=False)

    def handler(request: httpx.Request) -> httpx.Response:
        if request.url.host == "remotive.com":
            return httpx.Response(200, json={"jobs": [{
                "id": 500,
                "title": "Java Spring Boot Developer",
                "url": "https://remotive.com/remote-jobs/software-dev/java-spring-developer-500",
                "company_name": "Unsafe Example",
                "description": "Build Java Spring Boot APIs. Applicants must pay to apply.",
                "candidate_required_location": "Worldwide",
            }]})
        return httpx.Response(200, json={"data": []})

    monkeypatch.setattr(
        "app.scout._call_model",
        lambda _system, _user: (
            '{"candidates":[{"sourceKey":"REMOTIVE:500","fitScore":99,'
            '"riskScore":1,"estimatedHours":20,"summary":"Good match.",'
            '"matchedSkills":["Java","Spring Boot"],"redFlags":[],"recommended":true}]}'
        ),
    )
    with httpx.Client(transport=httpx.MockTransport(handler)) as client:
        result = discover_opportunities(
            client=client,
            profile_skills=["Java", "Spring Boot"],
            min_fit_score=40,
        )

    assert result["candidates"] == []
    assert result["rejected"] == 1


def test_scout_rejects_nontechnical_role_even_when_description_mentions_profile_skills():
    from app.scout import _candidate

    candidate = _candidate(
        source_name="REMOTIVE",
        external_id=999,
        title="Remote Office Assistant",
        description="Help with administrative operations. Familiarity with JavaScript, React and SQL is a plus.",
        url="https://remotive.com/remote-jobs/software-dev/remote-office-assistant-999",
        company="Example",
        published_at="2026-12-10T10:00:00Z",
        location="Worldwide",
        employment_type="full_time",
        salary=None,
        tags=["All Others"],
        remote=True,
        profile_skills=["Java", "React", "SQL"],
    )

    assert candidate is None


def test_java_skill_does_not_match_the_word_javascript():
    from app.scout import _skill_matches

    assert _skill_matches("Build interfaces with JavaScript and TypeScript.", ["Java"]) == []
    assert _skill_matches("Build services with Java and Spring Boot.", ["Java"]) == ["Java"]


def test_scout_endpoint_accepts_query_parameters_when_request_body_is_empty(monkeypatch):
    captured = {}

    def fake_discover(**kwargs):
        captured.update(kwargs)
        return {
            "mode": "demo",
            "candidates": [],
            "sources": {"REMOTIVE": {"status": "OK", "count": 0}},
            "duplicatesRemoved": 0,
            "rejected": 0,
        }

    monkeypatch.setattr(main, "discover_opportunities", fake_discover)
    client = TestClient(main.app)

    response = client.post(
        "/v1/scout/discover",
        params=[
            ("profileSkills", "Java"),
            ("profileSkills", "Spring Boot"),
            ("countryCode", "IR"),
            ("minFitScore", "45"),
            ("maxCandidates", "40"),
        ],
    )

    assert response.status_code == 200
    assert captured["profile_skills"] == ["Java", "Spring Boot"]
    assert captured["country_code"] == "IR"
    assert captured["min_fit_score"] == 45
    assert captured["max_candidates"] == 40
    assert response.json()["executionEnabled"] is False


def test_core_source_allowlist_overrides_environment_defaults(monkeypatch):
    monkeypatch.setenv("AIC_SCOUT_ARBEITNOW_ENABLED", "false")
    monkeypatch.delenv("LLM_API_KEY", raising=False)
    with _mock_client() as client:
        result = discover_opportunities(
            client=client,
            profile_skills=["Java", "Spring Boot", "React", "TypeScript"],
            min_fit_score=40,
            max_candidates=20,
            enabled_sources=["ARBEITNOW"],
        )
    assert result["sources"]["ARBEITNOW"]["status"] == "OK"
    assert result["sources"]["REMOTIVE"]["status"] == "DISABLED"
    assert {candidate["sourceName"] for candidate in result["candidates"]} == {"ARBEITNOW"}


def test_scout_collects_himalayas_and_remoteok_with_required_attribution(monkeypatch):
    monkeypatch.delenv("LLM_API_KEY", raising=False)

    def handler(request: httpx.Request) -> httpx.Response:
        if request.url.host == "himalayas.app":
            return httpx.Response(200, json={"jobs": [{
                "guid": "https://himalayas.app/companies/example/jobs/java-spring-developer",
                "applicationLink": "https://himalayas.app/companies/example/jobs/java-spring-developer",
                "title": "Java Spring Boot Developer",
                "companyName": "Example Systems",
                "description": "Build Java Spring Boot REST APIs with PostgreSQL and Docker.",
                "locationRestrictions": ["Worldwide"],
                "timezoneRestrictions": [],
                "expiryDate": 1799700000,
                "pubDate": 1799650000,
                "employmentType": "Contract",
                "categories": ["Software Development"],
                "pubDate": "2026-12-11T10:00:00Z",
            }]})
        if request.url.host == "remoteok.com":
            return httpx.Response(200, json=[{"legal": "Credit Remote OK and link to each job."}, {
                "id": "9001",
                "position": "React TypeScript Frontend Developer",
                "company": "Example UI",
                "description": "Build a React TypeScript frontend and integrate REST APIs.",
                "url": "https://remoteok.com/remote-jobs/react-typescript-frontend-developer-9001",
                "apply_url": "https://remoteok.com/remote-jobs/react-typescript-frontend-developer-9001",
                "tags": ["react", "typescript"],
                "date": "2026-12-11T10:00:00Z",
                "location": "Worldwide",
            }])
        return httpx.Response(404)

    with httpx.Client(transport=httpx.MockTransport(handler)) as client:
        result = discover_opportunities(
            client=client,
            profile_skills=["Java", "Spring Boot", "React", "TypeScript"],
            min_fit_score=30,
            max_candidates=20,
            enabled_sources=["HIMALAYAS", "REMOTEOK"],
        )

    assert {item["sourceName"] for item in result["candidates"]} == {"HIMALAYAS", "REMOTEOK"}
    for item in result["candidates"]:
        assert item["metadata"]["attributionRequired"] is True
        assert item["metadata"]["applicationLink"].startswith("https://")
    himalayas = next(item for item in result["candidates"] if item["sourceName"] == "HIMALAYAS")
    assert himalayas["metadata"]["countryEligibility"] == "ELIGIBLE"
    assert himalayas["publishedAt"] is not None
