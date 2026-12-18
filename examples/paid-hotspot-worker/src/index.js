// Paid hotspot shop for Captive Hotspot, on Cloudflare Workers (no dependencies).
//
//  - Shop page with your plans, pay with Stripe Checkout or PayPal
//  - After payment the customer gets a voucher code, created either offline (signed with the
//    backend key from the app) or by calling the phone's admin API (through a tunnel)
//  - Admin panel at /admin: orders, plans, payment keys, manual codes
//
// See README.md. Storage: one KV namespace bound as DB.

const enc = new TextEncoder();
const ALPHABET = "0123456789ABCDEFGHJKMNPQRSTVWXYZ"; // Crockford base32

/* ------------------------------------------------------------------ helpers */

const esc = (s) => String(s ?? "").replace(/[&<>"']/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" }[c]));
const hex = (buf) => [...new Uint8Array(buf)].map((b) => b.toString(16).padStart(2, "0")).join("");
const unhex = (h) => Uint8Array.from(h.match(/../g) || [], (x) => parseInt(x, 16));
const rand = (n) => hex(crypto.getRandomValues(new Uint8Array(n)));

async function hmac(keyBytes, data) {
  const key = await crypto.subtle.importKey("raw", keyBytes, { name: "HMAC", hash: "SHA-256" }, false, ["sign"]);
  return new Uint8Array(await crypto.subtle.sign("HMAC", key, typeof data === "string" ? enc.encode(data) : data));
}

function safeEqual(a, b) {
  a = String(a); b = String(b);
  let r = a.length ^ b.length;
  for (let i = 0; i < Math.max(a.length, b.length); i++) r |= (a.charCodeAt(i) || 0) ^ (b.charCodeAt(i) || 0);
  return r === 0;
}

function html(body, status = 200, headers = {}) {
  return new Response(body, { status, headers: { "content-type": "text/html; charset=utf-8", "cache-control": "no-store", "x-frame-options": "DENY", "referrer-policy": "same-origin", ...headers } });
}
const redirect = (url, headers = {}) => new Response(null, { status: 303, headers: { location: url, ...headers } });
/** The hotspot's own address, passed by the portal so the customer can be sent back. Only private addresses are accepted. */
export function validPortal(raw) {
  try {
    const u = new URL(String(raw || ""));
    const h = u.hostname;
    const priv = /^(10\.\d+\.\d+\.\d+|192\.168\.\d+\.\d+|172\.(1[6-9]|2\d|3[01])\.\d+\.\d+|169\.254\.\d+\.\d+)$/.test(h);
    if (u.protocol !== "http:" || !priv || u.username || u.password) return "";
    return u.origin;
  } catch { return ""; }
}
const money = (cents, cur) => new Intl.NumberFormat("en", { style: "currency", currency: (cur || "EUR").toUpperCase() }).format((cents || 0) / 100);

/* ------------------------------------------------------------------ settings and plans */

const DEFAULT_PLANS = [
  { id: "day", name: "Day pass", description: "24 hours, 5 GB", price: 300, dataMb: 5120, timeMin: 0, validityHours: 24, maxDevices: 1 },
  { id: "week", name: "Week pass", description: "7 days, 30 GB, 2 devices", price: 1200, dataMb: 30720, timeMin: 0, validityHours: 168, maxDevices: 2 },
];

const SETTING_KEYS = {
  siteName: { env: null, def: "WiFi access" },
  currency: { env: null, def: "eur" },
  mode: { env: null, def: "signed" }, // signed | api
  redeemDays: { env: null, def: "90" },
  backendKey: { env: "BACKEND_KEY", secret: true },
  phoneApiUrl: { env: "PHONE_API_URL" },
  phoneApiKey: { env: "PHONE_API_KEY", secret: true },
  stripeSecret: { env: "STRIPE_SECRET", secret: true },
  stripeWebhookSecret: { env: "STRIPE_WEBHOOK_SECRET", secret: true },
  paypalClientId: { env: "PAYPAL_CLIENT_ID" },
  paypalSecret: { env: "PAYPAL_SECRET", secret: true },
  paypalLive: { env: null, def: "" },
};

async function loadSettings(env) {
  const saved = JSON.parse((await env.DB.get("settings")) || "{}");
  const out = {};
  const fromEnv = {};
  for (const [k, m] of Object.entries(SETTING_KEYS)) {
    const e = m.env && env[m.env];
    fromEnv[k] = Boolean(e);
    out[k] = e || saved[k] || m.def || "";
  }
  out._fromEnv = fromEnv;
  return out;
}

async function loadPlans(env) {
  const raw = await env.DB.get("plans");
  return raw ? JSON.parse(raw) : DEFAULT_PLANS;
}

