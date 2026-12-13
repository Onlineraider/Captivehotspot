# Web filter & web activity

*Mehr → Sicherheit → Web-Filter & Aktivität* gives the admin two tools. Both work on **DNS level**:
the hotspot answers the DNS queries of every client, so it sees (and can block) **host names** –
never URLs, page content or HTTPS payloads.

## How it works

* While the filter or the log is on, the firewall redirects the DNS traffic (UDP+TCP port 53) of
  logged-in clients to the app's own DNS server. It looks the name up, writes it to the log, and either
  answers `0.0.0.0` / `::` (blocked) or forwards the query to an upstream resolver (1.1.1.1, fallback 9.9.9.9).
* *Verschlüsseltes DNS blockieren* closes the usual bypasses: DNS-over-TLS (port 853) is rejected,
  well-known DNS-over-HTTPS host names are blocked and `use-application-dns.net` answers `NXDOMAIN`
  (Firefox/Chrome then stay on plain DNS). A client with a hard-coded DoH IP address, a VPN or a
  Private-DNS "strict" setting can still bypass or will lose name resolution – that cannot be solved
  without breaking TLS.
* With both switches off the DNS of logged-in clients is untouched (no redirect, no overhead).

## Filter lists

Supported sources: Adblock/uBlock-Origin lists and hosts files, added by `https://` URL (downloaded by
the phone, refreshed automatically after 7 days, or with the refresh button). Presets: AdGuard DNS filter,
StevenBlack hosts, EasyPrivacy, EasyList.

| Syntax | Meaning |
|---|---|
| `||ads.example.com^` | block `ads.example.com` and all its subdomains |
| `@@||example.com^` | exception: allow `example.com` and subdomains (exceptions always win) |
| `0.0.0.0 ads.example.com` | hosts file line: block |
| `ads.example.com` | plain domain list: block |
| `! comment`, `# comment` | ignored |

Ignored because a DNS filter cannot apply them: cosmetic rules (`##`, `#@#`), rules with URL
paths, wildcards or regex, and rules with type options other than `important`/`third-party`.
*Eigene Regeln* uses the same syntax. From the activity list a tap on a domain adds `||domain^` or
`@@||domain^` to the custom rules.

## Web activity

Lists the looked-up domains (newest first) with device and time; search, show only blocked, filter by
device, export as CSV, clear. Repeated lookups of the same domain by the same device within 10 seconds are
merged. Entries are kept for 1, 7 or 30 days (at most 20 000 entries) in the app's private storage.

## Privacy

Logging what people visit can create legal duties (information, consent, retention limits, works
council …) depending on where you run the hotspot. The default portal page shows a notice while logging is on;
custom pages can read `webLog: true` from `GET /api/status` and should show their own notice.
