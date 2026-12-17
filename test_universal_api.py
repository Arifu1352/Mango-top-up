import httpx
from types import SimpleNamespace as NS
from app.universal_api import SupplierClient, render, dig, validate_base_url
import pytest


def sup(**kw):
    d = dict(base_url="https://sup.example.com/api", auth_type="bearer", timeout_s=5, max_retries=2)
    d.update(kw)
    return NS(**d)


def cfg(**kw):
    d = dict(method="POST", path="/order", headers={}, body_template={"pid": "{{supplier_product_id}}", "uid": "{{player_uid}}"},
             response_map={"success": {"path": "status", "equals": "ok"}, "fields": {"supplier_order_id": "data.id"}},
             error_map={"definitive": [{"path": "code", "in": ["NO_BALANCE"]}]})
    d.update(kw)
    return NS(**d)


def client(handler, **kw):
    return SupplierClient(sup(**kw), {"token": "TKN"}, transport=httpx.MockTransport(handler))


def test_render_and_dig():
    assert render({"a": "{{x}}", "b": "id-{{x}}"}, {"x": 5}) == {"a": 5, "b": "id-5"}
    assert dig({"a": [{"b": 1}]}, "a.0.b") == 1


def test_success_sends_auth_and_body():
    seen = {}

    def h(req):
        seen["auth"] = req.headers["authorization"]; seen["body"] = req.content
        return httpx.Response(200, json={"status": "ok", "data": {"id": "S-1"}})
    out = client(h).call(cfg(), {"supplier_product_id": "P9", "player_uid": "123"}, idempotent=False)
    assert out.status == "ok" and out.fields["supplier_order_id"] == "S-1"
    assert seen["auth"] == "Bearer TKN" and b"P9" in seen["body"]


def test_order_call_never_retried_on_5xx_and_is_ambiguous():
    calls = []

    def h(req):
        calls.append(1); return httpx.Response(502)
    out = client(h).call(cfg(), {}, idempotent=False)
    assert out.status == "ambiguous" and len(calls) == 1


def test_timeout_is_ambiguous():
    def h(req):
        raise httpx.ReadTimeout("slow")
    assert client(h).call(cfg(), {}, idempotent=False).status == "ambiguous"


def test_connect_error_is_safe_rejection():
    def h(req):
        raise httpx.ConnectError("down")
    assert client(h).call(cfg(), {}, idempotent=False).status == "rejected"


def test_definitive_rejection_and_unknown_failure():
    r1 = client(lambda r: httpx.Response(200, json={"status": "fail", "code": "NO_BALANCE"}))
    assert r1.call(cfg(), {}, False).status == "rejected"
    r2 = client(lambda r: httpx.Response(200, json={"status": "fail", "code": "WEIRD"}))
    assert r2.call(cfg(), {}, False).status == "ambiguous"


def test_safe_calls_retry():
    n = []

    def h(req):
        n.append(1)
        return httpx.Response(500) if len(n) < 3 else httpx.Response(200, json={"status": "ok", "data": {"id": "1"}})
    assert client(h).call(cfg(method="GET", body_template=None), {}, idempotent=True).status == "ok"


def test_ssrf_guard():
    for bad in ("http://example.com", "https://127.0.0.1", "https://10.0.0.5", "https://localhost"):
        with pytest.raises(ValueError):
            validate_base_url(bad)
    validate_base_url("https://supplier.example.com")
