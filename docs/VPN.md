# VPN-Weiterleitung (VPN Tether)

Leitet den Hotspot-Verkehr einzelner Clients durch das VPN des Telefons. Die Entscheidung kann pro Gerät (MAC), pro Konto oder global getroffen werden.

## Voraussetzungen
- Root und ein aktives VPN auf dem Telefon, das eine Schnittstelle `tun`, `wg`, `ppp` oder `tap` anlegt.
- Unter *Einstellungen → Sicherheit → VPN-Weiterleitung* einschalten.

## Wer geht durchs VPN? (Rangfolge)
1. **Gerät** (Gerätedetails: Standard / VPN / Direkt)
2. **Konto** des angemeldeten Nutzers (nur Konten mit Benutzername)
3. **Globaler Standard** (Direkt oder VPN)

## Technik
- Pro Client eine `ip rule` (Pref 20400, `from <ip> iif <hotspot> lookup <VPN-Tabelle>`).
- **Kill Switch** (Pref 20401, `prohibit`): ohne VPN kein Verkehr, kein Leak ins normale Netz.
- NAT/Forward-Regeln nur für diesen Client, DNS wird durch den Tunnel aufgelöst, IPv6 wird für VPN-Clients blockiert.
- Datenlimits und Webfilter funktionieren weiter.

## Kompatibilität mit „VPN Tether" (Magisk, narakai/magisk-vpn-tether)
- Feature **aus**: das Modul wird nicht angefasst und läuft normal weiter.
- Feature **an**: die App schaltet das Modul ab (`vpn-tether.sh off`), weil es sonst *alle* Clients durchs VPN schickt, und schaltet es wieder an, wenn das Feature oder der Dienst beendet wird. Den Action-Button des Moduls währenddessen nicht benutzen.
- Das `TUN=` aus `/data/adb/vpn-tether.conf` wird als VPN-Schnittstelle übernommen, sonst Auto-Erkennung oder manuelle Angabe.

## Hinweise
- Nicht auf einem Gerät getestet; nur Build-geprüft (CI).
- Manche Kernel brauchen `rp_filter` gelockert. Beachte die Nutzungsbedingungen deines VPN-Anbieters.

## TTL auf 64 sperren
Einstellungen → Netzwerk. Setzt TTL (IPv4) bzw. Hop Limit (IPv6) von Hotspot-Paketen beim Eintritt auf 65, nach dem Weiterleiten sind es 64 – wie bei Paketen des Telefons selbst. Braucht Kernel-Unterstützung (`xt_TTL`/`xt_HL`); fehlt sie, zeigt die App eine Warnung. Regeln tragen den Kommentar `cphttl` und werden beim Stoppen entfernt.
