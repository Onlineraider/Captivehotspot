package com.onlineraider.captivehotspot.data

import com.onlineraider.captivehotspot.AppGraph
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

enum class VoucherState { UNUSED, ACTIVE, EXPIRED, USED_UP, REVOKED }

/**
 * A prepaid access code. Quotas are totals for the whole voucher (shared by all its devices):
 * [dataMb] and [timeMin] count 0 = unlimited; the voucher expires [validityHours] after the first use
 * (0 = never) and must be redeemed before [redeemBy] (0 = no deadline).
 */
data class Voucher(
    val code: String,                 // canonical form, see [VoucherCodes.normalize]
    val dataMb: Long = 0,
    val timeMin: Long = 0,
    val validityHours: Int = 0,
    val maxDevices: Int = 1,
    val redeemBy: Long = 0,
    val createdAt: Long = 0,
    val redeemedAt: Long = 0,
    val expiresAt: Long = 0,
    val devices: List<String> = emptyList(),
    val usedBytes: Long = 0,
    val usedSeconds: Long = 0,
    val revoked: Boolean = false,
    val note: String = "",
    val ref: String = "",             // external id (order number); makes creation idempotent
    val source: String = "app",       // "app" | "api" | "signed"
) {
    val dataBytes: Long get() = dataMb * 1024 * 1024
    val timeSeconds: Long get() = timeMin * 60

    fun state(now: Long = System.currentTimeMillis()): VoucherState = when {
        revoked -> VoucherState.REVOKED
        redeemedAt == 0L && redeemBy > 0 && now > redeemBy -> VoucherState.EXPIRED
        redeemedAt > 0 && expiresAt > 0 && now > expiresAt -> VoucherState.EXPIRED
        redeemedAt > 0 && ((dataMb > 0 && usedBytes >= dataBytes) || (timeMin > 0 && usedSeconds >= timeSeconds)) -> VoucherState.USED_UP
        redeemedAt == 0L -> VoucherState.UNUSED
        else -> VoucherState.ACTIVE
    }

    fun toJson(): JSONObject = JSONObject().apply {
        put("code", code); put("dataMb", dataMb); put("timeMin", timeMin); put("validityHours", validityHours)
        put("maxDevices", maxDevices); put("redeemBy", redeemBy); put("createdAt", createdAt)
        put("redeemedAt", redeemedAt); put("expiresAt", expiresAt); put("devices", JSONArray(devices))
        put("usedBytes", usedBytes); put("usedSeconds", usedSeconds); put("revoked", revoked)
        put("note", note); put("ref", ref); put("source", source)
    }

    /** JSON for the admin API. */
    fun toApi(now: Long = System.currentTimeMillis()): JSONObject = JSONObject().apply {
        put("code", VoucherCodes.display(code))
        put("state", state(now).name.lowercase())
        put("dataMb", dataMb); put("timeMin", timeMin); put("validityHours", validityHours); put("maxDevices", maxDevices)
        put("redeemBy", if (redeemBy > 0) redeemBy / 1000 else JSONObject.NULL)
        put("createdAt", createdAt / 1000)
        put("redeemedAt", if (redeemedAt > 0) redeemedAt / 1000 else JSONObject.NULL)
        put("expiresAt", if (expiresAt > 0) expiresAt / 1000 else JSONObject.NULL)
        put("devices", devices.size)
        put("usedBytes", usedBytes); put("usedSeconds", usedSeconds)
        put("note", note); put("ref", ref); put("source", source)
    }

    companion object {
        fun fromJson(o: JSONObject): Voucher? {
            val code = o.optString("code")
            if (code.isEmpty()) return null
            val dev = o.optJSONArray("devices")
            return Voucher(
                code = code, dataMb = o.optLong("dataMb"), timeMin = o.optLong("timeMin"),
                validityHours = o.optInt("validityHours"), maxDevices = o.optInt("maxDevices", 1).coerceAtLeast(1),
                redeemBy = o.optLong("redeemBy"), createdAt = o.optLong("createdAt"), redeemedAt = o.optLong("redeemedAt"),
                expiresAt = o.optLong("expiresAt"),
                devices = if (dev == null) emptyList() else (0 until dev.length()).map { dev.getString(it) },
                usedBytes = o.optLong("usedBytes"), usedSeconds = o.optLong("usedSeconds"),
                revoked = o.optBoolean("revoked"), note = o.optString("note"), ref = o.optString("ref"),
                source = o.optString("source", "app"),
            )
        }
    }
}

/** Parameters of a plan, used to create vouchers and encoded into signed codes. */
data class VoucherPlan(
    val dataMb: Long = 0,
    val timeMin: Long = 0,
    val validityHours: Int = 0,
    val maxDevices: Int = 1,
    val redeemByDays: Int = 0, // signed codes: days since 1970-01-01 are used instead, see [VoucherCodes.sign]
)

/** Code formats: random codes (12 characters, XXXX-XXXX-XXXX) and signed codes (made by your backend, checked offline). */
object VoucherCodes {
    private const val ALPHABET = "0123456789ABCDEFGHJKMNPQRSTVWXYZ" // Crockford base32
    private val random = SecureRandom()

