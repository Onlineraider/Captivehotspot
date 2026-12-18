package com.onlineraider.captivehotspot.data

import com.onlineraider.captivehotspot.AppGraph
import kotlinx.coroutines.flow.StateFlow
import java.io.File
import java.util.Calendar

/**
 * Data and time limits per period, counted per device (MAC), per username or both.
 * Data comes from iptables byte counters of the whitelist rules (up + down), time is the time a
 * client is logged in and connected. A limit of 0 means unlimited; devices/accounts can override
 * the global values (-1 = inherit).
 */
class LimitManager(private val g: AppGraph) {
    private val repo = UsageRepository(File(g.app.filesDir, "usage.json"), g.scope)
    val records: StateFlow<List<UsageRecord>> = repo.records

    data class Scope(
        val kind: String, // "mac" | "user"
        val name: String,
        val dataUsed: Long,
        val dataLimit: Long, // bytes, 0 = unlimited
        val timeUsed: Long,
        val timeLimit: Long, // seconds, 0 = unlimited
    ) {
        val dataExceeded get() = dataLimit > 0 && dataUsed >= dataLimit
        val timeExceeded get() = timeLimit > 0 && timeUsed >= timeLimit
        val exceeded get() = dataExceeded || timeExceeded
    }

    data class Status(
        val enabled: Boolean,
        val exceeded: Boolean,
        val reason: String?,
        val period: LimitPeriod,
        val binding: LimitBinding,
        val periodEnd: Long?, // epoch millis when counters reset
        val scopes: List<Scope>,
    ) {
        /** Tightest data scope (smallest remaining), or null if there is no data limit. */
        val data: Scope? get() = scopes.filter { it.dataLimit > 0 }.minByOrNull { it.dataLimit - it.dataUsed }
        val time: Scope? get() = scopes.filter { it.timeLimit > 0 }.minByOrNull { it.timeLimit - it.timeUsed }
    }

    // ------------------------------------------------------------------ evaluation

    fun status(d: Device, now: Long = System.currentTimeMillis()): Status = statusFor(d.mac, d.authUser, now)

    /** Usage of a username across all its devices (ignores the MAC part of the binding). */
    fun userStatus(user: String, now: Long = System.currentTimeMillis()): Status =
        statusFor(null, user, now, LimitBinding.USER)

    fun statusFor(
        mac: String?,
        user: String?,
        now: Long = System.currentTimeMillis(),
        binding: LimitBinding = g.settings.value.limitBinding,
    ): Status {
        val s = g.settings.value
        val dev = mac?.let { g.devices.get(it) }
        // A voucher brings its own totals; the period limits do not apply on top of it.
        dev?.takeIf { it.authMethod == "voucher" }?.voucher?.let { code ->
            val v = g.vouchers.get(code)
            if (v != null) {
                val sc = Scope("voucher", code, v.usedBytes, v.dataBytes, v.usedSeconds, v.timeSeconds)
                val st = v.state(now)
                val reason = when {
                    st == VoucherState.EXPIRED -> "Dieser Code ist abgelaufen"
                    st == VoucherState.REVOKED -> "Dieser Code wurde gesperrt"
                    sc.dataExceeded -> "Datenlimit erreicht"
                    sc.timeExceeded -> "Zeitlimit erreicht"
                    else -> null
                }
                return Status(sc.dataLimit > 0 || sc.timeLimit > 0, reason != null, reason, LimitPeriod.TOTAL, LimitBinding.MAC, null, listOf(sc))
            }
        }
        val acc = user?.let { g.accounts.findByUsername(it) }
        val scopes = mutableListOf<Scope>()
        for ((kind, name) in subjects(mac, acc?.username ?: user, binding)) {
            val dataMb = override(if (kind == "mac") dev?.dataLimitMb else acc?.dataLimitMb, s.limitDataMb)
            val timeMin = override(if (kind == "mac") dev?.timeLimitMin else acc?.timeLimitMin, s.limitTimeMin)
            val rec = current("$kind:${name.lowercase()}", now)
            scopes += Scope(kind, name, rec.bytes, dataMb * MB, rec.seconds, timeMin * 60L)
        }
        val hit = scopes.firstOrNull { it.exceeded }
        val reason = when {
            hit == null -> null
            hit.dataExceeded -> "Datenlimit erreicht"
            else -> "Zeitlimit erreicht"
        }
        val enabled = scopes.any { it.dataLimit > 0 || it.timeLimit > 0 }
        return Status(enabled, hit != null, reason, s.limitPeriod, binding, periodEnd(now), scopes)
    }

    fun exceeded(d: Device, now: Long = System.currentTimeMillis()): Boolean = status(d, now).exceeded

    private fun override(own: Int?, global: Int): Long = if (own != null && own >= 0) own.toLong() else global.toLong()

    private fun subjects(mac: String?, user: String?, binding: LimitBinding): List<Pair<String, String>> {
        val out = mutableListOf<Pair<String, String>>()
        when (binding) {
            LimitBinding.MAC -> mac?.let { out += "mac" to it }
            LimitBinding.USER -> if (user != null) out += "user" to user else mac?.let { out += "mac" to it }
            LimitBinding.BOTH -> {
                mac?.let { out += "mac" to it }
                user?.let { out += "user" to it }
            }
        }
        return out
    }

