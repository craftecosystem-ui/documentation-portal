package com.offlinetracer.imaging

import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertSame
import kotlin.test.assertTrue

class ParallelTest {

    private val original = Parallel.maxThreads

    @AfterTest
    fun restore() {
        Parallel.maxThreads = original
    }

    private class ProbeFailure(val share: Int) : RuntimeException("share $share")

    @Test
    fun aFailedCallDoesNotPoisonTheNextOne() {
        Parallel.maxThreads = 8
        assertFailsWith<ProbeFailure> {
            Parallel.chunks(8 * 64, 64) { from, _ -> if (from == 0) throw ProbeFailure(0) }
        }
        val visits = IntArray(8 * 64)
        Parallel.chunks(8 * 64, 64) { from, to -> for (i in from until to) visits[i]++ }
        for (i in visits.indices) assertEquals(1, visits[i], "index $i after a failed call")
    }
}
