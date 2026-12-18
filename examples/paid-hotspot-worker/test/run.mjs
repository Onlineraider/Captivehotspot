// Local test without Cloudflare: fake KV and mocked outgoing requests.
import assert from "node:assert/strict";
import { createHmac } from "node:crypto";
import { execFileSync } from "node:child_process";
import worker, { signCode, validPortal } from "../src/index.js";

class KV {
  m = new Map();
  async get(k) { return this.m.has(k) ? this.m.get(k) : null; }
  async put(k, v) { this.m.set(k, v); }
  async list({ prefix }) { return { keys: [...this.m.keys()].filter((k) => k.startsWith(prefix)).map((name) => ({ name })) }; }
}
const KEY = "ab".repeat(32);
const env = { DB: new KV(), ADMIN_PASSWORD: "pw123" };
const calls = [];
globalThis.fetch = async (url, init = {}) => {
  url = String(url);
  calls.push({ url, init });
  const j = (o, s = 200) => new Response(JSON.stringify(o), { status: s, headers: { "content-type": "application/json" } });
  if (url.endsWith("/v1/checkout/sessions")) return j({ id: "cs_1", url: "https://checkout.stripe.test/cs_1" });
  if (url.includes("/v1/checkout/sessions/cs_1")) return j({ id: "cs_1", payment_status: "paid", payment_intent: "pi_1" });
  if (url.endsWith("/v1/oauth2/token")) return j({ access_token: "tok" });
  if (url.endsWith("/v2/checkout/orders")) return j({ id: "PP1", links: [{ rel: "approve", href: "https://paypal.test/approve" }] });
  if (url.endsWith("/capture")) return j({ id: "CAP1", status: "COMPLETED" });
  if (url.endsWith("/v1/vouchers")) return j({ ok: true, vouchers: [{ code: "ABCD-EFGH-JKMN" }] }, 201);
  if (url.endsWith("/v1/status")) return j({ ok: true });
  throw new Error("unexpected fetch " + url);
};

const call = (path, init = {}) => worker.fetch(new Request("https://shop.test" + path, init), env);
const form = (o) => ({ method: "POST", headers: { "content-type": "application/x-www-form-urlencoded", origin: "https://shop.test" }, body: new URLSearchParams(o).toString() });
let cookie = "";
const adm = (path, init = {}) => call(path, { ...init, headers: { ...(init.headers || {}), cookie } });
const text = (r) => r.text();

// 1. signing matches the Python reference implementation
{
  const nonce = Uint8Array.from([1, 2, 3, 4, 5]);
  const js = await signCode(KEY, { dataMb: 1024, timeMin: 0, validityHours: 24, maxDevices: 2 }, Math.floor(1800000000 / 86400), nonce);
  const py = execFileSync("python3", ["-c", `import sys;sys.path.insert(0,'../../docs/examples');from voucher_sign import sign_code;print(sign_code('${KEY}',1024,0,24,2,1800000000,bytes([1,2,3,4,5])))`], { cwd: new URL("..", import.meta.url).pathname }).toString().trim();
  assert.equal(js, py);
}

// 2. admin protection and login
assert.match(await text(await call("/admin")), /Password/);
assert.equal((await call("/admin/settings", form({ siteName: "x" }))).status, 200); // shows login, saves nothing
assert.equal(env.DB.m.has("settings"), false);
assert.match(await text(await call("/admin/login", form({ password: "wrong" }))), /Wrong password/);
{
  const r = await call("/admin/login", form({ password: "pw123" }));
  assert.equal(r.status, 303);
  cookie = r.headers.get("set-cookie").split(";")[0];
}
assert.match(await text(await adm("/admin")), /No orders yet/);
assert.equal((await adm("/admin/settings", { method: "POST", headers: { "content-type": "application/x-www-form-urlencoded", origin: "https://evil.test" }, body: "siteName=x" })).status, 403);