    fun normalize(input: String): String = input.uppercase()
        .filter { it.isLetterOrDigit() }
        .replace('O', '0').replace('I', '1').replace('L', '1').replace('U', 'V')

    fun display(code: String): String = code.chunked(if (code.length > 12) 5 else 4).joinToString("-")

    fun random(): String = (1..12).map { ALPHABET[random.nextInt(32)] }.joinToString("")

    fun encode32(b: ByteArray): String {
        val sb = StringBuilder()
        var buf = 0; var bits = 0
        for (x in b) {
            buf = (buf shl 8) or (x.toInt() and 0xff); bits += 8
            while (bits >= 5) { sb.append(ALPHABET[(buf shr (bits - 5)) and 31]); bits -= 5 }
        }
        if (bits > 0) sb.append(ALPHABET[(buf shl (5 - bits)) and 31])
        return sb.toString()
    }

    fun decode32(s: String): ByteArray? {
        val out = java.io.ByteArrayOutputStream()
        var buf = 0; var bits = 0
        for (c in s) {
            val v = ALPHABET.indexOf(c)
            if (v < 0) return null
            buf = (buf shl 5) or v; bits += 5
            if (bits >= 8) { out.write((buf shr (bits - 8)) and 0xff); bits -= 8 }
        }
        return out.toByteArray()
    }

    private fun putVarint(o: java.io.ByteArrayOutputStream, v0: Long) {
        var v = v0
        while (v >= 0x80) { o.write(((v and 0x7f) or 0x80).toInt()); v = v shr 7 }
        o.write(v.toInt())
    }

    private fun readVarint(b: ByteArray, pos: IntArray): Long? {
        var r = 0L; var shift = 0
        while (pos[0] < b.size && shift < 56) {
            val x = b[pos[0]++].toInt() and 0xff
            r = r or ((x and 0x7f).toLong() shl shift)
            if (x and 0x80 == 0) return r
            shift += 7
        }
        return null
    }

    private fun tag(secret: ByteArray, data: ByteArray): ByteArray {
        val m = Mac.getInstance("HmacSHA256"); m.init(SecretKeySpec(secret, "HmacSHA256"))
        return m.doFinal(data).copyOf(TAG)
    }

    private const val TAG = 6
    private const val NONCE = 5

    /**
     * Signed code layout (all integers little-endian varints unless noted):
     * 0x01 | dataMb | timeMin | validityHours | maxDevices (1 byte) | redeemByDay (varint, days since 1970, 0 = none) | nonce (5 random bytes) | tag (first 6 bytes of HMAC-SHA256 over everything before it)
     * Result is Crockford base32. The backend (see docs/PAID_HOTSPOT.md) creates it, the phone only verifies.
     */
    fun sign(secret: ByteArray, plan: VoucherPlan, redeemByDay: Long, nonce: ByteArray = ByteArray(NONCE).also { random.nextBytes(it) }): String {
        val o = java.io.ByteArrayOutputStream()
        o.write(1)
        putVarint(o, plan.dataMb); putVarint(o, plan.timeMin); putVarint(o, plan.validityHours.toLong())
        o.write(plan.maxDevices.coerceIn(1, 255)); putVarint(o, redeemByDay)
        o.write(nonce)
        val body = o.toByteArray()
        return encode32(body + tag(secret, body))
    }

    /** Verifies a normalized signed code; returns the plan and the redeem-by time (epoch ms, 0 = none) or null. */
    fun verify(secret: ByteArray, code: String): Pair<VoucherPlan, Long>? {
        val raw = decode32(code) ?: return null
        if (raw.size < 1 + 1 + 1 + 1 + 1 + 1 + NONCE + TAG) return null
        val body = raw.copyOfRange(0, raw.size - TAG)
        val got = raw.copyOfRange(raw.size - TAG, raw.size)
        // The last base32 character may carry padding bits: re-encoding must give the same code.
        if (encode32(raw) != code) return null
        if (!MessageDigest.isEqual(got, tag(secret, body))) return null
        if (body[0].toInt() != 1) return null
        val pos = intArrayOf(1)
        val data = readVarint(body, pos) ?: return null
        val time = readVarint(body, pos) ?: return null
        val validity = readVarint(body, pos) ?: return null
        if (pos[0] >= body.size) return null
        val dev = body[pos[0]++].toInt() and 0xff
        val day = readVarint(body, pos) ?: return null
        if (body.size - pos[0] != NONCE) return null
        return VoucherPlan(data, time, validity.coerceAtMost(Int.MAX_VALUE.toLong()).toInt(), dev.coerceAtLeast(1)) to day * 86_400_000L
    }

    fun looksSigned(code: String) = code.length >= 24
}

sealed class RedeemResult {
    data class Ok(val voucher: Voucher) : RedeemResult()
    /** [error] is one of: invalid, revoked, expired, used_up, device_limit. */
    data class Fail(val error: String, val message: String) : RedeemResult()
}

