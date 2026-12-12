package com.onlineraider.captivehotspot.data

import com.onlineraider.captivehotspot.Strings
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.util.zip.ZipInputStream

/** Imports and serves the "Custom Website" (a single HTML file or a ZIP with index.html). */
class PortalFiles(private val context: Context) {
    private val base = File(context.filesDir, "portal")
    val siteDir = File(base, "site")

    sealed class ImportResult {
        data class Success(val name: String, val bytes: Long, val files: Int) : ImportResult()
        data class Failure(val message: String) : ImportResult()
    }

    fun displayName(uri: Uri): String {
        runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) return c.getString(0) ?: "website"
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/') ?: "website"
    }

    fun import(uri: Uri): ImportResult {
        val name = displayName(uri)
        val tmp = File(base, "site_new")
        try {
            tmp.deleteRecursively()
            tmp.mkdirs()
            val stream = context.contentResolver.openInputStream(uri)
                ?: return ImportResult.Failure(Strings.tr("Datei konnte nicht geöffnet werden."))
            var total = 0L
            var count = 0
            stream.use { raw ->
                val input = BufferedInputStream(raw)
                input.mark(8)
                val magic = ByteArray(4)
                val n = input.read(magic)
                input.reset()
                val isZip = n == 4 && magic[0] == 'P'.code.toByte() && magic[1] == 'K'.code.toByte() &&
                    magic[2].toInt() == 3 && magic[3].toInt() == 4
                if (isZip) {
                    val r = extractZip(input, tmp)
                    total = r.first
                    count = r.second
                } else {
                    val r = copyHtml(input, tmp)
                    total = r
                    count = 1
                }
            }
            // Support ZIPs that wrap everything in a single top-level folder.
            var root = tmp
            if (!File(root, "index.html").exists()) {
                val kids = root.listFiles()?.toList().orEmpty()
                if (kids.size == 1 && kids[0].isDirectory && File(kids[0], "index.html").exists()) root = kids[0]
            }
            if (!File(root, "index.html").exists()) {
                tmp.deleteRecursively()
                return ImportResult.Failure(Strings.tr("Im ZIP fehlt eine index.html (im Hauptordner)."))
            }
            siteDir.deleteRecursively()
            base.mkdirs()
            if (root == tmp) {
                if (!tmp.renameTo(siteDir)) return ImportResult.Failure(Strings.tr("Seite konnte nicht gespeichert werden."))
            } else {
                if (!root.renameTo(siteDir)) return ImportResult.Failure(Strings.tr("Seite konnte nicht gespeichert werden."))
                tmp.deleteRecursively()
            }
            return ImportResult.Success(name, total, count)
        } catch (e: ImportException) {
            tmp.deleteRecursively()
            return ImportResult.Failure(e.message ?: "Import fehlgeschlagen.")
        } catch (e: Exception) {
            tmp.deleteRecursively()
            return ImportResult.Failure(Strings.trf("Import fehlgeschlagen: %s", e.message ?: ""))
        }
    }

    fun remove() {
        siteDir.deleteRecursively()
    }

    fun hasSite(): Boolean = File(siteDir, "index.html").exists()

    /** Resolves a request path to a file inside the site directory (null if outside / missing). */
    fun resolve(path: String): File? {
        val rel = path.trimStart('/').ifEmpty { "index.html" }
        val f = File(siteDir, rel)
        return try {
            val canon = f.canonicalFile
            val root = siteDir.canonicalFile
            if (!canon.path.startsWith(root.path + File.separator) && canon != root) return null
            when {
                canon.isFile -> canon
                canon.isDirectory && File(canon, "index.html").isFile -> File(canon, "index.html")
                else -> null
            }
        } catch (_: Exception) {
            null
        }
    }

    private class ImportException(message: String) : Exception(message)

    private fun copyHtml(input: InputStream, dir: File): Long {
        val out = File(dir, "index.html")
        var total = 0L
        FileOutputStream(out).use { o ->
            val buf = ByteArray(16 * 1024)
            while (true) {
                val r = input.read(buf)
                if (r < 0) break
                total += r
                if (total > MAX_HTML) throw ImportException("HTML-Datei ist größer als 5 MB.")
                o.write(buf, 0, r)
            }
        }
        val head = out.readText(Charsets.UTF_8).take(4096)
        if (!head.contains("<")) throw ImportException("Die Datei sieht nicht wie HTML aus.")
        return total
    }

    private fun extractZip(input: InputStream, dir: File): Pair<Long, Int> {
        val root = dir.canonicalFile
        var total = 0L
        var count = 0
        ZipInputStream(input).use { zip ->
            while (true) {
                val e = zip.nextEntry ?: break
                val name = e.name.replace('\\', '/')
                if (name.startsWith("__MACOSX/") || name.substringAfterLast('/').startsWith("._")) continue
                if (name.startsWith("/") || name.split('/').any { it == ".." }) {
                    throw ImportException("ZIP enthält ungültige Pfade.")
                }
                val target = File(dir, name).canonicalFile
                if (!target.path.startsWith(root.path + File.separator)) {
                    throw ImportException("ZIP enthält ungültige Pfade.")
                }
                if (e.isDirectory) {
                    target.mkdirs()
                    continue
                }
                if (++count > MAX_FILES) throw ImportException(Strings.trf("ZIP enthält zu viele Dateien (max. %d).", MAX_FILES))
                target.parentFile?.mkdirs()
                FileOutputStream(target).use { o ->
                    val buf = ByteArray(16 * 1024)
                    while (true) {
                        val r = zip.read(buf)
                        if (r < 0) break
                        total += r
                        if (total > MAX_ZIP_TOTAL) throw ImportException("ZIP ist entpackt größer als 50 MB.")
                        o.write(buf, 0, r)
                    }
                }
            }
        }
        return total to count
    }

    private companion object {
        const val MAX_HTML = 5L * 1024 * 1024
        const val MAX_ZIP_TOTAL = 50L * 1024 * 1024
        const val MAX_FILES = 2000
    }
}