// 3. settings and plans
let r = await adm("/admin/settings", form({ siteName: "Cafe WiFi", currency: "EUR", mode: "signed", backendKey: KEY, stripeSecret: "sk_test_1", stripeWebhookSecret: "whsec_1", redeemDays: "30", paypalClientId: "cid", paypalSecret: "psec" }));
assert.match(await text(r), /Saved/);
assert.match(await text(await adm("/admin/settings")), /saved, leave empty to keep/);
assert.equal((await adm("/admin/settings", form({ backendKey: "nothex" }))).status, 200);
r = await adm("/admin/plans", form({ n: "3", id0: "day", name0: "Day", price0: "3,50", dataMb0: "1000", validityHours0: "24", maxDevices0: "1", id1: "", name1: "", id2: "wk", name2: "Week", price2: "10", maxDevices2: "2" }));
assert.match(await text(r), /Saved/);
const plans = JSON.parse(env.DB.m.get("plans"));
assert.equal(plans.length, 2); assert.equal(plans[0].price, 350); assert.equal(plans[1].maxDevices, 2);

// 4. shop + Stripe checkout
assert.match(await text(await call("/")), /Cafe WiFi[\s\S]*€3\.50[\s\S]*Pay by card[\s\S]*PayPal/);
r = await call("/buy", form({ plan: "day", provider: "stripe" }));
assert.equal(r.status, 303); assert.equal(r.headers.get("location"), "https://checkout.stripe.test/cs_1");
const sent = new URLSearchParams(calls.at(-1).init.body);
assert.equal(sent.get("line_items[0][price_data][unit_amount]"), "350"); assert.equal(sent.get("line_items[0][price_data][currency]"), "eur");
const order = JSON.parse(env.DB.m.get([...env.DB.m.keys()].find((k) => k.startsWith("order:"))));
assert.equal(order.status, "pending");
assert.equal(new URL(sent.get("success_url")).searchParams.get("t"), order.token);

// 5. webhook: bad signature rejected, valid one fulfils exactly once with a stable code
const event = JSON.stringify({ type: "checkout.session.completed", data: { object: { id: "cs_1", payment_status: "paid", payment_intent: "pi_1", metadata: { order_id: order.id } } } });
const sig = (body, t = Math.floor(Date.now() / 1000), secret = "whsec_1") => `t=${t},v1=${createHmac("sha256", secret).update(`${t}.${body}`).digest("hex")}`;
assert.equal((await call("/webhook/stripe", { method: "POST", headers: { "stripe-signature": sig(event, undefined, "other") }, body: event })).status, 400);
assert.equal((await call("/webhook/stripe", { method: "POST", headers: { "stripe-signature": sig(event, 1000) }, body: event })).status, 400);
assert.equal((await call("/webhook/stripe", { method: "POST", headers: { "stripe-signature": sig(event) }, body: event })).status, 200);
const code1 = JSON.parse(env.DB.m.get("order:" + order.id)).code;
assert.match(code1, /^[0-9A-Z]{5}(-[0-9A-Z]{1,5})+$/);
await call("/webhook/stripe", { method: "POST", headers: { "stripe-signature": sig(event) }, body: event });
assert.equal(JSON.parse(env.DB.m.get("order:" + order.id)).code, code1);

// 6. order page needs the token
assert.equal((await call(`/order/${order.id}?t=wrong`)).status, 404);
assert.match(await text(await call(`/order/${order.id}?t=${order.token}`)), new RegExp(code1));

// 7. webhook late: order page asks Stripe itself
await call("/buy", form({ plan: "wk", provider: "stripe" }));
const o2k = [...env.DB.m.keys()].filter((k) => k.startsWith("order:")).find((k) => k !== "order:" + order.id);
const o2 = JSON.parse(env.DB.m.get(o2k));
o2.stripeSession = "cs_1"; env.DB.m.set(o2k, JSON.stringify(o2));
assert.match(await text(await call(`/order/${o2.id}?t=${o2.token}`)), /Thank you/);

