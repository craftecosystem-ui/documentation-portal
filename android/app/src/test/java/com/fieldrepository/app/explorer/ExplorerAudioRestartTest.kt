package com.fieldrepository.app.explorer

import com.fieldrepository.app.explorer.data.explorerAudioStopsOnStart
import org.junit.Assert.assertTrue
import org.junit.Test

class ExplorerAudioRestartTest {

    @Test
    fun `a restart with nothing loaded stops at once`() {
        assertTrue(explorerAudioStopsOnStart(redelivered = true, loaded = false))
    }
}
