# VPN routing (VPN tether)

Sends the hotspot traffic of selected clients through the phone's VPN. You decide per device (MAC), per account or globally.

## Requirements
* Root and an active VPN on the phone that creates a `tun`, `wg`, `ppp` or `tap` interface.
* Switch it on under *More → Settings → Security → VPN routing*.

## Who goes through the VPN? (precedence)
1. **Device** (device details: Default / VPN / Direct)
2. **Account** of the logged-in user (accounts with a username only)
3. **Global default** (Direct or VPN)

## How it works
* One `ip rule` per client (pref 20400, `from <ip> iif <hotspot> lookup <VPN table>`).
* **Kill switch** (pref 20401, `prohibit`): without a running VPN the client gets no internet, so nothing leaks onto the normal connection. It can be turned off.
* Forward/NAT rules only for that client; its DNS is resolved through the tunnel; IPv6 is blocked for VPN clients so nothing bypasses the VPN.
* Data/time limits and the web filter keep working.

## Compatibility with the "VPN Tether" Magisk module (narakai/magisk-vpn-tether)
* Feature **off**: the module is left alone and works as usual.
* Feature **on**: the app switches the module off (`vpn-tether.sh off`), because it would send *all* clients through the VPN, and switches it back on when the feature is disabled or the service stops. Do not use the module's Action button meanwhile.
* `TUN=` from `/data/adb/vpn-tether.conf` is used as the VPN interface; otherwise it is detected automatically or you set it by hand.

## Lock TTL to 64
*More → Settings → Network*. Sets the TTL (IPv4) / hop limit (IPv6) of packets entering from the hotspot to 65, so they leave the phone with 64, the same as the phone's own traffic. This only defeats TTL-based tethering detection. It needs kernel support (`xt_TTL` / `xt_HL`); if it is missing, the app shows a warning. The rules carry the comment `cphttl` and are removed when the service stops. Your carrier's terms may forbid tethering regardless.

## Notes
* Not tested on a real device yet; only compile-checked by CI.
* Some kernels need `rp_filter` relaxed. Check your VPN provider's terms of use.
