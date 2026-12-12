package com.fieldrepository.app.recording

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException

class MicLockTest {
    @get:Rule val tmp = TemporaryFolder()

    @After fun clear() = MicLock.reset()

    @Test fun `one recorder holds the microphone at a time`() {
        val legacy = Any()
        assertTrue(MicLock.acquire(MicLock.SESSION))
        assertFalse(MicLock.acquire(legacy))
        assertTrue(MicLock.acquire(MicLock.SESSION))
        MicLock.release(legacy)
        assertEquals(MicLock.SESSION, MicLock.holder.value)
        MicLock.release(MicLock.SESSION)
        assertNull(MicLock.holder.value)
        assertTrue(MicLock.acquire(legacy))
        assertTrue(MicLock.held)
    }
}
