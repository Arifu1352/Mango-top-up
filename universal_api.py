"""Universal API Manager: calls ANY supplier from stored configuration.
No supplier endpoint is hard-coded. Everything comes from api_configs.

Outcome states (important for duplicate protection):
  ok         - supplier confirmed success
  rejected   - supplier DEFINITELY did not take the request (safe to try another supplier)
  ambiguous  - supplier MAY have taken it (timeout / 5xx / unknown reply) -> NEVER fail over
"""
import base64, ipaddress, os, re, time
from urllib.parse import urlparse
import httpx

PLACEHOLDER = re.compile(r"\{\{\s*(\w+)\s*\}\}")


class Outcome:
    def __init__(self, status, http_status=None, fields=None, data=None, error=None,
                 duration_ms=0, url=""):
        self.status, self.http_status = status, http_status
        self.fields, self.data, self.error = fields or {}, data, error
        self.duration_ms, self.url = duration_ms, url


def render(obj, ctx):
    """Replace {{name}} placeholders in strings / dicts / lists."""
    if isinstance(obj, str):
        m = PLACEHOLDER.fullmatch(obj.strip())
        if m:
            return ctx.get(m.group(1), "")
        return PLACEHOLDER.sub(lambda mm: str(ctx.get(mm.group(1), "")), obj)
    if isinstance(obj, dict):
        return {k: render(v, ctx) for k, v in obj.items()}
    if isinstance(obj, list):
        return [render(v, ctx) for v in obj]
    return obj


def dig(data, path):
    """dig({'a':[{'b':1}]}, 'a.0.b') -> 1"""
    cur = data
    for part in str(path).split("."):
        if isinstance(cur, list) and part.isdigit():
            cur = cur[int(part)] if int(part) < len(cur) else None
        elif isinstance(cur, dict):
            cur = cur.get(part)
        else:
            return None
        if cur is None:
            return None
    return cur


def validate_base_url(url: str):
    """Basic SSRF guard: https only, no localhost/private IP literals."""
    p = urlparse(url)
    allow_http = os.environ.get("ALLOW_INSECURE_SUPPLIER_URLS") == "1"
    if p.scheme != "https" and not (allow_http and p.scheme == "http"):
        raise ValueError("Supplier base URL must use https")
    host = (p.hostname or "").lower()
    if not host or host in ("localhost",) or host.endswith(".local"):
        raise ValueError("Invalid supplier host")
    try:
        ip = ipaddress.ip_address(host)
        if ip.is_private or ip.is_loopback or ip.is_link_local or ip.is_reserved:
            raise ValueError("Private addresses are not allowed")
    except ValueError as e:
        if "allowed" in str(e):
            raise


class SupplierClient:
    def __init__(self, supplier, creds: dict, transport=None):
        self.s, self.c, self.transport = supplier, creds or {}, transport

    def _auth(self, headers, params):
        t, c = self.s.auth_type, self.c
        if t == "api_key_header":
            headers[c.get("header_name", "X-API-Key")] = c.get("api_key", "")
        elif t == "api_key_query":
            params[c.get("param_name", "api_key")] = c.get("api_key", "")
        elif t == "bearer":
            headers["Authorization"] = "Bearer " + c.get("token", "")
        elif t == "basic":
            raw = f"{c.get('api_key', '')}:{c.get('api_secret', '')}".encode()
            headers["Authorization"] = "Basic " + base64.b64encode(raw).decode()
        elif t == "custom":
            headers.update(c.get("custom_headers", {}))

    def _classify(self, cfg, r: httpx.Response, idempotent: bool):
        rm, em = cfg.response_map or {}, cfg.error_map or {}
        if r.status_code >= 500:
            return "ambiguous", {}, None, f"http_{r.status_code}"
        if r.status_code >= 400:
            return "rejected", {}, None, f"http_{r.status_code}"
        try:
            data = r.json()
        except Exception:
            return "ambiguous", {}, None, "invalid_json"
        ok = True
        succ = rm.get("success")
        if succ:
            ok = str(dig(data, succ["path"])) == str(succ["equals"])
        fields = {name: dig(data, path) for name, path in (rm.get("fields") or {}).items()}
        if ok:
            return "ok", fields, data, None
        for rule in em.get("definitive", []):
            if str(dig(data, rule["path"])) in [str(x) for x in rule["in"]]:
                return "rejected", fields, data, "supplier_rejected"
        return "ambiguous", fields, data, "unrecognised_failure"

    def call(self, cfg, ctx: dict, idempotent: bool) -> Outcome:
        method = cfg.method.upper()
        url = self.s.base_url.rstrip("/") + "/" + str(render(cfg.path, ctx)).lstrip("/")
        headers = {k: str(render(v, ctx)) for k, v in (cfg.headers or {}).items()}
        params: dict = {}
        self._auth(headers, params)
        if ctx.get("client_ref"):
            headers.setdefault("Idempotency-Key", str(ctx["client_ref"]))
        body = render(cfg.body_template, ctx) if cfg.body_template else None
        attempts = (self.s.max_retries or 0) + 1 if idempotent else 1  # never auto-retry orders
        out = Outcome("ambiguous", error="not_called", url=url)
        for _ in range(attempts):
            t0 = time.monotonic()
            try:
                with httpx.Client(timeout=self.s.timeout_s or 15, transport=self.transport) as cl:
                    r = cl.request(method, url, headers=headers, params=params or None,
                                   json=body if method in ("POST", "PUT", "PATCH") else None)
            except (httpx.ConnectError, httpx.ConnectTimeout) as e:
                # connection never established => request was NOT sent
                out = Outcome("rejected", error="connect_failed:" + type(e).__name__, url=url,
                              duration_ms=int((time.monotonic() - t0) * 1000))
                continue
            except httpx.HTTPError as e:
                out = Outcome("ambiguous", error="network:" + type(e).__name__, url=url,
                              duration_ms=int((time.monotonic() - t0) * 1000))
                continue
            st, fields, data, err = self._classify(cfg, r, idempotent)
            out = Outcome(st, r.status_code, fields, data, err, int((time.monotonic() - t0) * 1000), url)
            if st == "ok" or st == "rejected" and r.status_code < 500:
                break
        return out
