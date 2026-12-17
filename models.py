"""Database tables (14 required tables)."""
from datetime import datetime
from sqlalchemy import (Column, Integer, String, Text, Boolean, DateTime, Numeric,
                        ForeignKey, JSON, UniqueConstraint, Float)
from sqlalchemy.orm import declarative_base

Base = declarative_base()


def now():
    return datetime.utcnow()


class User(Base):
    __tablename__ = "users"
    id = Column(Integer, primary_key=True)
    email = Column(String(255), unique=True, nullable=False)
    phone = Column(String(32))
    name = Column(String(120))
    password_hash = Column(String(255), nullable=False)
    is_active = Column(Boolean, default=True)
    created_at = Column(DateTime, default=now)


class Admin(Base):
    __tablename__ = "admins"
    id = Column(Integer, primary_key=True)
    email = Column(String(255), unique=True, nullable=False)
    password_hash = Column(String(255), nullable=False)
    role = Column(String(32), default="support")  # superadmin | manager | support
    is_active = Column(Boolean, default=True)
    created_at = Column(DateTime, default=now)


class Wallet(Base):
    __tablename__ = "wallets"
    id = Column(Integer, primary_key=True)
    user_id = Column(Integer, ForeignKey("users.id"), unique=True, nullable=False)
    balance = Column(Numeric(12, 2), default=0, nullable=False)


class Supplier(Base):
    __tablename__ = "suppliers"
    id = Column(Integer, primary_key=True)
    name = Column(String(120), unique=True, nullable=False)
    base_url = Column(String(500), nullable=False)
    auth_type = Column(String(32), default="none")  # none|api_key_header|api_key_query|bearer|basic|custom
    credentials_enc = Column(Text)       # Fernet-encrypted JSON. NEVER returned by the API.
    webhook_secret_enc = Column(Text)    # Fernet-encrypted
    webhook_header = Column(String(64), default="X-Signature")
    enabled = Column(Boolean, default=True)
    priority = Column(Integer, default=100)  # lower = tried first
    timeout_s = Column(Float, default=15)
    max_retries = Column(Integer, default=2)  # only used for safe (read-only) calls
    balance_cache = Column(Numeric(12, 2))
    created_at = Column(DateTime, default=now)


class ApiConfig(Base):
    __tablename__ = "api_configs"
    id = Column(Integer, primary_key=True)
    supplier_id = Column(Integer, ForeignKey("suppliers.id"), nullable=False)
    kind = Column(String(32), nullable=False)  # products|create_order|order_status|balance|uid_validate
    method = Column(String(8), default="GET")
    path = Column(String(500), nullable=False)
    headers = Column(JSON, default=dict)
    body_template = Column(JSON)
    response_map = Column(JSON, default=dict)
    error_map = Column(JSON, default=dict)
    enabled = Column(Boolean, default=True)
    __table_args__ = (UniqueConstraint("supplier_id", "kind"),)


class Product(Base):
    __tablename__ = "products"
    id = Column(Integer, primary_key=True)
    category = Column(String(64), nullable=False)  # free_fire, pubg_uc, mlbb, tiktok, gift_card
    name = Column(String(160), nullable=False)
    selling_price = Column(Numeric(12, 2), nullable=False)
    enabled = Column(Boolean, default=True)
    created_at = Column(DateTime, default=now)


class ProductMapping(Base):
    __tablename__ = "product_mappings"
    id = Column(Integer, primary_key=True)
    product_id = Column(Integer, ForeignKey("products.id"), nullable=False)
    supplier_id = Column(Integer, ForeignKey("suppliers.id"), nullable=False)
    supplier_product_id = Column(String(120), nullable=False)
    purchase_price = Column(Numeric(12, 2))
    enabled = Column(Boolean, default=True)
    __table_args__ = (UniqueConstraint("product_id", "supplier_id"),)


class Order(Base):
    __tablename__ = "orders"
    id = Column(Integer, primary_key=True)
    user_id = Column(Integer, ForeignKey("users.id"), nullable=False)
    product_id = Column(Integer, ForeignKey("products.id"), nullable=False)
    player_uid = Column(String(64), nullable=False)
    server_id = Column(String(64))
    amount = Column(Numeric(12, 2), nullable=False)
    cost = Column(Numeric(12, 2))
    # pending | processing | needs_review | success | failed
    status = Column(String(24), default="pending")
    idempotency_key = Column(String(120), unique=True, nullable=False)
    failure_reason = Column(String(255))
    created_at = Column(DateTime, default=now)
    updated_at = Column(DateTime, default=now, onupdate=now)


class SupplierOrder(Base):
    __tablename__ = "supplier_orders"
    id = Column(Integer, primary_key=True)
    order_id = Column(Integer, ForeignKey("orders.id"), nullable=False)
    supplier_id = Column(Integer, ForeignKey("suppliers.id"), nullable=False)
    idempotency_key = Column(String(160), unique=True, nullable=False)
    supplier_order_id = Column(String(160))
    # sending | accepted | rejected | unknown | completed | failed
    status = Column(String(16), default="sending")
    error = Column(String(255))
    created_at = Column(DateTime, default=now)


class Transaction(Base):
    __tablename__ = "transactions"
    id = Column(Integer, primary_key=True)
    user_id = Column(Integer, ForeignKey("users.id"), nullable=False)
    order_id = Column(Integer, ForeignKey("orders.id"))
    kind = Column(String(16), nullable=False)    # topup | purchase | refund
    method = Column(String(16))                  # bkash | nagad | rocket | wallet
    amount = Column(Numeric(12, 2), nullable=False)
    trx_id = Column(String(64), unique=True)     # payment TrxID (prevents re-use)
    sender = Column(String(32))
    status = Column(String(16), default="pending")  # pending | verified | rejected | done
    created_at = Column(DateTime, default=now)


class Webhook(Base):
    __tablename__ = "webhooks"
    id = Column(Integer, primary_key=True)
    supplier_id = Column(Integer, ForeignKey("suppliers.id"), nullable=False)
    event_id = Column(String(160), nullable=False)
    payload = Column(JSON)
    processed = Column(Boolean, default=False)
    created_at = Column(DateTime, default=now)
    __table_args__ = (UniqueConstraint("supplier_id", "event_id"),)


class ApiLog(Base):
    __tablename__ = "api_logs"
    id = Column(Integer, primary_key=True)
    supplier_id = Column(Integer, ForeignKey("suppliers.id"))
    kind = Column(String(32))
    method = Column(String(8))
    url = Column(String(500))
    status_code = Column(Integer)
    duration_ms = Column(Integer)
    outcome = Column(String(16))
    error = Column(String(255))
    created_at = Column(DateTime, default=now)


class Setting(Base):
    __tablename__ = "settings"
    key = Column(String(80), primary_key=True)
    value = Column(Text)


class AuditLog(Base):
    __tablename__ = "audit_logs"
    id = Column(Integer, primary_key=True)
    actor = Column(String(255))
    action = Column(String(80), nullable=False)
    target = Column(String(120))
    meta = Column(JSON)
    ip = Column(String(64))
    created_at = Column(DateTime, default=now)
