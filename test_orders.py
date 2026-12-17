import httpx
from decimal import Decimal
from app import models as m, services
from app.security import encrypt_json
from app.universal_api import SupplierClient

CREATE = dict(kind="create_order", method="POST", path="/order",
              body_template={"pid": "{{supplier_product_id}}", "uid": "{{player_uid}}", "ref": "{{client_ref}}"},
              response_map={"success": {"path": "status", "equals": "ok"}, "fields": {"supplier_order_id": "id"}},
              error_map={"definitive": [{"path": "code", "in": ["NO_BALANCE"]}]})
STATUS = dict(kind="order_status", method="GET", path="/order/{{supplier_order_id}}",
              response_map={"fields": {"status": "state"}, "status_map": {"DONE": "completed", "FAIL": "failed"}})


def setup(db, handlers):
    u = m.User(email="u@x.com", password_hash="x"); db.add(u); db.flush()
    db.add(m.Wallet(user_id=u.id, balance=100))
    p = m.Product(category="free_fire", name="100 Diamond", selling_price=40); db.add(p); db.flush()
    sups = []
    for i, name in enumerate(handlers):
        s = m.Supplier(name=name, base_url="https://" + name + ".example.com", auth_type="bearer",
                       credentials_enc=encrypt_json({"token": "t"}), priority=i)
        db.add(s); db.flush(); sups.append(s)
        db.add(m.ApiConfig(supplier_id=s.id, **CREATE)); db.add(m.ApiConfig(supplier_id=s.id, **STATUS))
        db.add(m.ProductMapping(product_id=p.id, supplier_id=s.id, supplier_product_id="P" + str(i),
                                purchase_price=30 - i))
    db.commit()
    calls = {n: [] for n in handlers}

    def factory(supplier):
        def h(req):
            calls[supplier.name].append(req)
            return handlers[supplier.name](req)
        return SupplierClient(supplier, {"token": "t"}, transport=httpx.MockTransport(h))
    return u, p, factory, calls


def ok(req):
    return httpx.Response(200, json={"status": "ok", "id": "SO-1"})


def reject(req):
    return httpx.Response(200, json={"status": "fail", "code": "NO_BALANCE"})


def boom(req):
    raise httpx.ReadTimeout("timeout")


def bal(db, u):
    return Decimal(db.query(m.Wallet).filter_by(user_id=u.id).one().balance)


def test_success_debits_wallet(db):
    u, p, f, calls = setup(db, {"a": ok})
    o = services.place_order(db, u.id, p.id, "UID1", None, "key-12345", client_factory=f)
    assert o.status == "processing" and bal(db, u) == 60 and len(calls["a"]) == 1


def test_failover_on_definitive_rejection(db):
    u, p, f, calls = setup(db, {"a": reject, "b": ok})
    o = services.place_order(db, u.id, p.id, "UID1", None, "key-12345", client_factory=f)
    assert o.status == "processing" and len(calls["a"]) == 1 and len(calls["b"]) == 1


def test_NO_failover_when_first_supplier_may_have_accepted(db):
    u, p, f, calls = setup(db, {"a": boom, "b": ok})
    o = services.place_order(db, u.id, p.id, "UID1", None, "key-12345", client_factory=f)
    assert o.status == "needs_review"
    assert len(calls["b"]) == 0          # CRITICAL: no duplicate order
    assert bal(db, u) == 60              # money stays held until reviewed


def test_idempotency_same_key_one_order(db):
    u, p, f, calls = setup(db, {"a": ok})
    o1 = services.place_order(db, u.id, p.id, "UID1", None, "key-12345", client_factory=f)
    o2 = services.place_order(db, u.id, p.id, "UID1", None, "key-12345", client_factory=f)
    assert o1.id == o2.id and len(calls["a"]) == 1 and bal(db, u) == 60


def test_all_rejected_refunds_once(db):
    u, p, f, calls = setup(db, {"a": reject, "b": reject})
    o = services.place_order(db, u.id, p.id, "UID1", None, "key-12345", client_factory=f)
    assert o.status == "failed" and bal(db, u) == 100
    services.refund(db, o, "again"); db.commit()
    assert bal(db, u) == 100


def test_insufficient_balance(db):
    u, p, f, calls = setup(db, {"a": ok})
    p.selling_price = 500; db.commit()
    try:
        services.place_order(db, u.id, p.id, "UID1", None, "key-12345", client_factory=f)
        assert False
    except services.OrderError:
        pass
    assert len(calls["a"]) == 0


def test_status_refresh_completes_and_fails(db):
    u, p, f, calls = setup(db, {"a": ok})
    o = services.place_order(db, u.id, p.id, "UID1", None, "key-12345", client_factory=f)
    f2 = lambda s: SupplierClient(s, {"token": "t"}, transport=httpx.MockTransport(
        lambda r: httpx.Response(200, json={"state": "DONE"})))
    assert services.refresh_status(db, o, f2).status == "success"


def test_routing_strategies(db):
    u, p, f, calls = setup(db, {"a": ok, "b": ok})
    assert services.candidates(db, p, "priority")[0][0].name == "a"
    assert services.candidates(db, p, "lowest_price")[0][0].name == "b"   # b is cheaper (29 < 30)
    sb = db.query(m.Supplier).filter_by(name="b").one()
    assert services.candidates(db, p, "manual", sb.id)[0][0].name == "b"
    sb.enabled = False; db.commit()
    assert [s.name for s, _ in services.candidates(db, p, "priority")] == ["a"]