// 8. PayPal
r = await call("/buy", form({ plan: "day", provider: "paypal" }));
assert.equal(r.headers.get("location"), "https://paypal.test/approve");
const o3k = [...env.DB.m.keys()].filter((k) => k.startsWith("order:")).find((k) => ![order.id, o2.id].some((i) => k === "order:" + i));
const o3 = JSON.parse(env.DB.m.get(o3k));
r = await call(`/paypal/return?o=${o3.id}&t=${o3.token}&token=PP1`);
assert.equal(r.status, 303);
assert.ok(JSON.parse(env.DB.m.get(o3k)).code);
assert.equal((await call(`/paypal/return?o=${o3.id}&t=bad`)).status, 404);

// 9. API mode: asks the phone with the order id as ref
await adm("/admin/settings", form({ mode: "api", redeemDays: "30", phoneApiUrl: "https://hotspot.test/", phoneApiKey: "cph_x" }));
r = await adm("/admin/issue", form({ plan: "day", note: "gift" }));
assert.match(await text(r), /ABCD-EFGH-JKMN/);
const api = calls.filter((c) => c.url === "https://hotspot.test/v1/vouchers").at(-1);
assert.equal(api.init.headers.authorization, "Bearer cph_x");
const body = JSON.parse(api.init.body);
assert.match(body.ref, /^m[0-9a-f]+$/); assert.equal(body.dataMb, 1000); assert.equal(body.redeemByHours, 720);
assert.match(await text(await adm("/admin/test", { method: "POST", headers: { origin: "https://shop.test" } })), /Phone API/);

// 10. return to the hotspot: only private http addresses are accepted
assert.equal(validPortal("http://192.168.43.1:8080/x?y"), "http://192.168.43.1:8080");
assert.equal(validPortal("http://10.1.2.3"), "http://10.1.2.3");
for (const bad of ["https://192.168.1.1", "http://evil.example.com", "http://1.2.3.4", "javascript:alert(1)", "http://user:pw@192.168.1.1", "", "http://192.168.1.1.evil.com"]) assert.equal(validPortal(bad), "", bad);
assert.match(await text(await call("/?portal=" + encodeURIComponent("http://192.168.43.1:8080"))), /name="portal" value="http:\/\/192\.168\.43\.1:8080"/);
assert.doesNotMatch(await text(await call("/?portal=" + encodeURIComponent("http://evil.example.com"))), /evil\.example/);
await adm("/admin/settings", form({ mode: "signed" }));
r = await call("/buy", form({ plan: "day", provider: "stripe", portal: "http://192.168.43.1:8080" }));
assert.match(new URLSearchParams(calls.at(-1).init.body).get("cancel_url"), /portal=http%3A%2F%2F192\.168\.43\.1%3A8080/);
const o4k = [...env.DB.m.keys()].filter((k) => k.startsWith("order:")).sort((a, b) => JSON.parse(env.DB.m.get(b)).createdAt - JSON.parse(env.DB.m.get(a)).createdAt)[0];
const o4 = JSON.parse(env.DB.m.get(o4k));
assert.equal(o4.portal, "http://192.168.43.1:8080");
await fulfil_via_webhook(o4.id);
const page4 = await text(await call(`/order/${o4.id}?t=${o4.token}`));
assert.match(page4, /Connect now/); assert.match(page4, /http:\/\/192\.168\.43\.1:8080\/\?code=/);
async function fulfil_via_webhook(id) {
  const ev = JSON.stringify({ type: "checkout.session.completed", data: { object: { id: "cs_x", payment_status: "paid", metadata: { order_id: id } } } });
  await call("/webhook/stripe", { method: "POST", headers: { "stripe-signature": sig(ev) }, body: ev });
}

// 11. orders list
const list = await text(await adm("/admin"));
assert.match(list, /stripe/); assert.match(list, /paypal/); assert.match(list, /manual/);
console.log("all tests passed");