class VoucherManager(private val g: AppGraph) {
    private val store = JsonStore(File(g.app.filesDir, "vouchers.json"), g.scope, { it.code }, { it.toJson() }, { Voucher.fromJson(it) })
    val vouchers: StateFlow<List<Voucher>> = store.items
    private val lock = Any()

    fun all(): List<Voucher> = store.snapshot()
    fun get(code: String): Voucher? = store.get(VoucherCodes.normalize(code))
    fun byRef(ref: String): List<Voucher> = store.snapshot().filter { it.ref == ref }

    /** Creates [count] random vouchers. With a [ref] the call is idempotent: existing vouchers of that ref are returned. */
    fun create(plan: VoucherPlan, count: Int, note: String = "", ref: String = "", source: String = "app", redeemBy: Long = 0): List<Voucher> =
        synchronized(lock) {
            if (ref.isNotBlank()) byRef(ref).takeIf { it.isNotEmpty() }?.let { return it }
            val now = System.currentTimeMillis()
            (1..count.coerceIn(1, 500)).map {
                var code: String
                do { code = VoucherCodes.random() } while (store.get(code) != null)
                Voucher(
                    code = code, dataMb = plan.dataMb.coerceAtLeast(0), timeMin = plan.timeMin.coerceAtLeast(0),
                    validityHours = plan.validityHours.coerceAtLeast(0), maxDevices = plan.maxDevices.coerceIn(1, 255),
                    redeemBy = redeemBy, createdAt = now, note = note.take(200), ref = ref.take(100), source = source,
                ).also { store.put(it) }
            }
        }

    fun revoke(code: String, revoked: Boolean = true): Voucher? = store.modify(VoucherCodes.normalize(code), null) { it.copy(revoked = revoked) }
    fun delete(code: String) = store.remove(VoucherCodes.normalize(code))

    /** True while this voucher may carry traffic (not revoked, not expired, not used up). */
    fun usable(code: String?, now: Long = System.currentTimeMillis()): Boolean {
        val v = code?.let { store.get(it) } ?: return false
        return v.state(now).let { it == VoucherState.ACTIVE || it == VoucherState.UNUSED }
    }

    fun addUsage(code: String, bytes: Long, seconds: Long) {
        store.modify(code, null) { it.copy(usedBytes = it.usedBytes + bytes, usedSeconds = it.usedSeconds + seconds) }
    }

    fun forget(mac: String) {
        store.snapshot().filter { mac in it.devices }.forEach { v -> store.modify(v.code, null) { it.copy(devices = it.devices - mac) } }
    }

    /** Checks a code typed by a guest and binds [mac] to it. */
    fun redeem(input: String, mac: String?, now: Long = System.currentTimeMillis()): RedeemResult = synchronized(lock) {
        val code = VoucherCodes.normalize(input)
        var v = store.get(code)
        if (v == null && VoucherCodes.looksSigned(code) && g.settings.value.acceptSignedCodes) {
            val secret = hexToBytes(g.settings.value.voucherSecret)
            val signed = if (secret != null) VoucherCodes.verify(secret, code) else null
            if (signed != null) {
                val (plan, redeemBy) = signed
                v = Voucher(
                    code = code, dataMb = plan.dataMb, timeMin = plan.timeMin, validityHours = plan.validityHours,
                    maxDevices = plan.maxDevices, redeemBy = redeemBy, createdAt = now, source = "signed",
                )
            }
        }
        if (v == null) return RedeemResult.Fail("invalid", "Der Code ist ungültig.")
        when (v.state(now)) {
            VoucherState.REVOKED -> return RedeemResult.Fail("revoked", "Dieser Code wurde gesperrt.")
            VoucherState.EXPIRED -> return RedeemResult.Fail("expired", "Dieser Code ist abgelaufen.")
            VoucherState.USED_UP -> return RedeemResult.Fail("used_up", "Dieser Code ist aufgebraucht.")
            else -> {}
        }
        if (mac != null && mac !in v.devices && v.devices.size >= v.maxDevices) {
            return RedeemResult.Fail("device_limit", "Dieser Code wird bereits auf der maximalen Anzahl Geräte genutzt.")
        }
        val first = v.redeemedAt == 0L
        val next = v.copy(
            redeemedAt = if (first) now else v.redeemedAt,
            expiresAt = if (first && v.validityHours > 0) now + v.validityHours * 3_600_000L else v.expiresAt,
            devices = if (mac != null && mac !in v.devices) v.devices + mac else v.devices,
        )
        if (mac != null) store.put(next) // previews (mac == null) never consume a code
        RedeemResult.Ok(next)
    }

    companion object {
        fun hexToBytes(s: String): ByteArray? = runCatching {
            if (s.length % 2 != 0 || s.isEmpty()) return null
            ByteArray(s.length / 2) { s.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
        }.getOrNull()

        fun newKey(prefix: String = ""): String {
            val b = ByteArray(32); SecureRandom().nextBytes(b)
            return prefix + b.joinToString("") { "%02x".format(it) }
        }
    }
}
