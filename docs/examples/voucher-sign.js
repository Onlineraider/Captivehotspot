// Reference implementation: create signed (offline) voucher codes for Captive Hotspot.
// Usage: VOUCHER_SECRET=<hex from the app> node voucher-sign.js '{"dataMb":1024,"validityHours":24}'
const crypto = require("crypto");
const ALPHABET = "0123456789ABCDEFGHJKMNPQRSTVWXYZ"; // Crockford base32

function varint(n) {
  const out = [];
  while (n >= 0x80) { out.push((n % 0x80) | 0x80); n = Math.floor(n / 0x80); }
  out.push(n);
  return out;
}

function base32(buf) {
  let bits = 0, acc = 0, s = "";
  for (const b of buf) {
    acc = (acc << 8) | b; bits += 8;
    while (bits >= 5) { s += ALPHABET[(acc >> (bits - 5)) & 31]; bits -= 5; }
    acc &= (1 << bits) - 1;
  }
  if (bits > 0) s += ALPHABET[(acc << (5 - bits)) & 31];
  return s;
}

/** plan: {dataMb, timeMin, validityHours, maxDevices, redeemByDate (Date|undefined)} - 0/undefined = unlimited */
function signCode(secretHex, plan, nonce = crypto.randomBytes(5)) {
  const redeemByDay = plan.redeemByDate ? Math.floor(plan.redeemByDate.getTime() / 86400000) : 0;
  const body = Buffer.from([
    1,
    ...varint(plan.dataMb || 0), ...varint(plan.timeMin || 0), ...varint(plan.validityHours || 0),
    Math.min(255, Math.max(1, plan.maxDevices || 1)),
    ...varint(redeemByDay),
    ...nonce,
  ]);
  const tag = crypto.createHmac("sha256", Buffer.from(secretHex, "hex")).update(body).digest().subarray(0, 6);
  const code = base32(Buffer.concat([body, tag]));
  return code.match(/.{1,5}/g).join("-");
}

module.exports = { signCode };

if (require.main === module) {
  const plan = JSON.parse(process.argv[2] || "{}");
  if (plan.redeemByDate) plan.redeemByDate = new Date(plan.redeemByDate);
  console.log(signCode(process.env.VOUCHER_SECRET, plan));
}
