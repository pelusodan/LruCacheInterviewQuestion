package com.peluso.lrucacheinterviewquestion

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.LinkedHashMap
import java.util.concurrent.ConcurrentHashMap

/**
 * TODO requirements:
 * - Size-bounded LRU by total bytes (not entry count).
 * - Thread-safe.
 * - getOrLoad(key, loader) that coalesces concurrent loads of the same key.
 */
class LruImageCache<K, V>(
    private val maxSizeBytes: Long,
    private val sizeOf: (K, V) -> Long,
    private val onEvict: (K, V) -> Unit = { _, _ -> },
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
) {

    init { require(maxSizeBytes > 0) }

    // LRU order on access.
    private val lru = object : LinkedHashMap<K, V>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<K, V>?): Boolean {
            return false // We'll evict manually to run callbacks deterministically.
        }
    }

    // Task 3: protect state with a Mutex.
    private val mutex = Mutex()
    private var currentSize = 0L

    // Task 4: in-flight load de-duplication.
    private val inFlight = ConcurrentHashMap<K, Deferred<V>>()

    /** Task 1: naive get (recency should update automatically via LinkedHashMap) */
    suspend fun get(key: K): V? {
        // TODO
        return null
    }

    /** Task 1: put + update size */
    suspend fun put(key: K, value: V) {
        // TODO
    }

    /** Task 2: remove key & call onEvict */
    suspend fun remove(key: K): V? {
        // TODO
        return null
    }

    /** Task 4: cache or load; coalesce concurrent loaders; store on success. */
    suspend fun getOrLoad(key: K, loader: suspend (K) -> V): V {
        // TODO
        throw NotImplementedError()
    }

    /** Helpers for tests/metrics */
    suspend fun sizeBytes(): Long {
        // TODO
        return -1
    }
    suspend fun count(): Int {
        // TODO
        return -1
    }

    /** Task 2: evict until under max. Must be called with lock held. */
    private fun evictIfNeeded() {
        // TODO
    }
}