/* ------------------------------------------------------------------ voucher codes */

function varint(n) {
  const out = [];
  while (n >= 0x80) { out.push((n % 0x80) | 0x80); n = Math.floor(n / 0x80); }
  out.push(n);
  return out;
}

function base32(buf) {
  let bits = 0, acc = 0, s = "";
  for (const b of buf) {
    acc = (acc << 8) | b; bits += 8;
    while (bits >= 5) { s += ALPHABET[(acc >> (bits - 5)) & 31]; bits -= 5; }
    acc &= (1 << bits) - 1;
  }
  if (bits > 0) s += ALPHABET[(acc << (5 - bits)) & 31];
  return s;
}

/** Signed offline code, see docs/PAID_HOTSPOT.md. The nonce is derived from the order, so a retry gives the same code. */
export async function signCode(secretHex, plan, redeemByDay, nonce) {
  const body = new Uint8Array([
    1, ...varint(plan.dataMb || 0), ...varint(plan.timeMin || 0), ...varint(plan.validityHours || 0),
    Math.min(255, Math.max(1, plan.maxDevices || 1)), ...varint(redeemByDay || 0), ...nonce,
  ]);
  const tag = (await hmac(unhex(secretHex), body)).slice(0, 6);
  const all = new Uint8Array(body.length + 6); all.set(body); all.set(tag, body.length);
  return base32(all).match(/.{1,5}/g).join("-");
}

async function makeCode(env, st, plan, orderId, note) {
  const days = Math.max(1, parseInt(st.redeemDays, 10) || 90);
  if (st.mode === "api") {
    if (!st.phoneApiUrl || !st.phoneApiKey) throw new Error("Phone API URL/key not configured");
    const r = await fetch(st.phoneApiUrl.replace(/\/+$/, "") + "/v1/vouchers", {
      method: "POST",
      headers: { authorization: "Bearer " + st.phoneApiKey, "content-type": "application/json" },
      body: JSON.stringify({
        count: 1, dataMb: plan.dataMb || 0, timeMin: plan.timeMin || 0, validityHours: plan.validityHours || 0,
        maxDevices: plan.maxDevices || 1, redeemByHours: days * 24, ref: orderId, note: note || plan.name,
      }),
    });
    const j = await r.json().catch(() => ({}));
    if (!r.ok || !j.ok || !j.vouchers?.[0]) throw new Error("Phone API: " + (j.message || r.status));
    return j.vouchers[0].code;
  }
  if (!/^[0-9a-f]{64}$/i.test(st.backendKey || "")) throw new Error("Backend key missing (64 hex characters, copy it from the app)");
  const nonce = (await hmac(unhex(st.backendKey), "nonce:" + orderId)).slice(0, 5);
  const day = Math.floor(Date.now() / 86400000) + days;
  return signCode(st.backendKey, plan, day, nonce);
}

/* ------------------------------------------------------------------ orders */

async function getOrder(env, id) {
  const raw = await env.DB.get("order:" + id);
  return raw ? JSON.parse(raw) : null;
}
const putOrder = (env, o) => env.DB.put("order:" + o.id, JSON.stringify(o));

/** Marks the order paid and creates the code exactly once (idempotent: signed nonce / API `ref`). */
async function fulfil(env, id, provider, paymentRef) {
  const o = await getOrder(env, id);
  if (!o) return null;
  if (o.code) return o;
  const st = await loadSettings(env);
  const plan = o.plan;
  try {
    o.code = await makeCode(env, st, plan, o.id, `${plan.name} (${provider} ${paymentRef || ""})`.trim());
    o.status = "paid"; o.error = null;
  } catch (e) {
    o.status = "paid_no_code"; o.error = String(e.message || e);
  }
  o.provider = o.provider || provider; o.paymentRef = paymentRef || o.paymentRef; o.paidAt = o.paidAt || Date.now();
  await putOrder(env, o);
  return o;
}

/* ------------------------------------------------------------------ payment providers */

async function stripeApi(st, path, params) {
  const r = await fetch("https://api.stripe.com/v1" + path, {
    method: params ? "POST" : "GET",
    headers: { authorization: "Bearer " + st.stripeSecret, ...(params ? { "content-type": "application/x-www-form-urlencoded" } : {}) },
    body: params ? new URLSearchParams(params).toString() : undefined,
  });
  const j = await r.json();
  if (!r.ok) throw new Error("Stripe: " + (j.error?.message || r.status));
  return j;
}

