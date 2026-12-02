from app.preferences import DemoExtractor
from app.schemas import ExtractionRequest


def test_explicit_service_exclusion_removes_an_older_exception():
    request = ExtractionRequest(message="Do not recommend service companies anymore.", version=1, context=[], rules=[{
        "field": "COMPANY_TYPE", "strength": "CONDITIONAL", "values": ["SERVICE"],
        "compensation": {"amount": "50000", "currency": "INR", "period": "MONTHLY", "kind": "STIPEND"},
    }])
    result = DemoExtractor().extract(request)
    assert not result.clarifications
    assert [(op.kind, op.rule.strength, op.rule.values) for op in result.operations] == [
        ("REMOVE", "CONDITIONAL", ["SERVICE"]), ("ADD", "EXCLUDED", ["SERVICE"]),
    ]


def test_named_company_exclusion_keeps_company_category_unaffected():
    result = DemoExtractor().extract(ExtractionRequest(message="Exclude employer Example Labs.", version=0, rules=[], context=[]))
    assert len(result.operations) == 1
    assert result.operations[0].rule.field == "COMPANY"
    assert result.operations[0].rule.values == ["example labs"]
