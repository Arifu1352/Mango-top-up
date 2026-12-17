# MANGO BD TOP UP  (Admin: MANGO BD API MANAGER)
Phase 1: secure backend + Universal API Manager + tested order/routing/webhook core.
- `backend/`  FastAPI app (suppliers, api configs, routing, orders, wallet, webhooks, audit)
- `database/schema.sql`  PostgreSQL schema (14 tables)
- `frontend/`  your original index.html / admin.html (preserved) + `assets/` API helper
- `docs/`  install guide, frontend audit, supplier config template
- `tests/`  `pytest` suite (run: `pytest tests -q`)

## Safety rules implemented
- Supplier credentials are Fernet-encrypted in the DB, key only in server env, API returns masked values only.
- Order requests are recorded before sending; a timeout/5xx/unknown reply is **never** failed over to another supplier.
- Create-order calls are never auto-retried. Same Idempotency-Key = same order.
- Webhooks: HMAC signature check + duplicate event protection.
Run `docs/INSTALL.md` for deployment.