async function verifyStripeSignature(secret, header, raw) {
  const parts = Object.fromEntries((header || "").split(",").map((p) => p.split("=")).filter((p) => p.length === 2));
  const t = parseInt(parts.t, 10);
  if (!t || Math.abs(Date.now() / 1000 - t) > 300) return false;
  const expected = hex(await hmac(enc.encode(secret), `${t}.${raw}`));
  return (header.match(/v1=([0-9a-f]+)/g) || []).some((v) => safeEqual(v.slice(3), expected));
}

async function paypalToken(st) {
  const base = st.paypalLive ? "https://api-m.paypal.com" : "https://api-m.sandbox.paypal.com";
  const r = await fetch(base + "/v1/oauth2/token", {
    method: "POST",
    headers: { authorization: "Basic " + btoa(`${st.paypalClientId}:${st.paypalSecret}`), "content-type": "application/x-www-form-urlencoded" },
    body: "grant_type=client_credentials",
  });
  const j = await r.json();
  if (!r.ok) throw new Error("PayPal login: " + (j.error_description || r.status));
  return { base, token: j.access_token };
}

/* ------------------------------------------------------------------ pages */

const CSS = `
:root{--bg:#f6f7fb;--card:#fff;--fg:#14161c;--mut:#5f6675;--acc:#4f46e5;--accfg:#fff;--bd:#e3e5ee;--bad:#b3261e;--ok:#146c2e}
@media(prefers-color-scheme:dark){:root{--bg:#11131a;--card:#1a1d27;--fg:#eceef5;--mut:#9aa1b3;--acc:#8b86ff;--accfg:#10112a;--bd:#2b2f3d;--bad:#ff8a80;--ok:#7fdc9a}}
*{box-sizing:border-box}body{margin:0;background:var(--bg);color:var(--fg);font:16px/1.5 system-ui,sans-serif}
main{max-width:860px;margin:0 auto;padding:24px 16px 64px}h1{font-size:1.6rem;margin:.2em 0 .6em}h2{font-size:1.15rem;margin:1.6em 0 .6em}
.grid{display:grid;grid-template-columns:repeat(auto-fit,minmax(240px,1fr));gap:14px}
.card{background:var(--card);border:1px solid var(--bd);border-radius:20px;padding:20px}.price{font-size:1.6rem;font-weight:700}
.mut{color:var(--mut);font-size:.92rem}.bad{color:var(--bad)}.ok{color:var(--ok)}
button,.btn{font:inherit;border:0;border-radius:999px;padding:10px 18px;background:var(--acc);color:var(--accfg);cursor:pointer;text-decoration:none;display:inline-block}
button.alt{background:transparent;color:var(--fg);border:1px solid var(--bd)}
input,select,textarea{font:inherit;width:100%;padding:9px 12px;border-radius:12px;border:1px solid var(--bd);background:var(--bg);color:var(--fg)}
label{display:block;margin:.8em 0 .2em;font-size:.9rem;color:var(--mut)}table{width:100%;border-collapse:collapse;font-size:.9rem}
td,th{padding:8px 6px;border-bottom:1px solid var(--bd);text-align:left;vertical-align:top}nav a{margin-right:14px;color:var(--acc)}
.code{font:700 1.5rem/1.4 ui-monospace,monospace;letter-spacing:.04em;word-break:break-all;padding:14px;border-radius:14px;background:var(--bg);border:1px dashed var(--bd)}
.row{display:flex;gap:8px;flex-wrap:wrap;align-items:center}.row>*{flex:1}.small input{padding:6px 8px}
`;

const page = (title, body, st) =>
  `<!doctype html><html lang="en"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><title>${esc(title)}</title><style>${CSS}</style></head><body><main>${body}</main></body></html>`;

function planDetails(p) {
  const bits = [];
  bits.push(p.dataMb ? (p.dataMb >= 1024 ? `${+(p.dataMb / 1024).toFixed(1)} GB` : `${p.dataMb} MB`) : "unlimited data");
  if (p.timeMin) bits.push(p.timeMin >= 60 ? `${+(p.timeMin / 60).toFixed(1)} h online` : `${p.timeMin} min online`);
  if (p.validityHours) bits.push(p.validityHours >= 48 ? `${Math.round(p.validityHours / 24)} days` : `${p.validityHours} h`);
  if (p.maxDevices > 1) bits.push(`${p.maxDevices} devices`);
  return bits.join(" · ");
}

