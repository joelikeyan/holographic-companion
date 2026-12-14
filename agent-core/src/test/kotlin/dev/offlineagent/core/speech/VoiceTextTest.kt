package dev.offlineagent.core.speech

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceTextTest {
    @Test fun defaultAndSavedVoices() {
        assertEquals(ZoeySpeaker.HEART, ZoeySpeaker.restore(-1))
        assertEquals(ZoeySpeaker.HEART, ZoeySpeaker.restore(11))
        assertEquals(ZoeySpeaker.BELLA, ZoeySpeaker.restore(2))
        assertEquals(ZoeySpeaker.SARAH, ZoeySpeaker.restore(9))
    }

    @Test fun splitsLongRepliesWithoutLosingWords() {
        val text = "Hello! " + "Can you hear me? ".repeat(40).trim()
        val chunks = speechSegments(text).toList()
        assertEquals(text, chunks.joinToString(" "))
        assertTrue(chunks.all { it.length <= 180 && it.endsWith("?") })
        assertTrue(speechSegments("  \n ").none())
    }

    @Test fun preservesSurrogatePairsAcrossBreaks() {
        val word = "A".repeat(179) + "🙂" + "B".repeat(200)
        val chunks = speechSegments(word).toList()
        assertEquals(word, chunks.joinToString(""))
        assertTrue(chunks.none { it.last().isHighSurrogate() })
    }
}
