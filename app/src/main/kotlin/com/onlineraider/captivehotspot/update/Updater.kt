package com.onlineraider.captivehotspot.update

import android.content.Context
import com.onlineraider.captivehotspot.root.RootShell
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

data class ReleaseInfo(
    val versionName: String,
    val versionCode: Long?,
    val notes: String,
    val apkUrl: String,
    val apkSize: Long,
    val sha256: String?,
)

/** Looks for new versions in the GitHub releases of this project and installs them through root (`pm install`). */
object Updater {
    private const val REPO = "Onlineraider/Captivehotspot"
    private const val PKG = "com.onlineraider.captivehotspot"
    private val hosts = setOf("api.github.com", "github.com", "objects.githubusercontent.com", "release-assets.githubusercontent.com")
    private const val TMP = "/data/local/tmp/cph-update.apk"
    private const val LOG = "/data/local/tmp/cph-update.log"

    private fun open(url: String): HttpURLConnection {
        val u = URL(url)
        require(u.protocol == "https" && u.host in hosts) { "Blocked URL" }
        return (u.openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000; readTimeout = 30_000
            setRequestProperty("User-Agent", "CaptiveHotspot-Updater")
            setRequestProperty("Accept", "application/vnd.github+json")
            instanceFollowRedirects = false
        }
    }

    /** GET with manual redirects (every hop must stay on an allowed host). */
    private fun get(url: String, hops: Int = 5): HttpURLConnection {
        var cur = url
        repeat(hops) {
            val c = open(cur)
            val code = c.responseCode
            if (code in 300..399) {
                cur = c.getHeaderField("Location") ?: error("Redirect without target")
                c.disconnect()
            } else return c
        }
        error("Too many redirects")
    }

    private fun text(url: String): String {
        val c = get(url)
        if (c.responseCode != 200) error("HTTP ${c.responseCode}")
        return c.inputStream.bufferedReader().use { it.readText() }
    }

    fun current(ctx: Context): Pair<String, Long> {
        val pi = ctx.packageManager.getPackageInfo(ctx.packageName, 0)
        return (pi.versionName ?: "?") to pi.longVersionCode
    }

    /** Latest release or null if there is none. */
    suspend fun latest(): ReleaseInfo? = withContext(Dispatchers.IO) {
        val c = get("https://api.github.com/repos/$REPO/releases/latest")
        if (c.responseCode == 404) return@withContext null
        if (c.responseCode != 200) error("HTTP ${c.responseCode}")
        val o = JSONObject(c.inputStream.bufferedReader().use { it.readText() })
        val assets = o.optJSONArray("assets") ?: return@withContext null
        var apk: JSONObject? = null
        var meta: JSONObject? = null
        for (i in 0 until assets.length()) {
            val a = assets.getJSONObject(i)
            val n = a.optString("name")
            if (n.endsWith(".apk") && (apk == null || n.contains("release"))) apk = a
            if (n == "update.json") meta = a
        }
        val a = apk ?: return@withContext null
        var code: Long? = null
        var name = o.optString("tag_name").removePrefix("v")
        meta?.let {
            runCatching {
                val j = JSONObject(text(it.getString("browser_download_url")))
                code = j.optLong("versionCode", -1).takeIf { v -> v > 0 }
                j.optString("versionName").takeIf { v -> v.isNotBlank() }?.let { v -> name = v.removePrefix("v") }
            }
        }
        ReleaseInfo(
            versionName = name, versionCode = code,
            notes = o.optString("body").trim(),
            apkUrl = a.getString("browser_download_url"), apkSize = a.optLong("size"),
            sha256 = a.optString("digest").removePrefix("sha256:").takeIf { it.length == 64 },
        )
    }

    fun isNewer(ctx: Context, r: ReleaseInfo): Boolean {
        val (name, code) = current(ctx)
        r.versionCode?.let { return it > code }
        return compareVersions(r.versionName, name) > 0
    }

    fun compareVersions(a: String, b: String): Int {
        fun parts(s: String) = s.removePrefix("v").split('.', '-').map { it.takeWhile(Char::isDigit).toIntOrNull() ?: 0 }
        val x = parts(a); val y = parts(b)
        for (i in 0 until maxOf(x.size, y.size)) {
            val d = x.getOrElse(i) { 0 }.compareTo(y.getOrElse(i) { 0 })
            if (d != 0) return d
        }
        return 0
    }

    /** Downloads the APK into the cache, reporting progress 0..1. Verifies size, hash (if published) and package name. */
    suspend fun download(ctx: Context, r: ReleaseInfo, onProgress: (Float) -> Unit): File = withContext(Dispatchers.IO) {
        val dir = File(ctx.cacheDir, "update").apply { mkdirs() }
        val f = File(dir, "update.apk")
        f.delete()
        val c = get(r.apkUrl)
        if (c.responseCode != 200) error("HTTP ${c.responseCode}")
        val total = c.contentLengthLong.takeIf { it > 0 } ?: r.apkSize
        val md = MessageDigest.getInstance("SHA-256")
        var done = 0L
        c.inputStream.use { ins -> f.outputStream().use { out ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = ins.read(buf)
                if (n < 0) break
                out.write(buf, 0, n); md.update(buf, 0, n); done += n
                if (total > 0) onProgress((done.toFloat() / total).coerceIn(0f, 1f))
            }
        } }
        if (done < 100_000) { f.delete(); error("Download incomplete") }
        r.sha256?.let { want ->
            val got = md.digest().joinToString("") { "%02x".format(it) }
            if (!got.equals(want, true)) { f.delete(); error("Checksum mismatch") }
        }
        val info = ctx.packageManager.getPackageArchiveInfo(f.absolutePath, 0)
        if (info == null || info.packageName != PKG) { f.delete(); error("Not an update for this app") }
        f
    }

    /**
     * Installs [apk] with root and restarts the app. The install runs detached (the app is killed by it), so this only
     * returns when it fails. Returns the error text.
     */
    suspend fun install(apk: File): String {
        RootShell.run("rm -f $LOG; cp '${apk.absolutePath}' $TMP && chmod 644 $TMP")
        RootShell.run(
            "nohup sh -c '(sleep 1; pm install -r $TMP; rm -f $TMP; am start -n $PKG/.MainActivity) > $LOG 2>&1' >/dev/null 2>&1 &"
        )
        repeat(40) {
            delay(1000)
            val out = RootShell.lines("cat $LOG 2>/dev/null").joinToString("\n")
            if (out.contains("Failure") || out.contains("Error", true) || out.contains("Exception")) return out.trim()
        }
        return ""
    }
}

enum class UpdatePhase { IDLE, CHECKING, UP_TO_DATE, AVAILABLE, DOWNLOADING, INSTALLING, ERROR }

data class UpdateUi(
    val phase: UpdatePhase = UpdatePhase.IDLE,
    val latest: ReleaseInfo? = null,
    val progress: Float = 0f,
    val error: String? = null,
)
