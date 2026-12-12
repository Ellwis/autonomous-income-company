import httpx

from app.scout import discover_opportunities


def test_public_bounty_discovery_filters_and_preserves_unverified_reward():
    base = {
        "title": "Bounty: React documentation (15 USDC)",
        "state": "open",
        "html_url": "https://github.com/acme/ui/issues/1",
        "body": "Write installation documentation for the React dashboard.",
        "assignees": [],
    }

    def mock(request):
        assert request.method == "GET"
        assert request.url.host == "api.github.com"
        return httpx.Response(200, json={"items": [
            base,
            {**base, "html_url": "https://github.com/acme/ui/issues/2", "title": "React documentation"},
            {**base, "html_url": "https://github.com/acme/ui/issues/3", "body": "Find a vulnerability and write an exploit."},
            {**base, "html_url": "https://example.com/acme/ui/issues/4"},
            {**base, "html_url": "https://github.com/acme/ui/issues/5", "assignees": [{"id": 2}]},
            {**base, "html_url": "https://github.com/acme/ui/issues/6", "body": "Write React documentation. Claim the task on-chain first."},
            {**base, "html_url": "https://github.com/acme/ui/issues/7", "body": "Write React documentation and use SIC_MAINNET=true to claim."},
        ]})

    with httpx.Client(transport=httpx.MockTransport(mock)) as client:
        result = discover_opportunities(client=client, enabled_sources=["GITHUB_BOUNTIES"], profile_skills=["React"])

    assert result["status"] == "COMPLETED"
    assert result["mode"] == "evidence"
    assert len(result["candidates"]) == 1
    candidate = result["candidates"][0]
    assert candidate["sourceUrl"] == base["html_url"]
    assert candidate["metadata"]["advertisedReward"] == "15 USDC"
    assert candidate["metadata"]["payoutStatus"] == "UNVERIFIED"
    assert candidate["analysis"]["countryEligibility"] == "UNKNOWN"
    assert candidate["analysis"]["humanReviewRequired"] is True
    assert result["executionEnabled"] is False
