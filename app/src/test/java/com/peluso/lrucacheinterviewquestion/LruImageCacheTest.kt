package com.peluso.lrucacheinterviewquestion

import kotlinx.coroutines.*
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

private data class Img(val id: String, val bytes: Int)

class LruImageCacheTest {

    private fun newCache(capBytes: Long, onEvict: (String, Img) -> Unit = {_,_->}) =
        LruImageCache<String, Img>(
            maxSizeBytes = capBytes,
            sizeOf = { _, v -> v.bytes.toLong() },
            onEvict = onEvict
        )

    // ---------- Task 1: LRU map + size accounting ----------

    @Test
    fun basicPutGetAndSize() = runTest {
        val cache = newCache(10_000)
        val a = Img("a", 1000)
        val b = Img("b", 2000)

        assertNull(cache.get("a"))
        cache.put("a", a)
        cache.put("b", b)

        assertEquals(a, cache.get("a"))
        assertEquals(3000, cache.sizeBytes())
        assertEquals(2, cache.count())
    }

    @Test
    fun recencyUpdatesOnGet() = runTest {
        val cache = newCache(3_000)
        cache.put("a", Img("a", 1000))
        cache.put("b", Img("b", 1000))
        cache.put("c", Img("c", 1000))

        // Touch 'a' so it's MRU: access order a > c > b after next put/evict check.
        assertNotNull(cache.get("a"))

        // Force eviction by inserting big item later (Task 2 will make this meaningful)
        cache.put("d", Img("d", 1500))  // eviction will happen in Task 2
        // We’ll verify proper eviction in a later test.
    }

    // ---------- Task 2: Eviction by size + onEvict ----------

    @Test
    fun evictsEldestUntilUnderCap() = runTest {
        val evicted = mutableListOf<String>()
        val cache = newCache(3_000) { k, _ -> evicted += k }

        cache.put("a", Img("a", 1000))
        cache.put("b", Img("b", 1000))
        cache.put("c", Img("c", 1000))
        // LRU order: a (oldest), b, c (newest)

        // Touch 'b' so order becomes: a (oldest), c, b (newest)
        cache.get("b")

        cache.put("d", Img("d", 1000))  // requires 1 eviction
        assertEquals(3, cache.count())
        assertEquals(listOf("a"), evicted)  // only 'a' evicted

        assertEquals(3, cache.count()) // should be b, c, d
        assertEquals(listOf("a"), evicted) // 'a' evicted
        assertNull(cache.get("a"))
        assertNotNull(cache.get("b"))
        assertNotNull(cache.get("c"))
        assertNotNull(cache.get("d"))
        assertEquals(4000 - 1000, cache.sizeBytes()) // 3k
    }

    @Test
    fun removeCallsEvictCallback() = runTest {
        val removed = mutableListOf<String>()
        val cache = newCache(3_000) { k, _ -> removed += k }
        cache.put("x", Img("x", 1000))
        cache.remove("x")
        assertEquals(listOf("x"), removed)
        assertEquals(0, cache.sizeBytes())
        assertEquals(0, cache.count())
    }

    // ---------- Task 3: Thread safety under contention ----------

    @Test
    fun concurrentPutsAndGetsStayConsistent() = runTest {
        val cache = newCache(100_000)
        val jobs = (0 until 100).map { i ->
            launch {
                cache.put("k$i", Img("$i", 1000))
                repeat(10) { cache.get("k$i") }
            }
        }
        jobs.joinAll()
        assertEquals(100, cache.count())
        assertEquals(100_000, cache.sizeBytes())
    }

    // ---------- Task 4: getOrLoad with in-flight de-dupe ----------

    @Test
    fun coalescesConcurrentLoads() = runTest {
        val cache = newCache(10_000)
        val started = AtomicInteger(0)

        suspend fun loader(k: String): Img {
            started.incrementAndGet()
            delay(50)
            return Img(k, 1000)
        }

        val results = coroutineScope {
            List(20) { async { cache.getOrLoad("same", ::loader) } }.awaitAll()
        }

        // All returned same value
        assertTrue(results.all { it.id == "same" })
        // But only one loader actually ran
        assertEquals(1, started.get())
        // And the value is cached
        assertNotNull(cache.get("same"))
        assertEquals(1000, cache.sizeBytes())
    }

    @Test
    fun loaderFailureDoesNotCache() = runTest {
        val cache = newCache(10_000)
        var attempts = 0

        suspend fun failingLoader(@Suppress("UNUSED_PARAMETER") k: String): Img {
            attempts++
            throw IllegalStateException("boom")
        }

        try { cache.getOrLoad("k", ::failingLoader) } catch (_: IllegalStateException) {}
        try { cache.getOrLoad("k", ::failingLoader) } catch (_: IllegalStateException) {}

        // Each call attempted (no cached value), and nothing stored
        assertEquals(2, attempts)
        assertNull(cache.get("k"))
        assertEquals(0, cache.sizeBytes())
    }
}