async function shopPage(env, url) {
  const st = await loadSettings(env);
  const plans = await loadPlans(env);
  const stripe = Boolean(st.stripeSecret), paypal = Boolean(st.paypalClientId && st.paypalSecret);
  const portal = validPortal(url.searchParams.get("portal"));
  const msg = url.searchParams.get("e") ? `<p class="bad">${esc(url.searchParams.get("e"))}</p>` : "";
  const cards = plans.map((p) => `
    <form class="card" method="post" action="/buy"><input type="hidden" name="plan" value="${esc(p.id)}"><input type="hidden" name="portal" value="${esc(portal)}">
      <h2 style="margin-top:0">${esc(p.name)}</h2><div class="price">${money(p.price, st.currency)}</div>
      <p class="mut">${esc(planDetails(p))}${p.description ? "<br>" + esc(p.description) : ""}</p>
      <div class="row">
        ${stripe ? '<button name="provider" value="stripe">Pay by card</button>' : ""}
        ${paypal ? '<button name="provider" value="paypal" class="alt">PayPal</button>' : ""}
        ${!stripe && !paypal ? '<span class="mut">No payment method configured yet.</span>' : ""}
      </div></form>`).join("");
  return html(page(st.siteName, `<h1>${esc(st.siteName)}</h1><p class="mut">Choose a plan. After paying you get a code. Connect to the hotspot, open any web page and enter the code on the login page.</p>${msg}<div class="grid">${cards}</div>`));
}

async function orderPage(env, id, token) {
  const o = await getOrder(env, id);
  if (!o || !safeEqual(o.token, token || "")) return html(page("Order", "<h1>Order not found</h1>"), 404);
  const st = await loadSettings(env);
  let body;
  if (o.code) {
    body = `<h1>Thank you!</h1><p>Your code:</p><div class="code" id="c">${esc(o.code)}</div>
      <p class="row"><button onclick="navigator.clipboard.writeText(document.getElementById('c').textContent)" class="alt">Copy</button>
      ${o.portal ? `<a class="btn" id="go" href="${esc(o.portal + "/?code=" + encodeURIComponent(o.code))}">Connect now</a>` : ""}</p>
      ${o.portal ? `<p class="mut" id="cd">Taking you back to the hotspot login in <b id="n">8</b> s … <a href="#" id="stop">stay here</a></p>
      <script>var n=8,t=setInterval(function(){n--;document.getElementById('n').textContent=n;if(n<=0){clearInterval(t);location.href=document.getElementById('go').href}},1000);document.getElementById('stop').onclick=function(e){e.preventDefault();clearInterval(t);document.getElementById('cd').remove()}</script>` : ""}
      <p class="mut">${esc(o.plan.name)} · ${esc(planDetails(o.plan))}</p>
      <h2>How to use it</h2><ol><li>Connect to the WiFi hotspot.</li><li>Open any web page, the login page appears.</li><li>Enter the code above and tap sign in.</li></ol>
      <p class="mut">Keep this page or save the code. Order ${esc(o.id)}.</p>`;
  } else if (o.status === "paid_no_code") {
    body = `<h1>Payment received</h1><p class="bad">We could not create your code automatically. Please contact us and mention order <b>${esc(o.id)}</b>.</p>`;
  } else {
    body = `<h1>Waiting for the payment…</h1><p class="mut">This page refreshes automatically. Order ${esc(o.id)}.</p><meta http-equiv="refresh" content="4">`;
  }
  return html(page(st.siteName, body));
}

/* ------------------------------------------------------------------ shop handlers */

const origin0 = (url) => url.origin;

async function buy(env, req, url) {
  const form = await req.formData();
  const plans = await loadPlans(env);
  const plan = plans.find((p) => p.id === form.get("plan"));
  const provider = form.get("provider");
  const st = await loadSettings(env);
  const portal = validPortal(form.get("portal"));
  const home = origin0(url) + (portal ? "/?portal=" + encodeURIComponent(portal) : "/");
  const back = (m) => redirect(home + (portal ? "&" : "?") + "e=" + encodeURIComponent(m));
  if (!plan) return back("Unknown plan");
  const o = { id: rand(8), token: rand(16), plan, price: plan.price, currency: st.currency, status: "pending", provider, portal, createdAt: Date.now() };
  const origin = url.origin;
  try {
    if (provider === "stripe" && st.stripeSecret) {
      const s = await stripeApi(st, "/checkout/sessions", {
        mode: "payment",
        success_url: `${origin}/order/${o.id}?t=${o.token}`,
        cancel_url: home,
        client_reference_id: o.id,
        "metadata[order_id]": o.id,
        "line_items[0][quantity]": "1",
        "line_items[0][price_data][currency]": st.currency,
        "line_items[0][price_data][unit_amount]": String(plan.price),
        "line_items[0][price_data][product_data][name]": `${st.siteName}: ${plan.name}`,
      });
      o.stripeSession = s.id;
      await putOrder(env, o);
      return redirect(s.url);
    }
    if (provider === "paypal" && st.paypalClientId && st.paypalSecret) {
      const { base, token } = await paypalToken(st);
      const r = await fetch(base + "/v2/checkout/orders", {
        method: "POST",
        headers: { authorization: "Bearer " + token, "content-type": "application/json" },
        body: JSON.stringify({
          intent: "CAPTURE",
          purchase_units: [{ custom_id: o.id, description: plan.name, amount: { currency_code: st.currency.toUpperCase(), value: (plan.price / 100).toFixed(2) } }],
          application_context: { return_url: `${origin}/paypal/return?o=${o.id}&t=${o.token}`, cancel_url: home, user_action: "PAY_NOW" },
        }),
      });
      const j = await r.json();
      const link = j.links?.find((l) => l.rel === "approve" || l.rel === "payer-action");
      if (!r.ok || !link) throw new Error("PayPal: " + (j.message || r.status));
      o.paypalOrder = j.id;
      await putOrder(env, o);
      return redirect(link.href);
    }
  } catch (e) {
    return back(String(e.message || e));
  }
  return back("Payment method not available");
}

