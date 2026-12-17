"""MANGO BD API MANAGER - FastAPI backend."""
import hashlib, json, os
from decimal import Decimal
from typing import Optional
from fastapi import Depends, FastAPI, Header, HTTPException, Request
from fastapi.middleware.cors import CORSMiddleware
from pydantic import BaseModel, EmailStr, Field
from sqlalchemy import func, select
from sqlalchemy.exc import IntegrityError
from sqlalchemy.orm import Session

from . import models as m, services
from .db import SessionLocal, engine, get_db
from .ratelimit import limiter
from .security import (decode_token, decrypt_json, encrypt_json, hash_password, make_token,
                       masked_credentials, verify_password, verify_signature)
from .universal_api import validate_base_url

app = FastAPI(title="MANGO BD API MANAGER", docs_url="/docs" if os.environ.get("ENV") != "production" else None)
app.add_middleware(CORSMiddleware,
                   allow_origins=[o for o in os.environ.get("CORS_ORIGINS", "").split(",") if o],
                   allow_methods=["GET", "POST", "PATCH", "DELETE"],
                   allow_headers=["Authorization", "Content-Type", "Idempotency-Key"])


@app.middleware("http")
async def security_headers(request: Request, call_next):
    resp = await call_next(request)
    resp.headers["X-Content-Type-Options"] = "nosniff"
    resp.headers["X-Frame-Options"] = "DENY"
    resp.headers["Referrer-Policy"] = "no-referrer"
    if os.environ.get("ENV") == "production":
        resp.headers["Strict-Transport-Security"] = "max-age=31536000; includeSubDomains"
    return resp


@app.on_event("startup")
def startup():
    m.Base.metadata.create_all(engine)  # dev convenience; use database/schema.sql in production
    email, pw = os.environ.get("ADMIN_EMAIL"), os.environ.get("ADMIN_PASSWORD")
    if email and pw:
        with SessionLocal() as db:
            if not db.scalar(select(m.Admin).limit(1)):
                db.add(m.Admin(email=email.lower(), password_hash=hash_password(pw), role="superadmin"))
                db.commit()


# ---------- auth helpers ----------
def current(authorization: str = Header(default="")):
    if not authorization.startswith("Bearer "):
        raise HTTPException(401, "Not authenticated")
    try:
        return decode_token(authorization[7:])
    except Exception:
        raise HTTPException(401, "Invalid or expired token")


def user_only(c=Depends(current)):
    if c["role"] != "user":
        raise HTTPException(403, "Customer account required")
    return int(c["sub"])


def admin_roles(*roles):
    def dep(c=Depends(current)):
        if c["role"] not in roles:
            raise HTTPException(403, "Insufficient role")
        return c
    return dep


ANY_ADMIN = admin_roles("superadmin", "manager", "support")
MANAGER = admin_roles("superadmin", "manager")
SUPER = admin_roles("superadmin")


def audit(db, actor, action, target="", meta=None, request: Request = None):
    db.add(m.AuditLog(actor=str(actor), action=action, target=str(target), meta=meta or {},
                      ip=request.client.host if request and request.client else None))
    db.commit()


def reload_tx(db, tx):
    return db.get(m.Transaction, tx.id)


# ---------- schemas ----------
class Cred(BaseModel):
    email: EmailStr
    password: str = Field(min_length=8, max_length=128)
    name: Optional[str] = None
    phone: Optional[str] = None


class SupplierIn(BaseModel):
    name: str = Field(min_length=2, max_length=120)
    base_url: str
    auth_type: str = "none"
    credentials: dict = {}
    webhook_secret: Optional[str] = None
    priority: int = 100
    timeout_s: float = 15
    max_retries: int = 2


class ConfigIn(BaseModel):
    kind: str
    method: str = "GET"
    path: str
    headers: dict = {}
    body_template: Optional[dict] = None
    response_map: dict = {}
    error_map: dict = {}


class ProductIn(BaseModel):
    category: str
    name: str
    selling_price: Decimal = Field(gt=0)


