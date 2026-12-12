# Authentication system

This document explains how clients authenticate against the portal, how that turns into firewall
access, and how a **custom HTML page** (or ZIP) talks to the app to ask for and save credentials.

## 1. Overview

```
client joins hotspot ─► DNS hijack + port-80 redirect ─► portal page (built-in or custom)
        ▲                                                    │  POST /api/login | /api/register
        │                                                    ▼
 firewall whitelist (MAC + IP) ◄──── AuthManager validates ◄─ app storage (devices, accounts)
```

Until a client is authenticated, every DNS query is answered with the hotspot IP, every plain HTTP
request is redirected to the portal and everything else is rejected/dropped (see `README.md`).
A successful login stores the device (keyed by **MAC**), and adds `MAC + current IP` to the
`CPH_PRE` / `CPH_FWD` iptables chains. The next DNS query and connection of that client go straight out.

## 2. Methods (what the admin configures)

| Setting (app)                                  | Effect on `/api/login`                                   |
|------------------------------------------------|----------------------------------------------------------|
| nothing enabled                                | **open**: an empty login request is accepted (click-through) |
| *Zugangscode erforderlich* (Portal-Design)     | `code` must equal the access code                         |
| *Benutzerkonten aktivieren* (Einstellungen → Zugangsdaten) | `username` + `password` must match an approved account |
| both enabled                                   | either one is sufficient                                  |
| *Registrierung über Portal erlauben*           | `/api/register` is open to clients                        |
| *Registrierungen automatisch freigeben*        | registered records are approved (and the client is logged in) immediately; otherwise an admin approves them in the app |
| *Anträge erlauben*                             | `/api/apply` is open; every application is reviewed by the admin even if registration is off |
| Limits (*Mehr → Limits*)                       | login is refused with `limit_reached` while a data/time quota is used up |
| Blacklist (device or username)                 | no access at all, regardless of method or limits |

The **access code** is configured under *Mehr → Zugang & Konten* (not on the design page).
Full API, limits, application form and theming for custom pages: [`CUSTOM_PORTAL.md`](CUSTOM_PORTAL.md).

## 3. Storage and security

* **Passwords** are never stored in clear text: PBKDF2-HMAC-SHA256, random 16-byte salt, 60 000 iterations.
* The access code is stored in the app's private storage (not world-readable, `allowBackup=false`).
* Comparisons are constant-time; unknown users cost the same time as wrong passwords.
* **Rate limiting**: 6 failed attempts per minute per device (MAC) lock login for 60 s (HTTP 429, `retryAfter`).
  Every registration counts as an attempt as well.
* Only hotspot clients (and the app itself via loopback for the preview) can reach the portal server.
* Input limits: request bodies ≤ 16 KB, ≤ 16 extra fields, values ≤ 256 chars.
* Sessions can expire (*Sitzungs-Timeout*); manually allowed devices never expire. Devices can be blocked permanently.
* There is **no TLS interception** by design – clients only ever see the plain-HTTP portal. The portal
  therefore transmits credentials unencrypted over the hotspot's own (WPA2/3-protected) Wi-Fi; use a
  password for the hotspot itself and do not reuse important passwords as portal passwords.

## 4. HTTP API (for custom pages)

All endpoints are same-origin (`http://<hotspot-ip>:8080/` – also reachable on port 80 for clients that
are not yet logged in). Send JSON (`Content-Type: application/json`) or normal form data. Every
response is JSON and never cached.

### `GET /api/status`
```json
{ "ok": true, "authenticated": false, "preview": false, "blocked": false,
  "ip": "192.168.43.12", "mac": "aa:bb:cc:11:22:33",
  "mode": "custom", "title": "", "greeting": "", "accent": "#6750A4",
  "methods": { "open": false, "code": true, "account": true, "register": true },
  "timeoutMinutes": 60, "expiresAt": null }
```

### `POST /api/login`
Body fields (all optional, depending on the active methods): `code`, `username`, `password`.
* success → `200 {"ok":true,"authenticated":true}`
* failure → `401 {"ok":false,"error":"invalid_credentials","message":"…"}`
* other errors: `403 blocked | not_approved`, `429 rate_limited` (`retryAfter` seconds), `400 unknown_device`

### `POST /api/register`
Requires *Registrierung über Portal erlauben*. Saves the submitted data as a record in the app
(Einstellungen → Zugangsdaten) – this is the "ask and save credentials" function for custom pages.

| field            | meaning                                                                 |
|------------------|-------------------------------------------------------------------------|
| `username`       | optional, 3–64 chars, unique                                             |
| `password`       | optional (requires `username`), 6–128 chars, stored as PBKDF2 hash       |
| anything else    | stored as-is in the record (`email`, `name`, `phone`, …; key `[A-Za-z0-9_.-]{1,32}`) |

Response: `{"ok":true,"approved":true,"authenticated":true}`. If auto-approve is on the client is
logged in at once, otherwise `authenticated:false` until the admin approves the record. Errors:
`bad_username`, `bad_password`, `username_taken` (409), `registration_disabled` (403), `bad_request`.
Records can be exported as CSV from the app.

### `POST /api/logout`
Ends the session of the calling device.

### `GET /captive-api`
RFC 8908 Captive Portal API document (`application/captive+json`) with `captive` and `user-portal-url`.
Advertise it via DHCP option 114 if your tethering stack allows it.

## 5. Writing a custom page

1. Create `index.html` (plus any assets) – see `docs/examples/custom-portal/index.html`.
2. In the app: **Design → Custom Website → Auswählen** and pick the HTML file or a ZIP
   (`index.html` at the top level or inside a single top-level folder; ≤ 50 MB, ≤ 2000 files).
3. Use **Vorschau** to test: the preview runs against the real server, validates codes/passwords
   but never opens the firewall and stores nothing.
4. Pages must use relative URLs / the API above. External resources (CDNs, fonts) are **not reachable**
   before login – bundle everything in the ZIP.

## 6. Client detection details

* Android, iOS/macOS, Windows, Firefox and NetworkManager probe URLs get a `302` to the portal
  until the client is logged in, then the expected "success" answer.
* Clients are identified by MAC via the kernel neighbour table; a changed DHCP lease re-registers the
  new IP within ~3 s (or immediately when the client contacts the portal/DNS).