async function stripeWebhook(env, req) {
  const st = await loadSettings(env);
  const raw = await req.text();
  if (!st.stripeWebhookSecret || !(await verifyStripeSignature(st.stripeWebhookSecret, req.headers.get("stripe-signature"), raw))) return new Response("bad signature", { status: 400 });
  const ev = JSON.parse(raw);
  const s = ev.data?.object;
  if ((ev.type === "checkout.session.completed" || ev.type === "checkout.session.async_payment_succeeded") && s?.payment_status === "paid") {
    const id = s.metadata?.order_id || s.client_reference_id;
    if (id) await fulfil(env, id, "stripe", s.payment_intent || s.id);
  }
  return new Response("ok");
}

async function paypalReturn(env, url) {
  const id = url.searchParams.get("o"), t = url.searchParams.get("t");
  const o = id && (await getOrder(env, id));
  if (!o || !safeEqual(o.token, t || "")) return html(page("Order", "<h1>Order not found</h1>"), 404);
  if (!o.code && o.paypalOrder) {
    const st = await loadSettings(env);
    try {
      const { base, token } = await paypalToken(st);
      const r = await fetch(`${base}/v2/checkout/orders/${encodeURIComponent(o.paypalOrder)}/capture`, {
        method: "POST", headers: { authorization: "Bearer " + token, "content-type": "application/json" },
      });
      const j = await r.json();
      const done = j.status === "COMPLETED" || j.details?.some((d) => d.issue === "ORDER_ALREADY_CAPTURED");
      if (done) await fulfil(env, id, "paypal", j.id || o.paypalOrder);
    } catch (e) {
      o.error = String(e.message || e); await putOrder(env, o);
    }
  }
  return redirect(`/order/${id}?t=${t}`);
}

/** Webhook may be late: ask Stripe when the customer lands on the order page. */
async function checkStripeOrder(env, id) {
  const o = await getOrder(env, id);
  if (!o || o.code || !o.stripeSession) return;
  const st = await loadSettings(env);
  if (!st.stripeSecret) return;
  try {
    const s = await stripeApi(st, "/checkout/sessions/" + encodeURIComponent(o.stripeSession));
    if (s.payment_status === "paid") await fulfil(env, id, "stripe", s.payment_intent || s.id);
  } catch { /* webhook will do it */ }
}

/* ------------------------------------------------------------------ admin */

async function sessionCookie(env) {
  const exp = Math.floor(Date.now() / 1000) + 12 * 3600;
  const sig = hex(await hmac(enc.encode(env.ADMIN_PASSWORD), "admin:" + exp));
  return `s=${exp}.${sig}; Path=/admin; HttpOnly; Secure; SameSite=Strict; Max-Age=${12 * 3600}`;
}

async function isAdmin(env, req) {
  if (!env.ADMIN_PASSWORD) return false;
  const m = /(?:^|; )s=(\d+)\.([0-9a-f]+)/.exec(req.headers.get("cookie") || "");
  if (!m || Number(m[1]) < Date.now() / 1000) return false;
  return safeEqual(m[2], hex(await hmac(enc.encode(env.ADMIN_PASSWORD), "admin:" + m[1])));
}

function sameOrigin(req, url) {
  const o = req.headers.get("origin");
  return !o || o === url.origin;
}

const loginPage = (msg = "") => html(page("Admin", `<h1>Admin</h1>${msg}<form method="post" action="/admin/login" class="card" style="max-width:360px"><label>Password</label><input type="password" name="password" autofocus><p><button>Sign in</button></p></form>`));

const nav = `<nav><a href="/admin">Orders</a><a href="/admin/plans">Plans</a><a href="/admin/settings">Payments &amp; backend</a><a href="/admin/issue">Create code</a><a href="/">Shop</a>
<form method="post" action="/admin/logout" style="display:inline"><button class="alt" style="padding:3px 12px">Sign out</button></form></nav>`;

