# Konzept: Root-Android-App für Captive Portal am Hotspot

## 0. Ausgangslage und Ziel

Androids eigener WLAN-Hotspot bietet keine Captive-Portal-Funktion (Begrüßungs-/Login-Seite für Clients, die sich verbinden). Ziel ist eine Root-App, die auf einem Android-Gerät, das als Hotspot fungiert, ein Captive Portal für verbundene Clients bereitstellt: Neue Clients werden zunächst auf eine lokale Portal-Seite umgeleitet, erst nach Bestätigung/Login erhalten sie vollen Internetzugriff.

## 1. Technischer Hintergrund

### 1.1 Funktionsprinzip eines Captive Portals

Klassische Umsetzung (WLAN-Router, Hotspot-Software) beruht auf zwei Bausteinen:

- **DNS-Hijacking**: Der DNS-Server im Netz beantwortet (fast) jede Namensauflösung mit der eigenen Gateway-IP, statt mit der echten Ziel-IP.
- **HTTP-Redirect/-Interception**: Firewall-Regeln (iptables) fangen ausgehenden Port-80-Verkehr ab und leiten ihn zu einem lokalen Webserver um, der die Login-/Portal-Seite ausliefert. Erst nach Authentifizierung wird der Client in der Firewall freigeschaltet.

### 1.2 Wie Android selbst Captive Portals erkennt

Android-Geräte, die sich als *Client* mit einem Netz verbinden, prüfen aktiv, ob ein Captive Portal vorliegt. Historisch geschieht das über schlichte HTTP-Anfragen an feste Prüf-URLs (z. B. `connectivitycheck.gstatic.com/generate_204`, `clients3.google.com/generate_204`); erwartet wird eine Antwort mit Statuscode 204 (kein Inhalt). Bekommt das Gerät stattdessen eine HTTP-Weiterleitung (302) oder abweichenden Inhalt, geht es von einem Captive Portal aus und zeigt dem Nutzer den Login-Dialog. Seit Android 11 gibt es zusätzlich eine standardisierte Captive-Portal-API (RFC 7710bis/RFC 8910/RFC 8908): Ein Netz kann per DHCP-Option 114 eine URL ankündigen, die das Gerät direkt nach Verbindungsaufbau abfragt, um Login-Status, Sitzungsdauer oder Datenlimits zu erhalten – das ist zuverlässiger als die alten HTTP-Probes, da diese keine standardisierte Ziel-URL hatten und von manchen Netzen fälschlich durchgelassen oder blockiert statt umgeleitet wurden. Andere Plattformen (iOS, Windows, Firefox, GrapheneOS) nutzen eigene, ähnliche Prüf-URLs, die ebenfalls bedient werden sollten, wenn das Portal möglichst viele Clients zuverlässig abfangen soll.

### 1.3 Android als Hotspot (Serverseite)

Die Tethering-/Hotspot-Funktionalität lebt seit Android 11 im eigenständigen, aktualisierbaren Tethering-Modul (APEX, `com.android.tethering`), das DHCP-Server, NAT und Interface-Verwaltung über `netd` steuert. Seit Android 8.1 existiert zusätzlich ein (teils hardware-gestütztes) eBPF-Tethering-Offload, das etablierte NAT-Flüsse am normalen Netfilter-Pfad vorbei beschleunigt. Für eine Root-App bedeutet das zwei praktische Konsequenzen: Erstens variiert der Name des Hotspot-Interfaces je nach Hersteller (`ap0`, `wlan0`, `wlan1`, `swlan0` u. a.) und muss zur Laufzeit ermittelt werden, statt fest codiert zu werden. Zweitens kann Offloading in seltenen Fällen dazu führen, dass bereits etablierte Verbindungen nicht mehr durch frisch gesetzte iptables-Regeln beeinflusst werden; neu aufgebaute Verbindungen (SYN, neue DNS-Anfragen) durchlaufen aber immer zuerst die normale Netfilter-/Conntrack-Logik, wo eigene Regeln greifen.

## 2. Architekturüberblick

Empfohlene Komponenten (Kotlin-App):

&#91;embedded content: Architektur · zentraler Service mit 4 Helfer-Gruppen\]

Der CaptivePortalService ist der zentrale Dreh- und Angelpunkt: Er startet/stoppt alle Hilfskomponenten und hält den Mechanismus am Laufen, solange der Hotspot aktiv ist.

## 3. Ablauf im Detail

&#91;embedded content: Ablauf · Login schaltet den Client frei\]

Ja-Zweig: Der Client steht bereits in der Whitelist-Chain und bekommt sofort normalen Zugriff. Nein-Zweig: DNS und HTTP werden auf die Portal-Seite umgeleitet; nach erfolgreichem Login trägt der NetworkRuleManager die aktuelle IP in die Whitelist-Chain ein, danach läuft der Verkehr normal.

- Da sich IP-Adressen per DHCP ändern können, muss bei jedem (Re-)Connect eines bereits bekannten Clients (MAC im ClientAuthStore) dessen neue IP erneut erkannt und nachgetragen werden.
- Beim Beenden des Dienstes oder Abschalten des Hotspots müssen sämtliche eigenen iptables-Regeln und die Chain zuverlässig entfernt werden.

## 4. Technologie-Vorschlag

- Kotlin, Jetpack Compose für die UI
- libsu (topjohnwu) für robustes Root-Shell-Handling
- NanoHTTPD oder ein eingebetteter Ktor-Server für den PortalWebServer
- ein schlanker selbstgeschriebener UDP-Server für den DnsInterceptor (kein vollständiger Resolver nötig, da ohnehin alles auf die Gateway-IP gebogen wird)
- Room oder DataStore für ClientAuthStore
- Foreground Service für Dauerbetrieb, solange der Hotspot läuft

## 5. Herausforderungen / Testpunkte

- **Interface-Namen** variieren je nach Hersteller und dürfen nicht hartkodiert werden.
- **eBPF-/Hardware-Offload** kann in Einzelfällen etablierte Verbindungen am Netfilter-Pfad vorbeileiten; bei unerklärlichem Verhalten testweise prüfen/deaktivieren.
- **SELinux/Magisk-Kontext**: Die su-Shell muss iptables-Befehle tatsächlich ausführen dürfen; auf manchen Custom-ROMs/Rooting-Lösungen können Einschränkungen bestehen.
- **iptables vs. nftables-Kompatibilitätsschicht**: Je nach Android-/Kernel-Version muss geprüft werden, welches Werkzeug auf dem Zielgerät tatsächlich funktioniert.
- **Kein TLS-Intercept**: bewusste Design-Entscheidung, siehe Abschnitt 3.

## 6. Mögliche Erweiterungen

- Eigene Umsetzung der Captive-Portal-API (RFC 8908) inkl. Ankündigung per DHCP-Option 114, damit Geräte ab Android 11 das Portal über den modernen, zuverlässigeren Mechanismus statt nur über die klassischen HTTP-Probes erkennen.
- Sitzungs-Timeout oder Datenvolumen-Begrenzung pro Client.
- Anpassbares Branding/mehrsprachige Portal-Seite.
