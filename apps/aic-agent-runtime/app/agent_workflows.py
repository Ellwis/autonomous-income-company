from __future__ import annotations

from decimal import Decimal, InvalidOperation
from typing import Any, Callable


def _ceo_planning(data: dict[str, Any]) -> dict[str, Any]:
    goal = str(data.get("goal", "")).strip()
    if not goal:
        raise ValueError("CEO planning requires a goal")
    return {
        "plan": f"Coordinate a bounded plan for: {goal}",
        "nextActions": [
            {"owner": "OPPORTUNITY_SCOUT_AGENT", "action": "Find relevant, permitted opportunities"},
            {"owner": "RESEARCH_AGENT", "action": "Collect evidence and record source provenance"},
            {"owner": "STRATEGY_AGENT", "action": "Compare expected value, risk and effort"},
        ],
        "approvalRequired": True,
    }


def _opportunity_discovery(data: dict[str, Any]) -> dict[str, Any]:
    skills = [str(item).strip() for item in data.get("profileSkills", []) if str(item).strip()]
    country = str(data.get("countryCode", "IR")).upper()
    return {
        "searchPlan": {
            "approvedSourcesOnly": True,
            "countryCode": country,
            "skillFilters": skills[:40],
            "maxCandidates": min(100, max(1, int(data.get("maxCandidates", 30)))),
        },
        "candidates": [],
        "executionEnabled": False,
        "note": "This specialist produces a discovery plan; approved connectors perform retrieval.",
    }


def _research_synthesis(data: dict[str, Any]) -> dict[str, Any]:
    sources = data.get("sources", [])
    if not isinstance(sources, list):
        raise ValueError("Research sources must be a list")
    normalized = [
        {"url": str(item.get("url", "")), "publisher": str(item.get("publisher", "")),
         "claim": str(item.get("claim", "")), "observedAt": item.get("observedAt")}
        for item in sources if isinstance(item, dict)
    ]
    gaps = []
    if not normalized:
        gaps.append("No source evidence was supplied.")
    if not any(item["url"].startswith("https://") for item in normalized):
        gaps.append("No HTTPS source URL is available for provenance review.")
    return {
        "subject": str(data.get("subject", "")),
        "findings": normalized,
        "evidenceGaps": gaps,
        "sourceCount": len(normalized),
        "recommendation": "Verify claims against primary sources before making a decision.",
    }


def _evidence_verification(data: dict[str, Any]) -> dict[str, Any]:
    evidence = data.get("evidence", {})
    if not isinstance(evidence, dict):
        raise ValueError("Verification evidence must be an object")
    checks = {
        "officialTermsReviewed": bool(evidence.get("officialTermsReviewed")),
        "payoutEvidenceVerified": bool(evidence.get("payoutEvidenceVerified")),
        "countryEligible": bool(evidence.get("countryEligible")),
        "capitalRequirementChecked": bool(evidence.get("capitalRequirementChecked")),
    }
    risk = min(100, max(0, int(evidence.get("riskScore", 100))))
    passed = all(checks.values()) and risk < 60
    return {
        "decision": "PASS" if passed else "HOLD",
        "checks": [{"name": key, "passed": value} for key, value in checks.items()],
        "riskScore": risk,
        "reason": "Evidence gates passed." if passed else "Missing evidence or elevated risk requires owner review.",
    }


def _strategy_scoring(data: dict[str, Any]) -> dict[str, Any]:
    candidates = data.get("candidates", [])
    if not isinstance(candidates, list):
        raise ValueError("Strategy candidates must be a list")
    ranked = []
    for candidate in candidates:
        if not isinstance(candidate, dict):
            continue
        fit = min(100, max(0, int(candidate.get("fitScore", 0))))
        risk = min(100, max(0, int(candidate.get("riskScore", 100))))
        hours = max(1.0, float(candidate.get("estimatedHours", 1)))
        score = round((fit * 0.65) + ((100 - risk) * 0.35) - min(20, hours / 10), 2)
        ranked.append({"candidateId": candidate.get("id"), "score": score, "fitScore": fit,
                       "riskScore": risk, "estimatedHours": hours})
    ranked.sort(key=lambda item: item["score"], reverse=True)
    return {"rankedCandidates": ranked, "strategy": "risk_adjusted_fit_per_effort"}


def _approval_gated_execution(data: dict[str, Any]) -> dict[str, Any]:
    return {
        "status": "BLOCKED",
        "reason": "External execution is disabled in Phase 1. Owner approval alone does not enable an execution connector.",
        "approvalReference": data.get("approvalReference"),
        "sideEffectsPerformed": False,
    }