async function adminOrders(env) {
  const list = await env.DB.list({ prefix: "order:", limit: 1000 });
  const orders = (await Promise.all(list.keys.map((k) => env.DB.get(k.name).then((v) => JSON.parse(v))))).sort((a, b) => b.createdAt - a.createdAt);
  const rows = orders.map((o) => `<tr><td>${new Date(o.createdAt).toISOString().slice(0, 16).replace("T", " ")}</td><td>${esc(o.id)}</td><td>${esc(o.plan?.name)}</td>
    <td>${money(o.price, o.currency)}</td><td>${esc(o.provider || "")}</td>
    <td class="${o.status === "paid" ? "ok" : o.status === "paid_no_code" ? "bad" : "mut"}">${esc(o.status)}${o.error ? "<br><span class='bad'>" + esc(o.error) + "</span>" : ""}</td>
    <td>${esc(o.code || "")}${o.status === "paid_no_code" ? `<form method="post" action="/admin/retry"><input type="hidden" name="id" value="${esc(o.id)}"><button class="alt">Retry</button></form>` : ""}</td></tr>`).join("");
  const paid = orders.filter((o) => o.code);
  const total = paid.reduce((s, o) => s + (o.price || 0), 0);
  return html(page("Admin", `${nav}<h1>Orders</h1><p class="mut">${paid.length} paid orders · ${money(total, orders[0]?.currency)} total</p>
    <table><tr><th>Date (UTC)</th><th>Order</th><th>Plan</th><th>Price</th><th>Via</th><th>Status</th><th>Code</th></tr>${rows || '<tr><td colspan="7" class="mut">No orders yet.</td></tr>'}</table>`));
}

async function adminPlans(env, msg = "") {
  const plans = await loadPlans(env);
  const st = await loadSettings(env);
  const row = (p, i) => `<tr class="small">
    <td><input name="id${i}" value="${esc(p.id)}" placeholder="id" size="8"></td><td><input name="name${i}" value="${esc(p.name)}" placeholder="Name"></td>
    <td><input name="price${i}" value="${esc(p.price ? (p.price / 100).toFixed(2) : "")}" size="6" placeholder="3.00"></td>
    <td><input name="dataMb${i}" value="${esc(p.dataMb || "")}" size="7" placeholder="MB"></td><td><input name="timeMin${i}" value="${esc(p.timeMin || "")}" size="5" placeholder="min"></td>
    <td><input name="validityHours${i}" value="${esc(p.validityHours || "")}" size="5" placeholder="h"></td><td><input name="maxDevices${i}" value="${esc(p.maxDevices || 1)}" size="3"></td>
    <td><input name="description${i}" value="${esc(p.description || "")}" placeholder="Short text"></td></tr>`;
  const all = [...plans, { id: "", name: "" }, { id: "", name: "" }];
  return html(page("Plans", `${nav}<h1>Plans</h1>${msg}<form method="post" action="/admin/plans" class="card" style="overflow-x:auto">
    <table><tr><th>ID</th><th>Name</th><th>Price (${esc(st.currency.toUpperCase())})</th><th>Data MB</th><th>Minutes</th><th>Valid h</th><th>Devices</th><th>Description</th></tr>${all.map(row).join("")}</table>
    <input type="hidden" name="n" value="${all.length}"><p class="mut">Empty fields mean unlimited. A row without ID or name is removed. “Valid h” counts from the first use.</p><p><button>Save</button></p></form>`));
}

async function savePlans(env, form) {
  const n = Math.min(60, parseInt(form.get("n"), 10) || 0);
  const num = (v) => Math.max(0, Math.round(Number(String(v || "0").replace(",", ".")) || 0));
  const plans = [];
  for (let i = 0; i < n; i++) {
    const id = String(form.get("id" + i) || "").trim().replace(/[^a-z0-9_-]/gi, "").slice(0, 24);
    const name = String(form.get("name" + i) || "").trim().slice(0, 60);
    if (!id || !name) continue;
    plans.push({
      id, name, description: String(form.get("description" + i) || "").slice(0, 160),
      price: Math.round((Number(String(form.get("price" + i) || "0").replace(",", ".")) || 0) * 100),
      dataMb: num(form.get("dataMb" + i)), timeMin: num(form.get("timeMin" + i)), validityHours: num(form.get("validityHours" + i)),
      maxDevices: Math.min(255, Math.max(1, num(form.get("maxDevices" + i)) || 1)),
    });
  }
  await env.DB.put("plans", JSON.stringify(plans));
}

