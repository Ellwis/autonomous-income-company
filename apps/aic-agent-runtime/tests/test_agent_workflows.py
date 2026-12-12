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