class MappingIn(BaseModel):
    supplier_id: int
    supplier_product_id: str
    purchase_price: Optional[Decimal] = None


class OrderIn(BaseModel):
    product_id: int
    player_uid: str = Field(min_length=3, max_length=64, pattern=r"^[A-Za-z0-9_\-#]+$")
    server_id: Optional[str] = Field(default=None, max_length=64)
    strategy: str = "priority"
    supplier_id: Optional[int] = None


class TopupIn(BaseModel):
    method: str = Field(pattern="^(bkash|nagad|rocket)$")
    amount: Decimal = Field(gt=0)
    trx_id: str = Field(min_length=6, max_length=64, pattern=r"^[A-Za-z0-9]+$")
    sender: Optional[str] = None


KINDS = {"products", "create_order", "order_status", "balance", "uid_validate"}


# ---------- public / customer ----------
@app.get("/health")
def health():
    return {"ok": True}


@app.post("/api/auth/register", dependencies=[Depends(limiter(10))])
def register(body: Cred, db: Session = Depends(get_db)):
    u = m.User(email=body.email.lower(), name=body.name, phone=body.phone,
               password_hash=hash_password(body.password))
    db.add(u)
    try:
        db.flush()
        db.add(m.Wallet(user_id=u.id, balance=0))
        db.commit()
    except IntegrityError:
        db.rollback()
        raise HTTPException(409, "Email already registered")
    return {"token": make_token(str(u.id), "user")}


@app.post("/api/auth/login", dependencies=[Depends(limiter(10))])
def login(body: Cred, db: Session = Depends(get_db)):
    u = db.scalar(select(m.User).where(m.User.email == body.email.lower()))
    if not u or not u.is_active or not verify_password(body.password, u.password_hash):
        raise HTTPException(401, "Wrong email or password")
    return {"token": make_token(str(u.id), "user")}


@app.get("/api/products")
def products(db: Session = Depends(get_db)):
    rows = db.scalars(select(m.Product).where(m.Product.enabled.is_(True))).all()
    return [{"id": p.id, "category": p.category, "name": p.name, "price": str(p.selling_price)} for p in rows]


@app.get("/api/wallet")
def wallet(uid: int = Depends(user_only), db: Session = Depends(get_db)):
    w = db.scalar(select(m.Wallet).where(m.Wallet.user_id == uid))
    return {"balance": str(w.balance)}


@app.post("/api/wallet/topup-request", dependencies=[Depends(limiter(10))])
def topup_request(body: TopupIn, uid: int = Depends(user_only), db: Session = Depends(get_db)):
    tx = m.Transaction(user_id=uid, kind="topup", method=body.method, amount=body.amount,
                       trx_id=body.trx_id.upper(), sender=body.sender, status="pending")
    db.add(tx)
    try:
        db.commit()
    except IntegrityError:
        db.rollback()
        raise HTTPException(409, "This TrxID was already submitted")
    return {"id": tx.id, "status": "pending"}


@app.post("/api/orders", dependencies=[Depends(limiter(30))])
def create_order(body: OrderIn, uid: int = Depends(user_only), db: Session = Depends(get_db),
                 idempotency_key: str = Header(min_length=8, max_length=100)):
    try:
        o = services.place_order(db, uid, body.product_id, body.player_uid, body.server_id,
                                 f"u{uid}:{idempotency_key}", body.strategy, body.supplier_id)
    except services.OrderError as e:
        raise HTTPException(400, str(e))
    return {"id": o.id, "status": o.status}


@app.get("/api/orders")
def my_orders(uid: int = Depends(user_only), db: Session = Depends(get_db)):
    rows = db.scalars(select(m.Order).where(m.Order.user_id == uid).order_by(m.Order.id.desc()).limit(100)).all()
    return [{"id": o.id, "status": o.status, "amount": str(o.amount), "player_uid": o.player_uid,
             "created_at": o.created_at.isoformat()} for o in rows]


