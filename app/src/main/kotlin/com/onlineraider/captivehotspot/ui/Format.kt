package com.onlineraider.captivehotspot.ui

import com.onlineraider.captivehotspot.Strings
import com.onlineraider.captivehotspot.data.LimitManager
import java.text.DateFormat
import java.util.Date

fun fmtBytes(b: Long): String {
    val units = arrayOf("B", "KB", "MB", "GB", "TB")
    var v = b.toDouble()
    var i = 0
    while (v >= 1024 && i < units.lastIndex) { v /= 1024; i++ }
    return if (i == 0) "$b B" else String.format("%.1f %s", v, units[i])
}

fun fmtDuration(sec: Long): String {
    val h = sec / 3600
    val m = (sec % 3600) / 60
    return if (h > 0) "$h h $m min" else "$m min"
}

fun fmtDateTime(ms: Long): String =
    DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(ms))

/** One-line usage summary, or null if no limit applies. */
fun usageSummary(st: LimitManager.Status): String? {
    if (!st.enabled) return null
    val parts = mutableListOf<String>()
    st.data?.let { parts += Strings.trf("Daten %s / %s", fmtBytes(it.dataUsed), fmtBytes(it.dataLimit)) }
    st.time?.let { parts += Strings.trf("Zeit %s / %s", fmtDuration(it.timeUsed), fmtDuration(it.timeLimit)) }
    if (st.exceeded) parts += "⚠ ${Strings.tr(st.reason.orEmpty())}"
    return parts.joinToString(" · ")
}

/** Parses an override input: blank = inherit (-1), otherwise a non-negative number. Null = invalid. */
fun parseOverride(text: String): Int? {
    val t = text.trim()
    if (t.isEmpty()) return -1
    return t.toIntOrNull()?.takeIf { it in 0..10_000_000 }
}
