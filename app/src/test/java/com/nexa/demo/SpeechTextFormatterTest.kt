package com.nexa.demo

import com.nexa.demo.utils.SpeechTextFormatter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeechTextFormatterTest {

    @Test
    fun `toSpeakableText strips html details markdown tables and emojis`() {
        val raw = """
            **📄 Document Scanned** — 12 text regions found

            <details><summary>View extracted text</summary>

            ```
            OD SPH -1.25 | CYL -0.50
            ```
            </details>

            | Test | Result |
            |------|--------|
            | Glucose | 92 mg/dL |
        """.trimIndent()

        val spoken = SpeechTextFormatter.toSpeakableText(raw)
        assertTrue(spoken.contains("Document Scanned"))
        assertTrue(spoken.contains("View extracted text"))
        assertTrue(spoken.contains("Glucose, 92 mg/dL"))
        assertFalse(spoken.contains("<details>"))
        assertFalse(spoken.contains("```"))
        assertFalse(spoken.contains("---"))
    }

    @Test
    fun `toSpeakableText preserves Indian language matras and detects Indic locales`() {
        val hindi = "**दवाइयाँ:** नेक्सप्रो 40 सुबह खाली पेट लें।"
        val spokenHindi = SpeechTextFormatter.toSpeakableText(hindi)
        assertTrue(spokenHindi.contains("दवाइयाँ"))
        assertEquals("hi", SpeechTextFormatter.detectSpeechLocale(spokenHindi)?.language)

        val tamil = "மருந்துகள்: காலை உணவுக்கு முன் எடுத்துக்கொள்ளவும்."
        assertEquals("ta", SpeechTextFormatter.detectSpeechLocale(tamil)?.language)

        val telugu = "మందులు: ప్రతి రోజు ఉదయం వేసుకోండి."
        assertEquals("te", SpeechTextFormatter.detectSpeechLocale(telugu)?.language)

        assertNull(SpeechTextFormatter.detectSpeechLocale("Active Medications: Nexpro 40 daily"))
    }

    @Test
    fun `chunkForTts splits long scan analysis below Android TTS limit`() {
        val sentence = "Right eye sphere is minus 1.25 diopters and cylinder is minus 0.50 diopters. "
        val longText = buildString {
            repeat(80) { append(sentence) }
        }
        assertTrue(longText.length > 4000)

        val chunks = SpeechTextFormatter.chunkForTts(longText, maxChunkChars = 1500)
        assertTrue(chunks.size >= 4)
        assertTrue(chunks.all { it.length <= 1500 && it.isNotEmpty() })
        val rejoined = chunks.joinToString(" ")
        assertTrue(rejoined.contains("Right eye sphere"))
    }
}