# ---------- admin ----------
@app.post("/api/admin/login", dependencies=[Depends(limiter(5))])
def admin_login(body: Cred, request: Request, db: Session = Depends(get_db)):
    a = db.scalar(select(m.Admin).where(m.Admin.email == body.email.lower()))
    if not a or not a.is_active or not verify_password(body.password, a.password_hash):
        audit(db, body.email, "admin_login_failed", request=request)
        raise HTTPException(401, "Wrong email or password")
    audit(db, a.email, "admin_login", request=request)
    return {"token": make_token(str(a.id), a.role, minutes=30), "role": a.role}


@app.get("/api/admin/stats")
def stats(db: Session = Depends(get_db), _=Depends(ANY_ADMIN)):
    by = dict(db.execute(select(m.Order.status, func.count()).group_by(m.Order.status)).all())
    ok = db.execute(select(func.coalesce(func.sum(m.Order.amount), 0),
                           func.coalesce(func.sum(m.Order.cost), 0))
                    .where(m.Order.status == "success")).one()
    return {"total_orders": sum(by.values()), "by_status": by,
            "total_sales": str(ok[0]), "total_profit": str(Decimal(ok[0]) - Decimal(ok[1]))}


@app.get("/api/admin/reports/suppliers")
def supplier_report(db: Session = Depends(get_db), _=Depends(MANAGER)):
    rows = db.execute(select(m.SupplierOrder.supplier_id, m.SupplierOrder.status, func.count())
                      .group_by(m.SupplierOrder.supplier_id, m.SupplierOrder.status)).all()
    rep: dict = {}
    for sid, st, n in rows:
        rep.setdefault(sid, {})[st] = n
    return rep


@app.post("/api/admin/suppliers")
def add_supplier(body: SupplierIn, request: Request, db: Session = Depends(get_db), a=Depends(MANAGER)):
    try:
        validate_base_url(body.base_url)
    except ValueError as e:
        raise HTTPException(400, str(e))
    s = m.Supplier(name=body.name, base_url=body.base_url, auth_type=body.auth_type,
                   credentials_enc=encrypt_json(body.credentials) if body.credentials else None,
                   webhook_secret_enc=encrypt_json({"s": body.webhook_secret}) if body.webhook_secret else None,
                   priority=body.priority, timeout_s=body.timeout_s, max_retries=body.max_retries)
    db.add(s)
    try:
        db.commit()
    except IntegrityError:
        db.rollback()
        raise HTTPException(409, "Supplier name already exists")
    audit(db, a["sub"], "supplier_create", s.id, {"name": s.name}, request)
    return supplier_view(s)


def supplier_view(s):
    return {"id": s.id, "name": s.name, "base_url": s.base_url, "auth_type": s.auth_type,
            "enabled": s.enabled, "priority": s.priority, "timeout_s": s.timeout_s,
            "balance": str(s.balance_cache) if s.balance_cache is not None else None,
            "credentials": masked_credentials(s.credentials_enc)}   # masked only


@app.get("/api/admin/suppliers")
def list_suppliers(db: Session = Depends(get_db), _=Depends(ANY_ADMIN)):
    return [supplier_view(s) for s in db.scalars(select(m.Supplier)).all()]


@app.patch("/api/admin/suppliers/{sid}/enabled")
def toggle_supplier(sid: int, enabled: bool, request: Request, db: Session = Depends(get_db), a=Depends(MANAGER)):
    s = db.get(m.Supplier, sid) or _404()
    s.enabled = enabled
    db.commit()
    audit(db, a["sub"], "supplier_toggle", sid, {"enabled": enabled}, request)
    return supplier_view(s)


@app.post("/api/admin/suppliers/{sid}/rotate-credentials")
def rotate(sid: int, credentials: dict, request: Request, db: Session = Depends(get_db), a=Depends(SUPER)):
    s = db.get(m.Supplier, sid) or _404()
    s.credentials_enc = encrypt_json(credentials)
    db.commit()
    audit(db, a["sub"], "supplier_rotate_credentials", sid, request=request)
    return supplier_view(s)


