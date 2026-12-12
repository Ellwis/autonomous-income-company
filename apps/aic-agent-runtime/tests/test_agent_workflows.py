from decimal import Decimal

import pytest

from app.agent_workflows import execute_agent_workflow


def message(workflow: str, agent: str, payload: dict) -> dict:
    return {
        "schemaVersion": "1.0",
        "messageId": "message-1",
        "correlationId": "correlation-1",
        "agentKey": agent,
        "agentVersion": 1,
        "workflowKey": workflow,
        "config": {},
        "input": payload,
    }


def test_specialists_use_distinct_workflows_and_typed_outputs():
    ceo = execute_agent_workflow(message("CEO_PLANNING", "CEO_AGENT", {"goal": "Find a legal software service"}))
    finance = execute_agent_workflow(message("FINANCE_ANALYSIS", "FINANCE_AGENT", {
        "currency": "USD",
        "records": [
            {"type": "INCOME", "currency": "USD", "amount": "20.10"},
            {"type": "EXPENSE", "currency": "USD", "amount": "3.05"},
        ],
    }))

    assert ceo["result"]["nextActions"][0]["owner"] == "OPPORTUNITY_SCOUT_AGENT"
    assert finance["result"]["summary"]["recordedNet"] == "17.05"
    assert ceo["workflowKey"] != finance["workflowKey"]


def test_verification_holds_when_evidence_is_incomplete():
    result = execute_agent_workflow(message("EVIDENCE_VERIFICATION", "VERIFICATION_AGENT", {
        "evidence": {"officialTermsReviewed": True, "payoutEvidenceVerified": False,
                     "countryEligible": True, "capitalRequirementChecked": True, "riskScore": 10}
    }))

    assert result["result"]["decision"] == "HOLD"
    assert result["result"]["checks"][1]["passed"] is False


def test_execution_specialist_never_performs_external_side_effects():
    result = execute_agent_workflow(message("APPROVAL_GATED_EXECUTION", "EXECUTION_AGENT", {
        "approvalReference": "approval-123"
    }))

    assert result["result"]["status"] == "BLOCKED"
    assert result["result"]["sideEffectsPerformed"] is False


def test_unknown_workflow_is_rejected():
    with pytest.raises(ValueError, match="Unknown agent workflow"):
        execute_agent_workflow(message("UNREGISTERED", "UNKNOWN", {}))


def test_strategy_scoring_uses_versioned_automatic_learning_profile():
    from app.agent_workflows import execute_agent_workflow

    result = execute_agent_workflow({
        "messageId": "learning-test",
        "correlationId": "learning-test",
        "agentKey": "STRATEGY_AGENT",
        "agentVersion": 1,
        "workflowKey": "STRATEGY_SCORING",
        "config": {
            "learningProfile": {
                "profileVersion": 3,
                "strategyWeights": {"fit": 0.55, "risk": 0.45, "effortPenalty": 25},
                "rules": ["Prioritize lower-risk opportunities."],
            }
        },
        "input": {"candidates": [{"id": "a", "fitScore": 90, "riskScore": 80, "estimatedHours": 10}]},
    })

    assert result["result"]["learningProfileVersion"] == 3
    assert result["result"]["weightsApplied"]["fit"] == 0.55
    assert result["result"]["weightsApplied"]["risk"] == 0.45


def test_learning_profile_makes_discovery_and_evidence_gates_more_conservative():
    from app.agent_workflows import execute_agent_workflow

    base = {
        "messageId": "bounded-learning",
        "correlationId": "bounded-learning",
        "agentVersion": 1,
        "config": {"learningProfile": {"profileVersion": 4,
            "strategyWeights": {"fit": 0.55, "risk": 0.45, "effortPenalty": 25},
            "rules": ["Prioritize lower-risk opportunities and require stronger evidence before recommending execution."]}},
    }
    discovery = execute_agent_workflow({**base, "agentKey": "OPPORTUNITY_SCOUT_AGENT", "workflowKey": "OPPORTUNITY_DISCOVERY",
        "input": {"countryCode": "IR", "profileSkills": ["Java"], "maxCandidates": 80}})
    assert discovery["result"]["searchPlan"]["maxCandidates"] == 20
    assert discovery["result"]["learningProfileVersion"] == 4

    verification = execute_agent_workflow({**base, "agentKey": "VALIDATION_AGENT", "workflowKey": "EVIDENCE_VERIFICATION",
        "input": {"evidence": {"officialTermsReviewed": True, "payoutEvidenceVerified": True,
            "countryEligible": True, "capitalRequirementChecked": True, "riskScore": 55}}})
    assert verification["result"]["riskThreshold"] == 50
    assert verification["result"]["decision"] == "HOLD"
