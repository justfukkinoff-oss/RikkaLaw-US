package me.rerere.ai.util

import android.content.Context
import android.util.Log
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.concurrent.Executors

private const val TAG = "KeyRoulette"

interface KeyRoulette {
    fun next(keys: String, providerId: String = ""): String

    companion object {
        fun default(): KeyRoulette = DefaultKeyRoulette()

        /**
         * LRU polling, persistent storage to cacheDir/lru_key_roulette.json
         * Distinguish multiple provider instances of the same type through providerId, which is passed in when calling next()
         */
        fun lru(context: Context): KeyRoulette = LruKeyRoulette(context)
    }
}

private val SPLIT_KEY_REGEX = "[\\s,]+".toRegex() // Space breaks and commas

private fun splitKey(key: String): List<String> {
    return key
        .split(SPLIT_KEY_REGEX)
        .map { it.trim() }
        .filter { it.isNotBlank() }
        .distinct()
}

private class DefaultKeyRoulette : KeyRoulette {
    override fun next(keys: String, providerId: String): String {
        val keyList = splitKey(keys)
        return if (keyList.isNotEmpty()) {
            keyList.random()
        } else {
            keys
        }
    }
}

private const val LRU_CACHE_FILE = "lru_key_roulette.json"
private const val EXPIRE_DURATION_MS = 24 * 60 * 60 * 1000L // 1 day

// Global file lock to prevent multiple provider instances from concurrently reading and writing the same file
private object LruFileLock

// File structure: Map<providerId, Map<apiKey, lastUsedTimestamp>>
private typealias LruCache = Map<String, Map<String, Long>>

// In-memory mirror of the last known persisted state, guarded by LruFileLock. There
// can be one LruKeyRoulette instance per provider (Claude, OpenAI, Google, ...), all
// sharing the same on-disk file, so this has to be shared at file scope — not a field
// on the class — for next() calls on different instances to stay read-after-write
// consistent with each other without re-reading the file on every call.
private var memoryCache: LruCache? = null

// next() used to write the LRU cache to disk synchronously on every call, blocking
// whichever thread built the request (streamText's callbackFlow body isn't always on
// Dispatchers.IO). The selection itself must stay synchronous — next() returns the
// chosen key immediately, callers need it right away — but the disk write doesn't need
// to happen before next() returns. Route it through a single-threaded executor so
// writes still land in call order (submission happens inside the synchronized block,
// i.e. in the same order calls to next() were serialized) without blocking next()
// itself on file I/O.
private val writeExecutor = Executors.newSingleThreadExecutor { runnable ->
    Thread(runnable, "LruKeyRoulette-writer").apply { isDaemon = true }
}

private class LruKeyRoulette(
    private val context: Context,
) : KeyRoulette {

    override fun next(keys: String, providerId: String): String {
        val keyList = splitKey(keys)
        if (keyList.isEmpty()) return keys

        synchronized(LruFileLock) {
            val now = System.currentTimeMillis()
            val allCache = (memoryCache ?: loadCache()).toMutableMap()

            // Get the records of this provider and filter out expired entries and entries not in the current key list
            val providerCache = (allCache[providerId] ?: emptyMap())
                .filter { (k, lastUsed) -> k in keyList && now - lastUsed < EXPIRE_DURATION_MS }
                .toMutableMap()

            // Prioritize keys that have never been used, otherwise choose the keys that have not been used for the longest time.
            val selected = keyList.firstOrNull { it !in providerCache }
                ?: providerCache.minByOrNull { it.value }!!.key

            providerCache[selected] = now
            allCache[providerId] = providerCache

            // Clean up records where the entire provider entry has expired
            allCache.entries.removeIf { (id, cache) ->
                id != providerId && cache.values.all { now - it >= EXPIRE_DURATION_MS }
            }

            memoryCache = allCache
            writeExecutor.execute { saveCache(allCache) }
            return selected
        }
    }

    private fun loadCache(): LruCache {
        return try {
            val file = File(context.cacheDir, LRU_CACHE_FILE)
            if (!file.exists()) return emptyMap()
            Json.decodeFromString(file.readText())
        } catch (e: Exception) {
            Log.w(TAG, "loadCache: failed to read LRU key cache, starting empty", e)
            emptyMap()
        }
    }

    private fun saveCache(cache: LruCache) {
        try {
            File(context.cacheDir, LRU_CACHE_FILE).writeText(Json.encodeToString(cache))
        } catch (e: Exception) {
            Log.w(TAG, "saveCache: failed to persist LRU key cache", e)
        }
    }
}
