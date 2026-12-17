import hmac, hashlib, json
from fastapi.testclient import TestClient
from app.main import app


def login(c):
    r = c.post("/api/admin/login", json={"email": "admin@example.com", "password": "TestPassword123"})
    assert r.status_code == 200
    return {"Authorization": "Bearer " + r.json()["token"]}


def test_full_admin_flow(db):
    with TestClient(app) as c:
        # (db fixture reset tables; startup recreates admin only if none exists)
        from app import models as m
        from app.db import SessionLocal
        from app.security import hash_password
        with SessionLocal() as s:
            if not s.query(m.Admin).first():
                s.add(m.Admin(email="admin@example.com", password_hash=hash_password("TestPassword123"), role="superadmin")); s.commit()
        assert c.post("/api/admin/login", json={"email": "admin@example.com", "password": "bad-password"}).status_code == 401
        H = login(c)
        assert c.get("/api/admin/stats").status_code == 401
        r = c.post("/api/admin/suppliers", headers=H, json={
            "name": "S1", "base_url": "https://s1.example.com", "auth_type": "bearer",
            "credentials": {"token": "SUPERSECRETTOKEN"}, "webhook_secret": "whsec"})
        assert r.status_code == 200
        sid = r.json()["id"]
        assert "SUPERSECRETTOKEN" not in r.text                       # masked
        assert "SUPERSECRETTOKEN" not in c.get("/api/admin/suppliers", headers=H).text
        assert c.post("/api/admin/suppliers", headers=H, json={"name": "bad", "base_url": "http://127.0.0.1"}).status_code == 400
        # webhook: bad signature rejected
        body = json.dumps({"event_id": "e1", "supplier_order_id": "X", "status": "DONE"}).encode()
        assert c.post(f"/api/webhooks/{sid}", content=body, headers={"X-Signature": "nope"}).status_code == 401
        sig = hmac.new(b"whsec", body, hashlib.sha256).hexdigest()
        assert c.post(f"/api/webhooks/{sid}", content=body, headers={"X-Signature": sig}).json()["status"] == "ok"
        assert c.post(f"/api/webhooks/{sid}", content=body, headers={"X-Signature": sig}).json()["status"] == "duplicate"
        # customer flow
        t = c.post("/api/auth/register", json={"email": "cust@example.com", "password": "Passw0rd123"}).json()["token"]
        U = {"Authorization": "Bearer " + t}
        assert c.get("/api/admin/stats", headers=U).status_code == 403   # customers can't use admin
        tx = c.post("/api/wallet/topup-request", headers=U, json={"method": "bkash", "amount": "100", "trx_id": "ABC123XYZ"}).json()
        assert c.post("/api/wallet/topup-request", headers=U, json={"method": "bkash", "amount": "100", "trx_id": "abc123xyz"}).status_code == 409
        assert c.post(f"/api/admin/payments/{tx['id']}/verify?approve=true", headers=H).status_code == 200
        assert c.post(f"/api/admin/payments/{tx['id']}/verify?approve=true", headers=H).status_code == 409
        assert c.get("/api/wallet", headers=U).json()["balance"] == "100.00"
        assert len(c.get("/api/admin/audit-logs", headers=H).json()) > 0
