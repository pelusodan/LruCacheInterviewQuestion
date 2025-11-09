package com.peluso.lrucacheinterviewquestion

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.LinkedHashMap
import java.util.concurrent.ConcurrentHashMap

/**
 * Size-bounded, coroutine-friendly LRU cache.
 * - Evicts by *total bytes* (via sizeOf).
 * - Thread-safe via a single Mutex.
 * - getOrLoad de-dupes concurrent loads for the same key.
 */
class LruImageCache<K, V>(
    private val maxSizeBytes: Long,
    private val sizeOf: (K, V) -> Long,
    private val onEvict: (K, V) -> Unit = { _, _ -> },
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
) {

    init { require(maxSizeBytes > 0) }

    private val lru = object : LinkedHashMap<K, V>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<K, V>?): Boolean {
            // Evict manually so we can run callbacks and keep precise accounting.
            return false
        }
    }

    private val mutex = Mutex()
    private var currentSize = 0L

    // Tracks in-progress loads so callers coalesce on the same Deferred.
    private val inFlight = ConcurrentHashMap<K, Deferred<V>>()

    /** Returns cached value or null. Touch updates recency. */
    suspend fun get(key: K): V? = mutex.withLock {
        lru[key]
    }

    /** Insert/replace and evict as needed. */
    suspend fun put(key: K, value: V) {
        mutex.withLock {
            val prev = lru.put(key, value)
            if (prev != null) currentSize -= sizeOf(key, prev)
            currentSize += sizeOf(key, value)
            evictIfNeeded()
        }
    }

    /** Remove a key if present; calls onEvict for the removed value. */
    suspend fun remove(key: K): V? = mutex.withLock {
        val removed = lru.remove(key)
        if (removed != null) {
            currentSize -= sizeOf(key, removed)
            onEvict(key, removed)
        }
        removed
    }

    /**
     * Get from cache or load via [loader].
     * Multiple concurrent callers for the same key share a single in-flight load.
     * On failure/cancellation, nothing is cached.
     */
    suspend fun getOrLoad(key: K, loader: suspend (K) -> V): V {
        // Fast path: cached?
        mutex.withLock {
            lru[key]?.let { return it }
        }

        // Ensure only one loader runs per key.
        val deferred = inFlight.getOrPut(key) {
            scope.async(Dispatchers.IO) {
                try {
                    val loaded = loader(key)
                    put(key, loaded) // safe; handles eviction under lock
                    loaded
                } finally {
                    inFlight.remove(key)
                }
            }
        }

        return deferred.await()
    }

    /** For tests/metrics. */
    suspend fun sizeBytes(): Long = mutex.withLock { currentSize }
    suspend fun count(): Int = mutex.withLock { lru.size }

    /** Must be called with mutex held. */
    private fun evictIfNeeded() {
        val it = lru.entries.iterator()
        while (currentSize > maxSizeBytes && it.hasNext()) {
            val eldest = it.next()
            it.remove()
            currentSize -= sizeOf(eldest.key, eldest.value)
            onEvict(eldest.key, eldest.value)
        }
    }
}
