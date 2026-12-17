"""Order flow, supplier routing, refunds, status updates."""
from decimal import Decimal
from sqlalchemy import select
from sqlalchemy.exc import IntegrityError
from . import models as m
from .security import decrypt_json
from .universal_api import SupplierClient


class OrderError(Exception):
    pass


def default_client_factory(supplier):
    creds = decrypt_json(supplier.credentials_enc) if supplier.credentials_enc else {}
    return SupplierClient(supplier, creds)


def get_cfg(db, supplier_id, kind):
    return db.scalar(select(m.ApiConfig).where(
        m.ApiConfig.supplier_id == supplier_id, m.ApiConfig.kind == kind,
        m.ApiConfig.enabled.is_(True)))


def log_call(db, supplier_id, kind, cfg, out):
    db.add(m.ApiLog(supplier_id=supplier_id, kind=kind, method=cfg.method, url=out.url[:500],
                    status_code=out.http_status, duration_ms=out.duration_ms,
                    outcome=out.status, error=(out.error or "")[:255]))


def candidates(db, product, strategy="priority", manual_supplier_id=None):
    rows = db.execute(
        select(m.Supplier, m.ProductMapping)
        .join(m.ProductMapping, m.ProductMapping.supplier_id == m.Supplier.id)
        .where(m.ProductMapping.product_id == product.id,
               m.Supplier.enabled.is_(True), m.ProductMapping.enabled.is_(True))).all()
    rows = [(s, mp) for s, mp in rows
            if s.balance_cache is None or mp.purchase_price is None
            or s.balance_cache >= mp.purchase_price]          # availability / balance check
    if strategy == "manual":
        return [(s, mp) for s, mp in rows if s.id == manual_supplier_id]
    if strategy == "lowest_price":
        return sorted(rows, key=lambda r: (r[1].purchase_price is None, r[1].purchase_price or 0, r[0].priority))
    if strategy == "balance":
        return sorted(rows, key=lambda r: -(r[0].balance_cache or 0))
    return sorted(rows, key=lambda r: r[0].priority)


def refund(db, order, reason):
    """Refund exactly once per order."""
    done = db.scalar(select(m.Transaction).where(
        m.Transaction.order_id == order.id, m.Transaction.kind == "refund"))
    if done:
        return
    w = db.scalar(select(m.Wallet).where(m.Wallet.user_id == order.user_id).with_for_update())
    w.balance = Decimal(w.balance) + Decimal(order.amount)
    db.add(m.Transaction(user_id=order.user_id, order_id=order.id, kind="refund",
                         method="wallet", amount=order.amount, status="done"))
    order.status = "failed"
    order.failure_reason = reason[:255]


def place_order(db, user_id, product_id, player_uid, server_id, idem_key,
                strategy="priority", manual_supplier_id=None, client_factory=default_client_factory):
    existing = db.scalar(select(m.Order).where(m.Order.idempotency_key == idem_key))
    if existing:
        if existing.user_id != user_id:
            raise OrderError("idempotency key conflict")
        return existing                                       # duplicate protection
    product = db.get(m.Product, product_id)
    if not product or not product.enabled:
        raise OrderError("product not available")
    w = db.scalar(select(m.Wallet).where(m.Wallet.user_id == user_id).with_for_update())
    price = Decimal(product.selling_price)
    if not w or Decimal(w.balance) < price:
        raise OrderError("insufficient wallet balance")
    w.balance = Decimal(w.balance) - price
    order = m.Order(user_id=user_id, product_id=product.id, player_uid=player_uid,
                    server_id=server_id, amount=price, status="processing", idempotency_key=idem_key)
    db.add(order)
    try:
        db.flush()
        db.add(m.Transaction(user_id=user_id, order_id=order.id, kind="purchase",
                             method="wallet", amount=price, status="done"))
        db.commit()
    except IntegrityError:
        db.rollback()
        return db.scalar(select(m.Order).where(m.Order.idempotency_key == idem_key))
    _dispatch(db, order, product, strategy, manual_supplier_id, client_factory)
    return order


def _dispatch(db, order, product, strategy, manual_supplier_id, client_factory):
    cands = candidates(db, product, strategy, manual_supplier_id)
    if not cands:
        refund(db, order, "no available supplier"); db.commit(); return
    for supplier, mp in cands:
        cfg = get_cfg(db, supplier.id, "create_order")
        if not cfg:
            continue
        so = m.SupplierOrder(order_id=order.id, supplier_id=supplier.id,
                             idempotency_key=f"{order.idempotency_key}:{supplier.id}", status="sending")
        db.add(so)
        db.commit()                                           # recorded BEFORE sending
        ctx = {"client_ref": so.idempotency_key, "supplier_product_id": mp.supplier_product_id,
               "player_uid": order.player_uid, "server_id": order.server_id or "", "quantity": 1}
        out = client_factory(supplier).call(cfg, ctx, idempotent=False)
        log_call(db, supplier.id, "create_order", cfg, out)
        if out.status == "ok":
            so.status = "accepted"
            so.supplier_order_id = str(out.fields.get("supplier_order_id") or "")
            order.cost = mp.purchase_price
            order.status = "processing"
            db.commit(); return
        if out.status == "rejected":
            so.status, so.error = "rejected", (out.error or "")[:255]
            db.commit(); continue                             # safe: supplier did NOT take it
        so.status, so.error = "unknown", (out.error or "")[:255]
        order.status = "needs_review"                         # MAY have been accepted: no failover
        db.commit(); return
    refund(db, order, "all suppliers rejected the order")
    db.commit()


def apply_supplier_status(db, so, internal_status):
    order = db.get(m.Order, so.order_id)
    if internal_status == "completed":
        so.status, order.status = "completed", "success"
    elif internal_status == "failed":
        so.status = "failed"
        refund(db, order, "supplier reported failure")
    db.commit()
    return order


def refresh_status(db, order, client_factory=default_client_factory):
    sos = db.scalars(select(m.SupplierOrder).where(
        m.SupplierOrder.order_id == order.id,
        m.SupplierOrder.status.in_(["accepted", "unknown"]))).all()
    for so in sos:
        supplier = db.get(m.Supplier, so.supplier_id)
        cfg = get_cfg(db, supplier.id, "order_status")
        if not cfg:
            continue
        ctx = {"supplier_order_id": so.supplier_order_id or "", "client_ref": so.idempotency_key}
        out = client_factory(supplier).call(cfg, ctx, idempotent=True)
        log_call(db, supplier.id, "order_status", cfg, out)
        if out.status != "ok":
            continue
        smap = (cfg.response_map or {}).get("status_map", {})
        internal = smap.get(str(out.fields.get("status")))
        if internal in ("completed", "failed"):
            apply_supplier_status(db, so, internal)
    db.commit()
    return db.get(m.Order, order.id)