def _404():
    raise HTTPException(404, "Not found")


@app.put("/api/admin/suppliers/{sid}/configs")
def upsert_config(sid: int, body: ConfigIn, request: Request, db: Session = Depends(get_db), a=Depends(MANAGER)):
    if body.kind not in KINDS or body.method.upper() not in ("GET", "POST", "PUT", "DELETE"):
        raise HTTPException(400, "Invalid kind or method")
    db.get(m.Supplier, sid) or _404()
    cfg = db.scalar(select(m.ApiConfig).where(m.ApiConfig.supplier_id == sid, m.ApiConfig.kind == body.kind))
    if not cfg:
        cfg = m.ApiConfig(supplier_id=sid, kind=body.kind)
        db.add(cfg)
    cfg.method, cfg.path, cfg.headers = body.method.upper(), body.path, body.headers
    cfg.body_template, cfg.response_map, cfg.error_map = body.body_template, body.response_map, body.error_map
    db.commit()
    audit(db, a["sub"], "api_config_upsert", sid, {"kind": body.kind}, request)
    return {"ok": True}


@app.post("/api/admin/suppliers/{sid}/test-connection")
def test_connection(sid: int, db: Session = Depends(get_db), _=Depends(MANAGER)):
    """Calls the supplier's configured 'balance' endpoint (read-only)."""
    s = db.get(m.Supplier, sid) or _404()
    cfg = services.get_cfg(db, sid, "balance")
    if not cfg:
        raise HTTPException(400, "Configure a 'balance' endpoint first")
    out = services.default_client_factory(s).call(cfg, {}, idempotent=True)
    services.log_call(db, sid, "balance", cfg, out)
    if out.status == "ok" and out.fields.get("balance") is not None:
        try:
            s.balance_cache = Decimal(str(out.fields["balance"]))
        except Exception:
            pass
    db.commit()
    return {"outcome": out.status, "http_status": out.http_status, "error": out.error,
            "duration_ms": out.duration_ms, "balance": str(s.balance_cache) if s.balance_cache is not None else None}


@app.get("/api/admin/api-logs")
def api_logs(limit: int = 100, db: Session = Depends(get_db), _=Depends(ANY_ADMIN)):
    rows = db.scalars(select(m.ApiLog).order_by(m.ApiLog.id.desc()).limit(min(limit, 500))).all()
    return [{"id": r.id, "supplier_id": r.supplier_id, "kind": r.kind, "status_code": r.status_code,
             "outcome": r.outcome, "error": r.error, "duration_ms": r.duration_ms,
             "at": r.created_at.isoformat()} for r in rows]


@app.post("/api/admin/products")
def add_product(body: ProductIn, request: Request, db: Session = Depends(get_db), a=Depends(MANAGER)):
    p = m.Product(category=body.category, name=body.name, selling_price=body.selling_price)
    db.add(p); db.commit()
    audit(db, a["sub"], "product_create", p.id, request=request)
    return {"id": p.id}


@app.post("/api/admin/products/{pid}/mappings")
def add_mapping(pid: int, body: MappingIn, request: Request, db: Session = Depends(get_db), a=Depends(MANAGER)):
    db.get(m.Product, pid) or _404()
    mp = m.ProductMapping(product_id=pid, supplier_id=body.supplier_id,
                          supplier_product_id=body.supplier_product_id, purchase_price=body.purchase_price)
    db.add(mp)
    try:
        db.commit()
    except IntegrityError:
        db.rollback()
        raise HTTPException(409, "Mapping already exists")
    audit(db, a["sub"], "mapping_create", pid, request=request)
    return {"id": mp.id}


@app.get("/api/admin/payments/pending")
def pending_payments(db: Session = Depends(get_db), _=Depends(ANY_ADMIN)):
    rows = db.scalars(select(m.Transaction).where(m.Transaction.kind == "topup",
                                                  m.Transaction.status == "pending")).all()
    return [{"id": t.id, "user_id": t.user_id, "method": t.method, "amount": str(t.amount),
             "trx_id": t.trx_id, "sender": t.sender} for t in rows]


