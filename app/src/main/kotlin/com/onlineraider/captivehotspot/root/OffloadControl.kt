package com.onlineraider.captivehotspot.root

import com.onlineraider.captivehotspot.data.SettingsRepository

/**
 * Optionally disables Android's tethering hardware/eBPF offload so already established flows can't
 * bypass freshly set iptables rules. The previous value is stored and restored on cleanup.
 */
object OffloadControl {
    private const val KEY = "tether_offload_disabled"

    suspend fun disable(settings: SettingsRepository) {
        if (settings.offloadBackup == null) {
            val cur = RootShell.lines("settings get global $KEY").firstOrNull()?.trim().orEmpty()
            settings.offloadBackup = cur.ifEmpty { "null" }
        }
        RootShell.run("settings put global $KEY 1")
    }

    suspend fun restore(settings: SettingsRepository) {
        val backup = settings.offloadBackup ?: return
        if (backup == "null" || backup.isEmpty()) {
            RootShell.run("settings delete global $KEY")
        } else if (backup.all { it.isDigit() }) {
            RootShell.run("settings put global $KEY $backup")
        }
        settings.offloadBackup = null
    }
}
