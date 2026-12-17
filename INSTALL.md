# Installation (Linux server / VPS)
1. Install Docker + Docker Compose. Point a domain to the server and put Caddy/Nginx (HTTPS) in front of port 8000.
2. `cp .env.example .env` and replace every CHANGE_ME (generate keys with the commands inside the file).
3. `docker compose up -d --build`
4. Open `https://YOUR_DOMAIN/docs` only in staging (docs are disabled when ENV=production).
5. Log in via `POST /api/admin/login`, add a supplier, then paste endpoint configs (see docs/templates).
6. Test with the **balance** endpoint first, then a tiny real order. Only then call that supplier "working".

## Needs external credentials / production hosting
- Supplier API access (each supplier's own docs, key and approval)
- bKash / Nagad / Rocket official merchant APIs (manual TrxID verification works without them)
- A domain + HTTPS, PostgreSQL backups (`pg_dump` cron), secret rotation schedule

## Production checklist
- Use Alembic migrations instead of `create_all`; schedule `pg_dump` backups.
- Rotate JWT_SECRET / ENCRYPTION_KEY (re-encrypt supplier credentials when rotating ENCRYPTION_KEY).
- Restrict CORS_ORIGINS to your real domain. Keep ENV=production.