    // ------------------------------------------------------------------ accounting

    /** Called every tick: [activeMacs] are logged in and connected, [byteDeltas] new traffic per MAC. */
    fun account(activeMacs: Set<String>, byteDeltas: Map<String, Long>, dtSec: Long, now: Long = System.currentTimeMillis()) {
        val binding = g.settings.value.limitBinding
        val voucherBytes = HashMap<String, Long>()
        val voucherActive = HashSet<String>()
        for (mac in activeMacs + byteDeltas.keys) {
            val dev = g.devices.get(mac) ?: continue
            val bytes = byteDeltas[mac] ?: 0L
            val sec = if (mac in activeMacs) dtSec else 0L
            if (bytes == 0L && sec == 0L) continue
            val vc = dev.voucher
            if (dev.authMethod == "voucher" && vc != null) {
                voucherBytes[vc] = (voucherBytes[vc] ?: 0L) + bytes
                if (sec > 0) voucherActive += vc
                continue
            }
            for ((kind, name) in subjects(mac, dev.authUser, binding)) add("$kind:${name.lowercase()}", bytes, sec, now)
        }
        for ((vc, b) in voucherBytes) g.vouchers.addUsage(vc, b, if (vc in voucherActive) dtSec else 0L)
    }

    private fun add(key: String, bytes: Long, seconds: Long, now: Long) {
        repo.store.modify(key, create = { UsageRecord(key, startFor(now), 0, 0) }) { r ->
            val base = if (valid(r, now)) r else UsageRecord(key, startFor(now), 0, 0)
            base.copy(bytes = base.bytes + bytes, seconds = base.seconds + seconds)
        }
    }

    fun reset(kind: String, name: String) = repo.store.remove("$kind:${name.lowercase()}")
    fun resetAll() = repo.store.snapshot().forEach { repo.store.remove(it.key) }
    fun flush() = repo.store.flush()

    // ------------------------------------------------------------------ periods

    private fun current(key: String, now: Long): UsageRecord {
        val r = repo.store.get(key)
        return if (r != null && valid(r, now)) r else UsageRecord(key, startFor(now), 0, 0)
    }

    private fun valid(r: UsageRecord, now: Long): Boolean {
        val s = g.settings.value
        return when (s.limitPeriod) {
            LimitPeriod.TOTAL -> true
            LimitPeriod.CUSTOM -> now < r.periodStart + s.limitCustomHours.coerceAtLeast(1) * 3_600_000L && r.periodStart <= now
            else -> r.periodStart == startFor(now)
        }
    }

    private fun startFor(now: Long): Long {
        val s = g.settings.value
        return when (s.limitPeriod) {
            LimitPeriod.TOTAL -> 0L
            LimitPeriod.CUSTOM -> now
            else -> calendarStart(s.limitPeriod, now)
        }
    }

    private fun calendarStart(p: LimitPeriod, now: Long): Long {
        val c = Calendar.getInstance()
        c.firstDayOfWeek = Calendar.MONDAY
        c.timeInMillis = now
        c.set(Calendar.HOUR_OF_DAY, 0); c.set(Calendar.MINUTE, 0); c.set(Calendar.SECOND, 0); c.set(Calendar.MILLISECOND, 0)
        when (p) {
            LimitPeriod.WEEKLY -> c.set(Calendar.DAY_OF_WEEK, Calendar.MONDAY)
            LimitPeriod.MONTHLY -> c.set(Calendar.DAY_OF_MONTH, 1)
            else -> {}
        }
        return c.timeInMillis
    }

    /** When the counters reset next; null for "Gesamt". */
    fun periodEnd(now: Long = System.currentTimeMillis()): Long? {
        val s = g.settings.value
        return when (s.limitPeriod) {
            LimitPeriod.TOTAL -> null
            LimitPeriod.CUSTOM -> {
                // custom windows are per record; report the window of "now" for the default view
                now + s.limitCustomHours.coerceAtLeast(1) * 3_600_000L
            }
            else -> {
                val c = Calendar.getInstance()
                c.firstDayOfWeek = Calendar.MONDAY
                c.timeInMillis = calendarStart(s.limitPeriod, now)
                when (s.limitPeriod) {
                    LimitPeriod.DAILY -> c.add(Calendar.DAY_OF_YEAR, 1)
                    LimitPeriod.WEEKLY -> c.add(Calendar.DAY_OF_YEAR, 7)
                    else -> c.add(Calendar.MONTH, 1)
                }
                c.timeInMillis
            }
        }
    }

    /** Exact reset time of a specific subject window (custom windows start at first use). */
    fun periodEndFor(status: Status, now: Long = System.currentTimeMillis()): Long? {
        val s = g.settings.value
        if (s.limitPeriod != LimitPeriod.CUSTOM) return status.periodEnd
        val starts = status.scopes.mapNotNull { repo.store.get("${it.kind}:${it.name.lowercase()}")?.periodStart }
        val first = starts.minOrNull() ?: return now + s.limitCustomHours.coerceAtLeast(1) * 3_600_000L
        return first + s.limitCustomHours.coerceAtLeast(1) * 3_600_000L
    }

    companion object {
        const val MB = 1024L * 1024L
    }
}