@app.post("/api/admin/payments/{tid}/verify")
def verify_payment(tid: int, approve: bool, request: Request, db: Session = Depends(get_db), a=Depends(MANAGER)):
    t = db.get(m.Transaction, tid) or _404()
    if t.status != "pending":
        raise HTTPException(409, "Already processed")      # credit only once
    if approve:
        w = db.scalar(select(m.Wallet).where(m.Wallet.user_id == t.user_id).with_for_update())
        w.balance = Decimal(w.balance) + Decimal(t.amount)
        t.status = "verified"
    else:
        t.status = "rejected"
    db.commit()
    audit(db, a["sub"], "payment_verify", tid, {"approve": approve}, request)
    return {"status": t.status}


@app.post("/api/admin/orders/{oid}/refresh")
def refresh_order(oid: int, db: Session = Depends(get_db), _=Depends(ANY_ADMIN)):
    o = db.get(m.Order, oid) or _404()
    o = services.refresh_status(db, o)
    return {"id": o.id, "status": o.status}


@app.post("/api/admin/orders/{oid}/refund")
def refund_order(oid: int, request: Request, db: Session = Depends(get_db), a=Depends(MANAGER)):
    o = db.get(m.Order, oid) or _404()
    if o.status == "success":
        raise HTTPException(409, "Order already delivered")
    services.refund(db, o, "manual refund by admin")
    db.commit()
    audit(db, a["sub"], "order_refund", oid, request=request)
    return {"id": o.id, "status": o.status}


@app.get("/api/admin/audit-logs")
def audit_logs(limit: int = 100, db: Session = Depends(get_db), _=Depends(SUPER)):
    rows = db.scalars(select(m.AuditLog).order_by(m.AuditLog.id.desc()).limit(min(limit, 500))).all()
    return [{"id": r.id, "actor": r.actor, "action": r.action, "target": r.target,
             "ip": r.ip, "at": r.created_at.isoformat()} for r in rows]


# ---------- supplier webhooks ----------
@app.post("/api/webhooks/{sid}", dependencies=[Depends(limiter(120))])
async def webhook(sid: int, request: Request, db: Session = Depends(get_db)):
    s = db.get(m.Supplier, sid)
    if not s or not s.webhook_secret_enc:
        raise HTTPException(404, "Not found")
    body = await request.body()
    secret = decrypt_json(s.webhook_secret_enc)["s"]
    if not verify_signature(secret, body, request.headers.get(s.webhook_header or "X-Signature", "")):
        audit(db, f"supplier:{sid}", "webhook_bad_signature", request=request)
        raise HTTPException(401, "Bad signature")
    try:
        payload = json.loads(body)
    except Exception:
        raise HTTPException(400, "Invalid JSON")
    event_id = str(payload.get("event_id") or hashlib.sha256(body).hexdigest())
    ev = m.Webhook(supplier_id=sid, event_id=event_id, payload=payload)
    db.add(ev)
    try:
        db.commit()
    except IntegrityError:
        db.rollback()
        return {"status": "duplicate"}                       # duplicate event protection
    cfg = services.get_cfg(db, sid, "order_status")
    wh = ((cfg.response_map or {}).get("webhook", {}) if cfg else {})
    from .universal_api import dig
    sup_oid = dig(payload, wh.get("order_id_path", "supplier_order_id"))
    st = dig(payload, wh.get("status_path", "status"))
    smap = (cfg.response_map or {}).get("status_map", {}) if cfg else {}
    so = db.scalar(select(m.SupplierOrder).where(m.SupplierOrder.supplier_id == sid,
                                                 m.SupplierOrder.supplier_order_id == str(sup_oid)))
    if so and smap.get(str(st)) in ("completed", "failed"):
        services.apply_supplier_status(db, so, smap[str(st)])
    ev.processed = bool(so)
    db.commit()
    return {"status": "ok"}