async function adminSettings(env, url, msg = "") {
  const st = await loadSettings(env);
  const f = st._fromEnv;
  const field = (k, label, opts = {}) => {
    const secret = SETTING_KEYS[k].secret;
    const note = f[k] ? '<span class="mut"> (set as Worker secret, overrides this field)</span>' : secret && st[k] ? '<span class="mut"> (saved, leave empty to keep)</span>' : "";
    return `<label>${label}${note}</label><input name="${k}" ${secret ? 'type="password" autocomplete="off"' : ""} value="${secret ? "" : esc(st[k])}" placeholder="${esc(opts.ph || "")}">`;
  };
  return html(page("Settings", `${nav}<h1>Payments &amp; backend</h1>${msg}
  <form method="post" action="/admin/settings" class="card">
    <h2 style="margin-top:0">Shop</h2>
    ${field("siteName", "Shop name")}${field("currency", "Currency (ISO code, e.g. eur, usd, chf)")}
    <h2>Codes</h2>
    <label>How to create codes</label><select name="mode"><option value="signed" ${st.mode === "signed" ? "selected" : ""}>Signed offline codes (backend key)</option><option value="api" ${st.mode === "api" ? "selected" : ""}>Phone REST API (tunnel needed)</option></select>
    ${field("backendKey", "Backend key (64 hex characters, from the app: Settings → Sales → Backend key)")}
    ${field("phoneApiUrl", "Phone API URL (API mode only)", { ph: "https://hotspot.example.com" })}${field("phoneApiKey", "Phone API key (cph_…)")}
    ${field("redeemDays", "Codes must be used within … days")}
    <h2>Stripe</h2>
    ${field("stripeSecret", "Secret key (sk_live_… or sk_test_…)")}${field("stripeWebhookSecret", "Webhook signing secret (whsec_…)")}
    <p class="mut">Webhook endpoint: <b>${esc(url.origin)}/webhook/stripe</b>, event <b>checkout.session.completed</b> (and <b>checkout.session.async_payment_succeeded</b> for delayed methods).</p>
    <h2>PayPal</h2>
    ${field("paypalClientId", "Client ID")}${field("paypalSecret", "Secret")}
    <label><input type="checkbox" name="paypalLive" value="1" style="width:auto" ${st.paypalLive ? "checked" : ""}> Live mode (otherwise sandbox)</label>
    <p><button>Save</button></p></form>
  <form method="post" action="/admin/test" class="card" style="margin-top:14px"><h2 style="margin-top:0">Test</h2><p class="mut">Creates a signed test code with the saved backend key, or calls the phone API status endpoint.</p><button class="alt">Run test</button></form>`));
}

async function saveSettings(env, form) {
  const saved = JSON.parse((await env.DB.get("settings")) || "{}");
  for (const [k, m] of Object.entries(SETTING_KEYS)) {
    if (k === "paypalLive") { saved.paypalLive = form.get("paypalLive") ? "1" : ""; continue; }
    const v = String(form.get(k) ?? "").trim();
    if (m.secret && !v) continue; // empty secret field = keep
    if (k === "currency" && !/^[a-z]{3}$/i.test(v)) continue;
    if (k === "mode" && !["signed", "api"].includes(v)) continue;
    if (k === "backendKey" && v && !/^[0-9a-f]{64}$/i.test(v)) throw new Error("Backend key must be 64 hex characters");
    if (k === "currency") saved[k] = v.toLowerCase(); else saved[k] = v;
  }
  await env.DB.put("settings", JSON.stringify(saved));
}

function issuePage(extra = "") {
  return html(page("Create code", `${nav}<h1>Create a code manually</h1>${extra}<form method="post" action="/admin/issue" class="card">
    <label>Plan</label><select name="plan" id="plan"></select><label>Note (shown in the phone's voucher list)</label><input name="note" placeholder="e.g. gift for Alex">
    <p><button>Create</button></p></form>
    <script>fetch("/admin/plans.json").then(r=>r.json()).then(l=>{plan.innerHTML=l.map(p=>'<option value="'+p.id+'">'+p.name.replace(/</g,"&lt;")+'</option>').join("")})</script>`));
}

