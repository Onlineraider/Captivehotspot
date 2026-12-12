package com.onlineraider.captivehotspot.data

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * A tiny persistent keyed collection backed by one JSON file. Writes are debounced and atomic
 * (temp file + rename). Enough for the few hundred records a hotspot ever sees; this is what the
 * app uses instead of a SQL database to keep the build simple.
 */
class JsonStore<T>(
    private val file: File,
    private val scope: CoroutineScope,
    private val keyOf: (T) -> String,
    private val encode: (T) -> JSONObject,
    private val decode: (JSONObject) -> T?,
) {
    private val lock = Any()
    private val map = LinkedHashMap<String, T>()
    private val _items = MutableStateFlow<List<T>>(emptyList())
    val items: StateFlow<List<T>> = _items
    private var saveQueued = false

    init {
        runCatching {
            if (file.exists()) {
                val arr = JSONArray(file.readText())
                for (i in 0 until arr.length()) {
                    decode(arr.getJSONObject(i))?.let { map[keyOf(it)] = it }
                }
            }
        }
        _items.value = map.values.toList()
    }

    fun get(key: String): T? = synchronized(lock) { map[key] }

    fun snapshot(): List<T> = synchronized(lock) { map.values.toList() }

    fun put(item: T) {
        synchronized(lock) {
            map[keyOf(item)] = item
            _items.value = map.values.toList()
        }
        scheduleSave()
    }

    /** Atomically transform an entry; [create] supplies a new one if missing (or null to skip). */
    fun modify(key: String, create: (() -> T)? = null, change: (T) -> T): T? {
        var result: T? = null
        synchronized(lock) {
            val cur = map[key] ?: create?.invoke()
            if (cur != null) {
                val next = change(cur)
                if (next != map[key]) {
                    map[key] = next
                    _items.value = map.values.toList()
                    scheduleSave()
                }
                result = next
            }
        }
        return result
    }

    fun remove(key: String) {
        synchronized(lock) {
            if (map.remove(key) != null) _items.value = map.values.toList()
        }
        scheduleSave()
    }

    private fun scheduleSave() {
        synchronized(lock) {
            if (saveQueued) return
            saveQueued = true
        }
        scope.launch {
            delay(400)
            flush()
        }
    }

    fun flush() {
        val json: String
        synchronized(lock) {
            saveQueued = false
            val arr = JSONArray()
            map.values.forEach { arr.put(encode(it)) }
            json = arr.toString()
        }
        runCatching {
            file.parentFile?.mkdirs()
            val tmp = File(file.parentFile, file.name + ".tmp")
            tmp.writeText(json)
            if (!tmp.renameTo(file)) {
                file.delete()
                tmp.renameTo(file)
            }
        }
    }
}
