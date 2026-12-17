package com.onlineraider.captivehotspot.root

import com.topjohnwu.superuser.Shell
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext

sealed class RootStatus {
    data object Unknown : RootStatus()
    data object Checking : RootStatus()
    data class Granted(val provider: String) : RootStatus()
    data object Denied : RootStatus()
}

/** Thin wrapper around libsu's shared root shell. */
object RootShell {
    private val _status = MutableStateFlow<RootStatus>(RootStatus.Unknown)
    val status: StateFlow<RootStatus> = _status

    fun init() {
        Shell.setDefaultBuilder(
            Shell.Builder.create()
                .setFlags(Shell.FLAG_REDIRECT_STDERR)
                .setTimeout(20)
        )
    }

    /** Requests root (shows the su prompt on first use) and reports the result. */
    suspend fun check(): RootStatus = withContext(Dispatchers.IO) {
        _status.value = RootStatus.Checking
        val result = try {
            val shell = Shell.getShell()
            if (shell.isRoot) {
                val out = Shell.cmd("su -v 2>/dev/null; magisk -v 2>/dev/null; ksud -V 2>/dev/null").exec().out
                    .joinToString(" ").lowercase()
                val provider = when {
                    "magisk" in out -> "Magisk"
                    "ksu" in out || "kernelsu" in out -> "KernelSU"
                    "apatch" in out -> "APatch"
                    else -> "su"
                }
                RootStatus.Granted(provider)
            } else {
                RootStatus.Denied
            }
        } catch (_: Exception) {
            RootStatus.Denied
        }
        _status.value = result
        result
    }

    /**
     * True if root is available. A status that was not checked yet (or a check that is still running, or that was
     * denied earlier) is checked now, so callers never report "no root" just because nobody asked yet.
     */
    suspend fun ensureRoot(): Boolean {
        when (_status.value) {
            is RootStatus.Granted -> return true
            is RootStatus.Denied -> withContext(Dispatchers.IO) { runCatching { Shell.getCachedShell()?.close() } }
            else -> {}
        }
        // Another check may be running: wait for it instead of starting a second prompt.
        if (_status.value is RootStatus.Checking) {
            repeat(60) { if (_status.value !is RootStatus.Checking) return _status.value is RootStatus.Granted; kotlinx.coroutines.delay(500) }
        }
        return check() is RootStatus.Granted
    }

    val isRoot: Boolean get() = _status.value is RootStatus.Granted

    /** Runs a script as root. Returns (success, combined output lines). */
    suspend fun run(script: String): Pair<Boolean, List<String>> = withContext(Dispatchers.IO) {
        val r = Shell.cmd(script).exec()
        r.isSuccess to r.out
    }

    suspend fun run(commands: List<String>): Pair<Boolean, List<String>> = withContext(Dispatchers.IO) {
        if (commands.isEmpty()) return@withContext true to emptyList()
        val r = Shell.cmd(*commands.toTypedArray()).exec()
        r.isSuccess to r.out
    }

    /** Output of a command without requiring root (used when su is not granted). */
    suspend fun lines(script: String): List<String> = run(script).second
}