async function admin(env, req, url) {
  if (!env.ADMIN_PASSWORD) return html(page("Admin", "<h1>Admin disabled</h1><p>Set the ADMIN_PASSWORD secret: <code>npx wrangler secret put ADMIN_PASSWORD</code></p>"), 503);
  const p = url.pathname;
  if (p === "/admin/login" && req.method === "POST") {
    if (!sameOrigin(req, url)) return new Response("forbidden", { status: 403 });
    const pw = String((await req.formData()).get("password") || "");
    // brute-force brake: 10 failures per hour per IP
    const ip = req.headers.get("cf-connecting-ip") || "x";
    const key = "fail:" + ip, fails = parseInt((await env.DB.get(key)) || "0", 10);
    if (fails >= 10) return loginPage('<p class="bad">Too many attempts. Try again later.</p>');
    if (!safeEqual(hex(await hmac(enc.encode("pw"), pw)), hex(await hmac(enc.encode("pw"), env.ADMIN_PASSWORD)))) {
      await env.DB.put(key, String(fails + 1), { expirationTtl: 3600 });
      return loginPage('<p class="bad">Wrong password.</p>');
    }
    return redirect("/admin", { "set-cookie": await sessionCookie(env) });
  }
  if (!(await isAdmin(env, req))) return loginPage();
  if (req.method === "POST" && !sameOrigin(req, url)) return new Response("forbidden", { status: 403 });

  if (p === "/admin/logout" && req.method === "POST") return redirect("/admin", { "set-cookie": "s=; Path=/admin; Max-Age=0; HttpOnly; Secure; SameSite=Strict" });
  if (p === "/admin" || p === "/admin/") return adminOrders(env);
  if (p === "/admin/plans.json") return new Response(JSON.stringify(await loadPlans(env)), { headers: { "content-type": "application/json" } });
  if (p === "/admin/plans") {
    if (req.method === "POST") { await savePlans(env, await req.formData()); return adminPlans(env, '<p class="ok">Saved.</p>'); }
    return adminPlans(env);
  }
  if (p === "/admin/settings") {
    if (req.method === "POST") {
      try { await saveSettings(env, await req.formData()); } catch (e) { return adminSettings(env, url, `<p class="bad">${esc(e.message)}</p>`); }
      return adminSettings(env, url, '<p class="ok">Saved.</p>');
    }
    return adminSettings(env, url);
  }
  if (p === "/admin/test" && req.method === "POST") {
    const st = await loadSettings(env);
    try {
      if (st.mode === "api") {
        const r = await fetch(st.phoneApiUrl.replace(/\/+$/, "") + "/v1/status", { headers: { authorization: "Bearer " + st.phoneApiKey } });
        const j = await r.json();
        return adminSettings(env, url, `<p class="${r.ok ? "ok" : "bad"}">Phone API: ${esc(JSON.stringify(j))}</p>`);
      }
      const code = await makeCode(env, st, { dataMb: 1, validityHours: 1, maxDevices: 1 }, "test-" + rand(4), "test");
      return adminSettings(env, url, `<p class="ok">Signed test code (1 MB, 1 h): <b>${esc(code)}</b>. Enter it in the portal to check the key matches.</p>`);
    } catch (e) {
      return adminSettings(env, url, `<p class="bad">${esc(e.message)}</p>`);
    }
  }
  if (p === "/admin/issue") {
    if (req.method === "POST") {
      const form = await req.formData();
      const plan = (await loadPlans(env)).find((x) => x.id === form.get("plan"));
      if (!plan) return issuePage('<p class="bad">Unknown plan.</p>');
      const id = "m" + rand(7);
      const o = { id, token: rand(16), plan, price: 0, currency: (await loadSettings(env)).currency, status: "pending", provider: "manual", createdAt: Date.now() };
      await putOrder(env, o);
      const r = await fulfil(env, id, "manual", String(form.get("note") || ""));
      return issuePage(r.code ? `<p class="ok">Code: <span class="code">${esc(r.code)}</span></p>` : `<p class="bad">${esc(r.error)}</p>`);
    }
    return issuePage();
  }
  if (p === "/admin/retry" && req.method === "POST") {
    const id = String((await req.formData()).get("id") || "");
    const o = await getOrder(env, id);
    if (o && !o.code) { o.status = "pending"; await putOrder(env, o); await fulfil(env, id, o.provider, o.paymentRef); }
    return redirect("/admin");
  }
  return new Response("not found", { status: 404 });
}

/* ------------------------------------------------------------------ router */

export default {
  async fetch(req, env) {
    const url = new URL(req.url);
    const p = url.pathname;
    try {
      if (p === "/" && req.method === "GET") return await shopPage(env, url);
      if (p === "/buy" && req.method === "POST") return await buy(env, req, url);
      if (p === "/webhook/stripe" && req.method === "POST") return await stripeWebhook(env, req);
      if (p === "/paypal/return") return await paypalReturn(env, url);
      const m = /^\/order\/([0-9a-f]+)$/.exec(p);
      if (m) { await checkStripeOrder(env, m[1]); return await orderPage(env, m[1], url.searchParams.get("t")); }
      if (p.startsWith("/admin")) return await admin(env, req, url);
      return new Response("not found", { status: 404 });
    } catch (e) {
      return html(page("Error", `<h1>Something went wrong</h1><p class="mut">${esc(e.message || e)}</p>`), 500);
    }
  },
};
