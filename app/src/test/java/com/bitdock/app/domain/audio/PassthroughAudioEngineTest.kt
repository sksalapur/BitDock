package com.bitdock.app.domain.audio

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PassthroughAudioEngineTest {

    @Test
    fun passthroughNeverNeedsTranscodeAndValidatesNonZeroSize() = runBlocking {
        val sizes = mapOf(
            "content://dap/good.flac" to 1024L,
            "content://dap/empty.flac" to 0L
        )
        val engine = PassthroughAudioEngine(fileSizeProvider = { uri -> sizes[uri] })

        val probe = engine.probeAudio(
            uri = "content://phone/source.FLAC",
            fileSizeBytes = 1024L,
            fileName = "song.FLAC"
        )
        assertEquals("flac", probe.codec)
        assertFalse(engine.needsTranscode(probe))
        assertTrue(engine.validateIntegrity("content://dap/good.flac").isValid)
        assertFalse(engine.validateIntegrity("content://dap/empty.flac").isValid)
        assertFalse(engine.validateIntegrity("content://dap/missing.flac").isValid)
    }
}
