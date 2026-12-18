# Building your own portal site

Everything a custom captive portal page needs is documented here: how to import it, theming,
the JSON API (login, registration (with optional application text), usage/limits), and a complete example.
For the security model see [`AUTHENTICATION.md`](AUTHENTICATION.md).

## 1. Import

*Design → Captive portal website → Custom Website → Select* and pick

* a single `index.html`, or
* a `.zip` with `index.html` at the top level (or inside one top-level folder); ≤ 50 MB, ≤ 2000 files.

**Everything must be bundled**: before login clients can only reach the phone, so CDNs, web fonts and
external scripts do not load. Use relative URLs (`style.css`, `img/logo.png`).
Use **Preview** to test – it runs against the real server, validates codes/passwords and shows
limits, but never opens the firewall and stores nothing.
The menu next to *Select* offers a sample template ("Share sample template"); the same file is in
[`examples/custom-portal/index.html`](examples/custom-portal/index.html).

## 2. Title, text and theme

The app's *Portal title*, *Greeting text* and the accent color are available to your page:

| Mechanism | Example |
|---|---|
| Placeholders in `.html`/`.css` files (replaced when served, HTML-escaped) | `<title>{{title}}</title>`, `<p>{{greeting}}</p>`, `color: {{accent}}` |
| CSS variables | `<link rel="stylesheet" href="/api/theme.css">` → `--portal-accent`, `--portal-title` |
| JSON | `GET /api/status` → `title`, `greeting`, `accent` |

The switch **"Title, text & theme for the website"** (Design screen, custom mode) controls this.
*On*: your page receives the values configured in the app. *Off*: it receives the standard title
("Welcome to the Wi-Fi"), an empty greeting and the standard purple accent, and the fields are hidden –
useful when your page brings its own branding.

## 3. API reference