def _engineering_plan(data: dict[str, Any]) -> dict[str, Any]:
    issue = data.get("issue", {})
    if not isinstance(issue, dict):
        raise ValueError("Engineering issue must be an object")
    title = str(issue.get("title", "Unspecified engineering issue"))
    return {
        "changePlan": f"Investigate and implement a minimal, reversible fix for: {title}",
        "testPlan": ["Add a failing regression test", "Implement the smallest safe change",
                     "Run focused tests", "Run the full regression suite"],
        "risks": ["No production deployment", "Owner review required before merge or release"],
        "filesModified": [],
    }


def _marketing_draft(data: dict[str, Any]) -> dict[str, Any]:
    product = str(data.get("product", "")).strip()
    audience = str(data.get("audience", "")).strip()
    if not product or not audience:
        raise ValueError("Marketing drafts require a product and audience")
    return {
        "brief": f"Explain the value of {product} clearly to {audience}.",
        "drafts": [
            {"channel": "website", "copy": f"{product}: a practical solution designed for {audience}."},
            {"channel": "social", "copy": f"Looking for a better way to solve this? Explore how {product} can help {audience}."},
        ],
        "published": False,
    }


def _finance_analysis(data: dict[str, Any]) -> dict[str, Any]:
    records = data.get("records", [])
    currency = str(data.get("currency", "USD")).upper()
    if not isinstance(records, list):
        raise ValueError("Finance records must be a list")
    income = Decimal("0")
    expenses = Decimal("0")
    for record in records:
        if not isinstance(record, dict) or str(record.get("currency", currency)).upper() != currency:
            continue
        try:
            amount = Decimal(str(record.get("amount", "0")))
        except InvalidOperation:
            continue
        if record.get("type") == "INCOME":
            income += amount
        elif record.get("type") == "EXPENSE":
            expenses += amount
    return {
        "summary": {
            "currency": currency,
            "recordedIncome": str(income),
            "recordedExpenses": str(expenses),
            "recordedNet": str(income - expenses),
        },
        "warnings": ["Only supplied records are included; this is not a bank or wallet balance."],
        "moneyMoved": False,
    }


def _outcome_learning(data: dict[str, Any]) -> dict[str, Any]:
    outcome = data.get("outcome", {})
    if not isinstance(outcome, dict):
        raise ValueError("Learning outcome must be an object")
    lessons = [str(item)[:500] for item in outcome.get("lessons", []) if str(item).strip()]
    return {
        "lessons": lessons[:20],
        "memoryCandidates": [
            {"memoryType": "STRATEGY_PERFORMANCE", "summary": lesson, "content": {"lesson": lesson}}
            for lesson in lessons[:10]
        ],
        "automaticMemoryWrite": False,
    }


def _security_review(data: dict[str, Any]) -> dict[str, Any]:
    context = data.get("context", {})
    if not isinstance(context, dict):
        raise ValueError("Security context must be an object")
    flags = [str(item) for item in context.get("riskFlags", [])]
    if context.get("externalSideEffects"):
        flags.append("External side effects are requested.")
    if context.get("privateKeyPresent"):
        flags.append("Potential private-key material must not be stored or forwarded.")
    level = "HIGH" if flags else "LOW"
    return {
        "riskLevel": level,
        "findings": flags,
        "recommendation": "Block and request owner review." if flags else "No supplied high-risk indicator was detected.",
        "permissionChangesAllowed": False,
    }


WORKFLOWS: dict[str, Callable[[dict[str, Any]], dict[str, Any]]] = {
    "CEO_PLANNING": _ceo_planning,
    "OPPORTUNITY_DISCOVERY": _opportunity_discovery,
    "RESEARCH_SYNTHESIS": _research_synthesis,
    "EVIDENCE_VERIFICATION": _evidence_verification,
    "STRATEGY_SCORING": _strategy_scoring,
    "APPROVAL_GATED_EXECUTION": _approval_gated_execution,
    "ENGINEERING_PLAN": _engineering_plan,
    "MARKETING_DRAFT": _marketing_draft,
    "FINANCE_ANALYSIS": _finance_analysis,
    "OUTCOME_LEARNING": _outcome_learning,
    "SECURITY_REVIEW": _security_review,
}


def execute_agent_workflow(message: dict[str, Any]) -> dict[str, Any]:
    workflow_key = str(message.get("workflowKey", ""))
    handler = WORKFLOWS.get(workflow_key)
    if handler is None:
        raise ValueError(f"Unknown agent workflow: {workflow_key}")
    input_data = message.get("input", {})
    if not isinstance(input_data, dict):
        raise ValueError("Agent message input must be an object")
    result = handler(input_data)
    return {
        "messageId": message.get("messageId"),
        "correlationId": message.get("correlationId"),
        "agentKey": message.get("agentKey"),
        "agentVersion": message.get("agentVersion"),
        "workflowKey": workflow_key,
        "status": "SUCCEEDED",
        "mode": "deterministic-specialist",
        "result": result,
    }
