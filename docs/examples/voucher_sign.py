"""Reference implementation: create signed (offline) voucher codes for Captive Hotspot.

Usage: VOUCHER_SECRET=<hex from the app> python3 voucher_sign.py
"""
import hashlib, hmac, os, secrets, time

ALPHABET = "0123456789ABCDEFGHJKMNPQRSTVWXYZ"  # Crockford base32


def varint(n: int) -> bytes:
    out = bytearray()
    while n >= 0x80:
        out.append((n & 0x7F) | 0x80)
        n >>= 7
    out.append(n)
    return bytes(out)


def base32(data: bytes) -> str:
    bits = acc = 0
    s = []
    for b in data:
        acc = (acc << 8) | b
        bits += 8
        while bits >= 5:
            s.append(ALPHABET[(acc >> (bits - 5)) & 31])
            bits -= 5
        acc &= (1 << bits) - 1
    if bits:
        s.append(ALPHABET[(acc << (5 - bits)) & 31])
    return "".join(s)


def sign_code(secret_hex, data_mb=0, time_min=0, validity_hours=0, max_devices=1, redeem_by_unix=0, nonce=None):
    """0 means unlimited / no deadline. Returns the code in groups of five."""
    nonce = nonce or secrets.token_bytes(5)
    body = (
        b"\x01" + varint(data_mb) + varint(time_min) + varint(validity_hours)
        + bytes([min(255, max(1, max_devices))]) + varint(redeem_by_unix // 86400) + nonce
    )
    tag = hmac.new(bytes.fromhex(secret_hex), body, hashlib.sha256).digest()[:6]
    code = base32(body + tag)
    return "-".join(code[i:i + 5] for i in range(0, len(code), 5))


if __name__ == "__main__":
    print(sign_code(os.environ["VOUCHER_SECRET"], data_mb=1024, validity_hours=24, redeem_by_unix=int(time.time()) + 30 * 86400))