Same origin as the page (`http://<hotspot-ip>:8080/`). Send JSON (`Content-Type: application/json`)
or form data. All responses are JSON, never cached. `ok:false` responses carry `error` (machine
readable) and `message` (translated by the client's `Accept-Language`, ready to show).

### `GET /api/status`
```json
{
  "ok": true, "authenticated": false, "preview": false, "blocked": false,
  "ip": "192.168.43.12", "mac": "aa:bb:cc:11:22:33",
  "mode": "custom", "title": "Café Wi-Fi", "greeting": "Hello!", "accent": "#6750A4",
  "methods": { "open": false, "code": true, "account": true, "register": true, "approval": true },
  "registration": "none",
  "usage": { "...": "see /api/usage" },
  "timeoutMinutes": 60, "expiresAt": null
}
```
* `methods` tells you which forms to show. `open:true` = nothing configured, an empty login succeeds.
* `portalUrl`: the address of the portal (`http://<gateway>:8080`), added to the shop link as `?portal=`. A portal page can prefill and submit a code from the `code` query parameter (`/?code=XXXX`); the built-in page does so.
* `methods.voucher`: voucher codes are accepted. Send them in the same `code` field of the login. `methods.shopUrl` (optional) is a link to buy codes. After login `/api/status` contains a `voucher` object (`code`, `state`, `expiresAt`, `devices`, `maxDevices`). See [PAID_HOTSPOT.md](PAID_HOTSPOT.md).
* `methods.approval`: registration must be accepted by the admin → show an application text field (`message`).
* `registration`: `none | pending | approved | rejected` for this device (see §5).
* `webLog`: `true` while the admin logs visited domains – show a notice to your visitors.
* `expiresAt`: epoch **seconds** when the session ends, or `null`.

### `POST /api/login`
Fields (all optional): `code`, `username`, `password`.
`200 {"ok":true,"authenticated":true}` or an error:

| status | `error` | meaning |
|---|---|---|
| 401 | `invalid_credentials` | wrong code / user / password |
| 403 | `blocked` | device or username is blacklisted |
| 403 | `not_approved` / `rejected` | registration not accepted (yet) / declined |
| 403 | `limit_reached` | data or time limit used up; `message` includes the reset time |
| 429 | `rate_limited` | too many attempts; `retryAfter` seconds |
| 400 | `unknown_device` | MAC could not be determined – reconnect the Wi-Fi |

### `POST /api/register`
Needs *Allow registration via portal*. Stores a record in the app (*Access & accounts*) and – if
*Registrierungen automatisch freigeben* is on – logs the device in.
Fields: `username` (3–64, unique, optional), `password` (6–128, needs `username`, optional), plus
any custom fields (`email`, `name`, `phone`, …; key `[A-Za-z0-9_.-]{1,32}`, ≤ 16 fields, values ≤ 256 chars).
The field **`message`** is the *application text* (≤ 1000 chars) and is shown prominently to the admin.
Response: `{"ok":true,"approved":true,"authenticated":true}`; with admin approval required
`approved` and `authenticated` are `false` (see §5). Errors: `bad_username`, `bad_password`,
`username_taken` (409), `registration_disabled` (403), `already_pending` (409), `bad_request`.

### `GET /api/usage`
```json
{ "ok": true, "usage": {
  "enabled": true, "exceeded": false, "reason": null,
  "period": "daily", "binding": "both", "resetsAt": 1765584000,
  "data": { "limitBytes": 1073741824, "usedBytes": 52428800, "remainingBytes": 1021313024 },
  "time": { "limitSeconds": 7200, "usedSeconds": 600, "remainingSeconds": 6600 },
  "scopes": [ { "scope": "mac", "data": {…}, "time": {…} }, { "scope": "user", "data": {…}, "time": {…} } ]
} }
```
`data`/`time` are `null` if that limit is off. Top-level `data`/`time` show the **tightest** scope;
`scopes` lists each counter (device `mac`, username `user`). `period` is `daily | weekly | monthly | custom | total`,
`resetsAt` epoch seconds (`null` for `total`). The same object is embedded in `/api/status` as `usage`.

### `POST /api/logout`
Ends the session of the calling device.

### `GET /api/theme.css`
`:root{--portal-accent:#6750A4;--portal-title:"…";}`

### `GET /captive-api`
RFC 8908 document: `captive`, `user-portal-url`, `seconds-remaining`.

## 4. Limits (data and time)

*More → Limits* sets defaults for everybody; each device (*Devices → tap*) and each account
(*Access & accounts → tap*) can override them (empty = default, `0` = unlimited).

* **Data** = upload + download, counted from iptables byte counters of the client's whitelist rules.
  Because hardware/eBPF offload bypasses these counters, the app switches tethering offload off
  while the portal runs and a data limit is configured.
* **Time** = time the client is logged in *and* connected.
* **Period**: daily (00:00), weekly (Monday 00:00), monthly (1st), custom (N hours from first use), total (never resets).
* **Binding**: `Device (MAC)`, `Username`, or `Both`. With *Both* both counters run and
  exhausting either one blocks access. With *Username*, a client without a username (code/open
  login) is counted by MAC. Several devices of one username share the username counter.
* When exceeded the client is removed from the whitelist and sees the portal again; `/api/login`
  answers `limit_reached`. At the next reset access returns automatically (no new login needed).
* Admins can reset counters per device/user or all at once.

## 5. Applications (registration that needs approval)

There is no separate form: an application is a normal registration while *Auto-approve* is off.

1. Enable *Allow registration via portal* and switch *Auto-approve* off (*Access & accounts*).
2. `/api/status` then reports `methods.register: true` and `methods.approval: true`. Show your
   registration form with an extra text field and send it as `message` (the *Application text*).
3. `/api/register` answers `approved:false`; the record is *pending*. The app lists it under
   *Access & accounts* as a pending registration (the text is shown in the detail
   sheet); the admin chooses **Accept** or **Decline**.
4. Poll `/api/status`: `registration` becomes `approved` and – as soon as the applicant's device talks to
   the portal again – `authenticated` turns `true` automatically (no password needed). If the
   registration included `username` + `password`, those also work for later logins from other devices.
   `rejected` means the admin declined.

## 6. Blacklist

A **device** (MAC) or a **username** can be blocked permanently (*Devices → tap → Block permanently (blacklist)*,
*Access & accounts → tap → Block permanently (blacklist)*). If either one is blocked there is no access: logins fail with
`blocked`, and a blocked username also removes devices that are currently logged in with it.

## 7. Minimal example

```html
<link rel="stylesheet" href="/api/theme.css">
<h1>{{title}}</h1>
<script>
const api = (p, b) => fetch(p, {method: b ? 'POST' : 'GET', headers: {'Content-Type': 'application/json'},
                                body: b ? JSON.stringify(b) : undefined}).then(r => r.json());
api('/api/status').then(s => {
  if (s.authenticated) return show('connected');
  if (s.methods.register && s.registration === 'none') showRegisterForm(s.methods.approval);
});
async function login(code) { const r = await api('/api/login', {code}); r.ok ? show('connected') : alert(r.message); }
async function register(username, password, message) { const r = await api('/api/register', {username, password, message}); alert(r.ok ? 'Sent' : r.message); }
</script>
```
A full page with login, registration with application text, usage display and polling is in
[`examples/custom-portal/index.html`](examples/custom-portal/index.html).

## Languages

The app UI follows the device language (German → German, every other language → English).
The portal API picks the language of the *client* from its `Accept-Language` header: `message` fields
of `/api/login` and `/api/register`, the default title (when it was not changed in the
app) and `{{title}}` / `--portal-title` come back in German or English. Error `error` codes
(`invalid_credentials`, `limit_reached`, …) are language independent – use them in your own site to
show your own texts. `/api/status` additionally returns `"lang": "de" | "en"`.
