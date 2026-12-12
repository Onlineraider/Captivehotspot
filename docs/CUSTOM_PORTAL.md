# Building your own portal site

Everything a custom captive portal page needs is documented here: how to import it, theming,
the JSON API (login, registration, application form, usage/limits), and a complete example.
For the security model see [`AUTHENTICATION.md`](AUTHENTICATION.md).

## 1. Import

*Design → Captive-Portal-Website → Custom Website → Auswählen* and pick

* a single `index.html`, or
* a `.zip` with `index.html` at the top level (or inside one top-level folder); ≤ 50 MB, ≤ 2000 files.

**Everything must be bundled**: before login clients can only reach the phone, so CDNs, web fonts and
external scripts do not load. Use relative URLs (`style.css`, `img/logo.png`).
Use **Vorschau** to test – it runs against the real server, validates codes/passwords and shows
limits, but never opens the firewall and stores nothing.
The menu next to *Auswählen* offers a sample template ("Beispielvorlage teilen"); the same file is in
[`examples/custom-portal/index.html`](examples/custom-portal/index.html).

## 2. Title, text and theme

The app's *Portal-Titel*, *Begrüßungstext* and *Farbe* are available to your page:

| Mechanism | Example |
|---|---|
| Placeholders in `.html`/`.css` files (replaced when served, HTML-escaped) | `<title>{{title}}</title>`, `<p>{{greeting}}</p>`, `color: {{accent}}` |
| CSS variables | `<link rel="stylesheet" href="/api/theme.css">` → `--portal-accent`, `--portal-title` |
| JSON | `GET /api/status` → `title`, `greeting`, `accent` |

The switch **"Titel, Text & Theme für die Website"** (Design screen, custom mode) controls this.
*On*: your page receives the values configured in the app. *Off*: it receives the standard title
("Willkommen im WLAN"), an empty greeting and the standard purple accent, and the fields are hidden –
useful when your page brings its own branding.

## 3. API reference

Same origin as the page (`http://<hotspot-ip>:8080/`). Send JSON (`Content-Type: application/json`)
or form data. All responses are JSON, never cached. `ok:false` responses carry `error` (machine
readable) and `message` (German, ready to show).

### `GET /api/status`
```json
{
  "ok": true, "authenticated": false, "preview": false, "blocked": false,
  "ip": "192.168.43.12", "mac": "aa:bb:cc:11:22:33",
  "mode": "custom", "title": "Café WLAN", "greeting": "Hallo!", "accent": "#6750A4",
  "methods": { "open": false, "code": true, "account": true, "register": false, "apply": true },
  "application": "none",
  "usage": { "...": "see /api/usage" },
  "timeoutMinutes": 60, "expiresAt": null
}
```
* `methods` tells you which forms to show. `open:true` = nothing configured, an empty login succeeds.
* `application`: `none | pending | approved | rejected` for this device (see §5).
* `expiresAt`: epoch **seconds** when the session ends, or `null`.

### `POST /api/login`
Fields (all optional): `code`, `username`, `password`.
`200 {"ok":true,"authenticated":true}` or an error:

| status | `error` | meaning |
|---|---|---|
| 401 | `invalid_credentials` | wrong code / user / password |
| 403 | `blocked` | device or username is blacklisted |
| 403 | `not_approved` / `rejected` | account/application not accepted (yet) / declined |
| 403 | `limit_reached` | data or time limit used up; `message` includes the reset time |
| 429 | `rate_limited` | too many attempts; `retryAfter` seconds |
| 400 | `unknown_device` | MAC could not be determined – reconnect the Wi-Fi |

### `POST /api/register`
Needs *Registrierung über Portal erlauben*. Stores a record in the app (*Zugang & Konten*) and – if
*Registrierungen automatisch freigeben* is on – logs the device in.
Fields: `username` (3–64, unique, optional), `password` (6–128, needs `username`, optional), plus
any custom fields (`email`, `name`, `phone`, …; key `[A-Za-z0-9_.-]{1,32}`, ≤ 16 fields, values ≤ 256 chars).
Response: `{"ok":true,"approved":true,"authenticated":true}`; errors: `bad_username`, `bad_password`,
`username_taken` (409), `registration_disabled` (403), `bad_request`.

### `POST /api/apply`  (application form / Antrag)
Needs *Anträge erlauben*; works **even when registration is off**. Same fields as `/api/register`
(typically `name`, `email`, `message`, optionally `username` + `password`). The record is always
stored as *pending*; the admin accepts or rejects it in the app. Errors: `applications_disabled`,
`already_pending` (409), `already_approved` (409), `blocked`, `rate_limited`.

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

*Mehr → Limits* sets defaults for everybody; each device (*Geräte → tap*) and each account
(*Zugang & Konten → tap*) can override them (empty = default, `0` = unlimited).

* **Data** = upload + download, counted from iptables byte counters of the client's whitelist rules.
  Because hardware/eBPF offload bypasses these counters, the app switches tethering offload off
  while the portal runs and a data limit is configured.
* **Time** = time the client is logged in *and* connected.
* **Period**: daily (00:00), weekly (Monday 00:00), monthly (1st), custom (N hours from first use), total (never resets).
* **Binding**: `Gerät (MAC)`, `Benutzername`, or `Beides`. With *Beides* both counters run and
  exhausting either one blocks access. With *Benutzername*, a client without a username (code/open
  login) is counted by MAC. Several devices of one username share the username counter.
* When exceeded the client is removed from the whitelist and sees the portal again; `/api/login`
  answers `limit_reached`. At the next reset access returns automatically (no new login needed).
* Admins can reset counters per device/user or all at once.

## 5. Application form (Anträge)

1. Enable *Anträge erlauben* (*Zugang & Konten*). Registration can stay off.
2. Your page shows a form when `methods.apply` is true and posts it to `/api/apply`.
3. The app lists it under *Zugang & Konten* as *Antrag · wartet auf Entscheidung*; open it and choose
   **Annehmen** or **Ablehnen** (or flip its switch).
4. Poll `/api/status`: `application` becomes `approved` and – as soon as the applicant's device talks to
   the portal again – `authenticated` turns `true` automatically (no password needed). If the
   application included `username` + `password`, those also work for later logins from other devices.

## 6. Blacklist

A **device** (MAC) or a **username** can be blocked permanently (*Geräte → tap → Dauerhaft sperren*,
*Zugang & Konten → tap → Gesperrt*). If either one is blocked there is no access: logins fail with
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
  if (s.methods.apply && s.application === 'none') showApplyForm();
});
async function login(code) { const r = await api('/api/login', {code}); r.ok ? show('connected') : alert(r.message); }
async function apply(name, email) { const r = await api('/api/apply', {name, email}); alert(r.ok ? 'Sent' : r.message); }
</script>
```
A full page with login, registration, application form, usage display and polling is in
[`examples/custom-portal/index.html`](examples/custom-portal/index.html).

## Languages

The app UI follows the device language (German → German, every other language → English).
The portal API picks the language of the *client* from its `Accept-Language` header: `message` fields
of `/api/login`, `/api/register` and `/api/apply`, the default title (when it was not changed in the
app) and `{{title}}` / `--portal-title` come back in German or English. Error `error` codes
(`invalid_credentials`, `limit_reached`, …) are language independent – use them in your own site to
show your own texts. `/api/status` additionally returns `"lang": "de" | "en"`.
