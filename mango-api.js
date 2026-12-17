// Thin client for the MANGO BD backend. Contains NO secrets (only the public API URL).
window.MANGO_CONFIG = { API_BASE: "https://YOUR_BACKEND_DOMAIN" };
window.MangoAPI = {
  token: null,
  async req(path, opts = {}) {
    const h = Object.assign({ "Content-Type": "application/json" }, opts.headers || {});
    if (this.token) h.Authorization = "Bearer " + this.token;
    const r = await fetch(window.MANGO_CONFIG.API_BASE + path, Object.assign({}, opts, { headers: h }));
    if (!r.ok) throw new Error((await r.json().catch(() => ({}))).detail || r.statusText);
    return r.json();
  },
  async login(email, password) { const d = await this.req("/api/auth/login", { method: "POST", body: JSON.stringify({ email, password }) }); this.token = d.token; return d; },
  products() { return this.req("/api/products"); },
  wallet() { return this.req("/api/wallet"); },
  // Same key on retry => backend never creates a duplicate order
  order(product_id, player_uid, server_id) {
    const key = (crypto.randomUUID ? crypto.randomUUID() : String(Date.now()) + Math.random());
    return this.req("/api/orders", { method: "POST", headers: { "Idempotency-Key": key }, body: JSON.stringify({ product_id, player_uid, server_id }) });
  },
};
