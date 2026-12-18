# Paid hotspot: vouchers, signed codes and the admin API

Sell WiFi access on a website. Your backend creates **voucher codes**, the customer types a code on the
portal page, and the phone grants access with the plan that code carries.

> Quick overview with a diagram and a sandbox example: see the [README](../README.md#paid-hotspot).

A plan can combine any of these (0 = unlimited):

| Field | Meaning |
|---|---|
| `dataMb` | Data volume in MB, shared by all devices of the code |
| `timeMin` | Online time in minutes, shared by all devices of the code |
| `validityHours` | Lifetime counted from the first use |
| `maxDevices` | How many devices may use the same code (1–255) |
| `redeemBy` | Deadline for the first use (optional) |

> Status: the feature builds in CI but has not been run on a device yet. Test with a small plan first.

## Two ways to get codes

| | Signed codes | REST API |
|---|---|---|
| Phone must be reachable | **No** | Yes (tunnel/VPN) |
| Backend creates codes | Offline, with a shared secret | By calling the phone |
| Can be revoked / listed | No (only by rotating the secret) | Yes |
| Usage visible to the backend | No | Yes |

You can use both at once. Vouchers made in the app, by the API and signed ones all share the same portal field.

Enable them in the app under **Settings → Sales → Vouchers & paid hotspot**.

## Redemption flow

1. Guest connects to the hotspot and opens the portal page.
2. Guest enters the code (the same field as the normal access code).
3. The portal checks, in this order: the normal access code, then vouchers (stored, then signed).
4. On success the device is authorized. The quota is shared by all devices that used this code.
5. When data, time or validity run out, or the code is revoked, the device is signed out on the next service tick (~3 s).

Wrong codes count toward the portal's rate limit. Possible errors: `invalid`, `revoked`, `expired`, `used_up`, `device_limit`.

Codes are written as `XXXX-XXXX-XXXX` (random, 12 characters) or in groups of five (signed, 24+ characters). Input is
normalized: case, dashes and spaces do not matter, `O`→`0`, `I`/`L`→`1`, `U`→`V`.

## Admin REST API

Enable it in the app (default port `8787`). It uses plain HTTP and **must not be exposed directly to the internet**.
Put it behind Tailscale, WireGuard or a Cloudflare Tunnel. Hotspot clients cannot reach it. It only runs while the
portal service is running.

Authentication: `Authorization: Bearer cph_<64 hex>` (the key shown in the app). Ten wrong keys per minute from one IP
are answered with `429`.

| Method | Path | Purpose |
|---|---|---|
| GET | `/v1/status` | Service status |
| POST | `/v1/vouchers` | Create vouchers |
| GET | `/v1/vouchers?ref=&state=` | List, filter by `ref` or state |
| GET | `/v1/vouchers/{code}` | One voucher incl. usage |
| POST | `/v1/vouchers/{code}/revoke` | Block |
| POST | `/v1/vouchers/{code}/restore` | Unblock |
| DELETE | `/v1/vouchers/{code}` | Delete (devices lose access) |

Create:

```bash
curl -X POST http://phone.tailnet:8787/v1/vouchers \
  -H "Authorization: Bearer $CPH_KEY" -H "Content-Type: application/json" \
  -d '{"count":1,"dataMb":5120,"validityHours":24,"maxDevices":2,"redeemByHours":720,"ref":"order-1042","note":"Day pass"}'
```

Fields: `count` (1–500), `dataMb`, `timeMin`, `validityHours`, `maxDevices`, `redeemBy` (unix seconds) or
`redeemByHours` (from now), `note`, `ref`.

`ref` makes creation **idempotent**: repeating the call with the same `ref` returns the existing vouchers with
status `200` and `"idempotent": true` instead of creating new ones. Use your order id, so a retried webhook never
sells two codes. A new voucher answers `201`.

States: `UNUSED`, `ACTIVE`, `EXPIRED`, `USED_UP`, `REVOKED`.

## Ready-made shop

[`examples/paid-hotspot-worker`](../examples/paid-hotspot-worker) is a complete example shop for Cloudflare Workers: Stripe and PayPal checkout, order pages, an admin panel for plans and API keys, and the backend key or API integration described here.

## Example: selling on a website

1. Customer pays (Stripe, PayPal, BTCPay, …). Your backend receives the payment webhook.
2. The backend calls `POST /v1/vouchers` with `ref` = order id and the purchased plan.
3. The backend shows/mails the returned code. (With signed codes it computes the code locally instead.)
4. Customer enters the code on the portal page.

A retry of step 2 is safe thanks to `ref`. If the phone is offline, use signed codes or queue and retry.

## Signed codes

Your backend can mint codes without talking to the phone. The phone verifies them with the same secret
(**Backend key** in the app; 64 hex characters = 32 bytes). Anyone with the secret can mint unlimited codes, so keep
it on the server only.

Layout (varints are little-endian base-128, like protobuf):

```
0x01 | varint dataMb | varint timeMin | varint validityHours | maxDevices (1 byte)
     | varint redeemByDay (days since 1970-01-01, 0 = none) | nonce (5 random bytes)
     | tag = first 6 bytes of HMAC-SHA256(key = secret bytes, message = everything before)
```

The result is encoded as Crockford base32 (`0123456789ABCDEFGHJKMNPQRSTVWXYZ`, MSB first, last character padded with
zero bits) and shown in groups of five.

Reference implementations (the two produce identical codes):

- Node.js: [`examples/voucher-sign.js`](examples/voucher-sign.js)
- Python: [`examples/voucher_sign.py`](examples/voucher_sign.py)

On first redemption the phone stores a normal voucher record for the code, so a signed code is **single use per record**:
the quota, the device limit and the expiry apply like for any other voucher. A signed code that was already
redeemed cannot be redeemed twice as a fresh one.

## Walled garden: reach the shop before login

Under **Walled garden** (same screen) you can list domains that guests may open **without** a code, e.g. your shop and
your payment provider. The host of the shop link is added automatically. Subdomains are included; buttons add typical
Stripe and PayPal domains.

How it works: the hotspot's DNS server answers listed domains with the real addresses (IPv4 only) and opens exactly
those addresses in the firewall for everyone on the hotspot. Everything else still goes to the portal. Addresses nobody
resolved for two hours are closed again. Private and local addresses are never opened.

Payment pages load scripts and frames from several domains. If checkout hangs, a domain is missing: add it to the list.

## Back to the login page without copying the code

The portal adds its own address to the shop link: `https://shop.example/?portal=http%3A%2F%2F192.168.43.1%3A8080`.
A shop can use it to send the customer back after paying:

1. The shop remembers `portal` with the order (the example shop does, and only accepts private `http://` addresses, so nobody can use it as an open redirect).
2. On the order page it shows a **Connect now** button (and redirects after a few seconds) to `<portal>/?code=<code>`.
3. The portal page fills in the code from `?code=` and signs in automatically.

The built-in portal page supports this. A custom portal page can read `portalUrl` from `/api/status` and the `code` query parameter itself.

## Not losing the code

- After signing in with a voucher, the portal's status page shows the code (with a copy button), the remaining quota, the expiry and the portal address.
  That page is reachable any time on the hotspot WiFi at `http://<gateway>:8080` (shown on the page), so guests can bookmark it.
- The device stays signed in on reconnect; the code is only needed again for **other** devices (up to `maxDevices`).
- The shop's order page keeps the code too (it is the link the customer was sent to after paying).
- The portal also answers the captive-portal API (RFC 8908, `/captive-api`) with a `venue-info-url` for signed-in clients.
  Android only shows its "connected, tap to view website" entry when the network announces that API through DHCP option 114 or
  router advertisements, which the phone's built-in hotspot does not let apps configure. So do not rely on it.

## Security notes

- Rotate keys in the app if they leak. Rotating the **Backend key** invalidates all signed codes not yet redeemed; rotating the **API key** locks out the old backend.
- Wiping the app data also wipes redemption records. Signed codes that were already used would then be redeemable again until they expire (`redeemBy`). Set a deadline on signed codes.
- Use `maxDevices = 1` unless you want sharing. MAC randomization means one phone can look like several devices after "forget network".
- The 12-character random codes have 60 bits of entropy; wrong guesses are rate limited.

## Limitations

- The walled garden (below) needs the guest to use the hotspot's DNS. Browsers with their own DNS-over-HTTPS or a strict Private DNS setting bypass it and will not reach the shop before login.
- The API and the portal only run while the service runs (the home screen "Start" button).
- State lives on the phone. There is no central server, and no refunds beyond revoking codes.
- Not verified on real devices yet.
