package com.mozhi.reader.core.datastore

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TapReadingSettingsTest {
    @Test
    fun `new installs read character dialogue only`() {
        val settings = ReaderSettings()

        assertTrue(settings.tapSentenceReadingEnabled)
        assertTrue(settings.tapSentenceDialogueOnly)
    }

    @Test
    fun `dialogue filter takes precedence when both switches are on`() {
        val settings = ReaderSettings(tapSentenceToSpeak = true, tapDialogueOnly = true)

        assertTrue(settings.tapSentenceReadingEnabled)
        assertTrue(settings.tapSentenceDialogueOnly)
    }

    @Test
    fun `turning off dialogue filter allows full text reading`() {
        val settings = ReaderSettings(tapSentenceToSpeak = true, tapDialogueOnly = false)

        assertTrue(settings.tapSentenceReadingEnabled)
        assertFalse(settings.tapSentenceDialogueOnly)
    }

    @Test
    fun `master switch off restores normal taps even when dialogue filter is on`() {
        val settings = ReaderSettings(tapSentenceToSpeak = false, tapDialogueOnly = true)

        assertFalse(settings.tapSentenceReadingEnabled)
        assertFalse(settings.tapSentenceDialogueOnly)
    }

    @Test
    fun `dialogue filter remains available when master switch is on`() {
        val settings = ReaderSettings(tapSentenceToSpeak = true, tapDialogueOnly = true)

        assertTrue(settings.tapSentenceReadingEnabled)
        assertTrue(settings.tapSentenceDialogueOnly)
    }
}
