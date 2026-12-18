# Paid hotspot shop (Cloudflare Workers)

A small, dependency-free example shop for [Captive Hotspot](../../README.md) vouchers.

- Shop page with your plans, **Stripe Checkout** and **PayPal**
- After payment the customer sees a voucher code on a private order page
- Codes are made **offline** with the backend key from the app (signed codes), or by calling the phone's **REST API**
- **Admin panel** at `/admin`: orders, plans, payment keys, backend key, manual codes, connection test
- Orders are idempotent: a repeated webhook or page reload never creates a second code

It is an example to adapt, not a finished product. It was tested with mocked Stripe, PayPal and phone responses (`npm test`), not against the live services.

## Example deployment (sandbox)

A running test instance: https://ebd1ee55-captivehotspot.seiteistkrass.workers.dev/ (admin at `/admin`, Stripe webhook at `/webhook/stripe`).
It uses Stripe and PayPal sandbox keys and this demo backend key, which is public and only meant for trying things out:

```
d07ab20f5aa0a5c8fdc8f9b5238b011affd12bc56785548751722e94cf9f37b1
```

Import it in the app (Settings → Sales → Vouchers → *Backend key* → *Import*) to accept the codes this shop creates.
Use your own key for a real hotspot.

## Set up

You need a Cloudflare account and Node.js.

```bash
cd examples/paid-hotspot-worker
npm install
npx wrangler login
npx wrangler kv namespace create DB      # copy the printed id into wrangler.toml
npx wrangler secret put ADMIN_PASSWORD   # choose a long password
npx wrangler deploy
```

Open `https://paid-hotspot-shop.<your-subdomain>.workers.dev/admin`, sign in and open **Payments & backend**:

1. **Backend key**: in the app, Settings → Sales → Vouchers → *Backend key* → tap to copy. Paste it here. (Signed mode.)
2. **Stripe**: paste the secret key (`sk_test_…` first). Create a webhook endpoint in the Stripe dashboard (Developers → Webhooks) pointing to `https://<your-worker>/webhook/stripe` with the event `checkout.session.completed` (and `checkout.session.async_payment_succeeded` if you accept delayed methods). Paste its signing secret (`whsec_…`).
3. **PayPal** (optional): create a REST app at developer.paypal.com, paste client ID and secret. Sandbox until you tick *Live mode*.
4. Press **Run test** to create a test code, enter it on the hotspot portal to check that the key matches.
5. Edit your **Plans** (price, data, time, validity, devices).
6. In the app set the **shop link** to your worker URL and enable the **walled garden**, so guests can open the shop before they log in. Add the domains your payment provider needs (buttons for Stripe and PayPal exist).

Instead of saving keys in the panel you can store them as Worker secrets, which always win over the panel:
`BACKEND_KEY`, `PHONE_API_KEY`, `PHONE_API_URL`, `STRIPE_SECRET`, `STRIPE_WEBHOOK_SECRET`, `PAYPAL_CLIENT_ID`, `PAYPAL_SECRET`
(`npx wrangler secret put NAME`). This is the safer choice for production, because KV values are readable by anyone with access to your Cloudflare account.

## Signed or API mode?

| | Signed (default) | API |
|---|---|---|
| Phone must be online | No | Yes, reachable from Cloudflare |
| Setup | Paste backend key | Tunnel + API key |
| Revoke a code | No | Yes (in the app) |
| Idempotency | Same order always gives the same code | `ref` = order id |

API mode needs a public HTTPS URL for the phone, e.g. a Cloudflare Tunnel (`cloudflared`) running on a computer that can reach the phone, or on the phone with Termux. Never expose the plain HTTP port. See [../../docs/PAID_HOTSPOT.md](../../docs/PAID_HOTSPOT.md).

## How an order flows

1. `POST /buy`: creates an order (random id and secret token) and sends the customer to Stripe or PayPal.
2. Stripe calls `/webhook/stripe` (signature checked, 5 minute tolerance); for PayPal the customer returns to `/paypal/return`, where the payment is captured.
3. The order is fulfilled once: a code is created and stored with the order.
4. `/order/<id>?t=<token>` shows the code. If the webhook is late, this page asks Stripe directly.
5. If creating the code fails (e.g. phone offline), the order stays `paid_no_code`; fix the cause and press **Retry** in the admin orders list.

## Back to the hotspot

The portal's shop link carries `?portal=<hotspot address>`. The shop keeps it with the order, and the order page shows a
**Connect now** button (with an 8 second automatic redirect) that opens `<hotspot address>/?code=<code>`: the portal fills in the
code and signs the guest in, no copying and no clicking back. Only private `http://` addresses are accepted as `portal`.

## Security notes

- The admin cookie is `HttpOnly; Secure; SameSite=Strict` and limited to `/admin`. Login attempts are limited to 10 failures per hour per IP. Put Cloudflare Access in front of `/admin*` for stronger protection.
- The backend key lets anyone mint codes. Treat it like a payment key, rotate it in the app if it leaks (then update it here).
- Orders store no card data. Customer emails are not collected; add Stripe's `customer_email`/receipts if you want them.
- Taxes, refunds and invoices are up to you and your payment provider. A refund does not revoke a signed code; in API mode you can revoke it in the app.

## Test locally

```bash
npm test                  # mocked end-to-end test, no Cloudflare needed
npx wrangler dev          # run locally (put secrets in .dev.vars)
```
