# Captive Hotspot

Root app that adds a **captive portal** to Android's built-in Wi-Fi hotspot. Clients that connect are
redirected to a portal page (built-in or your own HTML/ZIP) and only get internet after logging in.
Built with Kotlin, Jetpack Compose (Material 3 Expressive), libsu and NanoHTTPD.

* Concept / spec: [`docs/spec/backend.md`](docs/spec/backend.md), [`docs/spec/Ui.md`](docs/spec/Ui.md)
* Authentication design: [`docs/AUTHENTICATION.md`](docs/AUTHENTICATION.md)
* **Web filter & activity** (DNS-based domain log, uBlock/hosts filter lists): [`docs/WEBFILTER.md`](docs/WEBFILTER.md)
* **VPN tether** (per device / account routing through the phone's VPN, kill switch, compatible with the Magisk module): [`docs/VPN.md`](docs/VPN.md)
* **Build your own portal site** (API, theming, limits, applications): [`docs/CUSTOM_PORTAL.md`](docs/CUSTOM_PORTAL.md)

## How it works

| Piece | Implementation |
|---|---|
| `CaptivePortalService` | Foreground service; watches the hotspot, installs/removes rules, syncs clients every 3 s |
| `HotspotDetector` | Finds the hotspot interface at runtime (`ap0`, `wlan1`, `swlan0`, …): private IPv4 interface without a default route; manual override in settings |
| `NetworkRuleManager` | Own iptables chains only: `nat/CPH_PRE` (DNS 53 → 5300, TCP 80 → 8080), `filter/CPH_FWD` (reject/drop pre-login traffic), `filter/CPH_IN`, `ip6tables CPH_FWD6`. Whitelist = `RETURN` rules for `IP + MAC`. Cleanup removes every jump and chain |
| `DnsInterceptor` | UDP DNS on :5300 answering every A query with the hotspot IP |
| `PortalWebServer` | NanoHTTPD on :8080: connectivity-probe redirects, portal page / custom site, JSON API |
| `AuthManager` | open / access code / accounts / self-registration, rate limiting, binds grants to MAC + IP |
| Storage | JSON files in app-private storage (devices, accounts) + SharedPreferences (settings) |

Features: data/time limits (daily/weekly/monthly/custom/total, per device, username or both), blacklist for devices and usernames,
registration with an optional admin-reviewed application text, themed custom sites.

Not implemented / known limits: no TLS interception (HTTPS before login is rejected or dropped),
no DHCP option 114 (the RFC 8908 endpoint exists at `/captive-api`).
eBPF/hardware tethering offload can keep *already established* flows alive after revoking a client;
enable **Tethering-Offload aus** in the settings if that matters to you (restored on cleanup).
iptables is required (nftables-only devices are not supported).

## Build

CI builds the APK on every push (GitHub Actions → *Build APK* → artifact `CaptiveHotspot-apk`).

* **Signed release** – add repository secrets `KEYSTORE_BASE64` (`base64 -w0 release.jks`),
  `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`. The workflow then produces `CaptiveHotspot-release.apk`.
* **Without secrets** the workflow produces `CaptiveHotspot-debug.apk`, signed with the Android test key.
* Push a tag `v1.0.0` to also publish the APK as a GitHub release.

Create a keystore: `keytool -genkeypair -v -keystore release.jks -alias captive -keyalg RSA -keysize 2048 -validity 10000`

Local build: `./gradlew assembleDebug` (JDK 17, Android SDK 36).

## Usage

1. Grant root (Magisk / KernelSU) – *Mehr → Root-Zugriff*.
2. Switch on the Android hotspot.
3. *Start → Portal starten*. Connected clients appear under *Geräte*; toggle the switch to allow/revoke manually.
4. Style the page under *Design* (title, greeting, accent) or import your own HTML/ZIP. Access code, accounts and registrations live under *Mehr → Zugang & Konten*, quotas under *Mehr → Limits*.
5. *Mehr → iptables-Regeln zurücksetzen* removes every rule and stops the service.

Android requires a minimum of API 26. Dynamic color is used on Android 12+, otherwise the Coral theme.
