from app.main import ProjectInput, analyze_project


def test_demo_analyzer_returns_bounded_scores_and_scope():
    result = analyze_project(ProjectInput(
        title="Spring Boot REST API",
        description="Build a Spring Boot Java REST API with PostgreSQL, authentication and tests.",
        skills=["Java", "Spring Boot"],
    ))

    analysis = result["analysis"]
    assert 0 <= analysis["fitScore"] <= 100
    assert 0 <= analysis["riskScore"] <= 100
    assert 1 <= analysis["complexity"] <= 5
    assert analysis["estimatedHours"] > 0
    assert "backend" in analysis["skills"]


def test_proposal_mode_returns_a_draft_not_a_submission():
    result = analyze_project(ProjectInput(
        title="Next.js dashboard",
        description="Build an admin dashboard with React, Next.js and TypeScript.",
    ), "proposal")

    assert result["proposal"]
    assert result["mode"] == "demo"
    assert "proposal" in result
