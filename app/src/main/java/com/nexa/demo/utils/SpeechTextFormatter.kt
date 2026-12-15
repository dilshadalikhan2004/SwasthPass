package com.nexa.demo.utils

import java.util.Locale

/**
 * Normalizes Markdown/HTML scan & LLM outputs into clean plain prose suitable
 * for Android's offline TextToSpeech engine, detects Indic/multilingual scripts,
 * and splits long texts into chunks below [TextToSpeech.getMaxSpeechInputLength].
 */
object SpeechTextFormatter {

    private val HTML_TAG_REGEX = Regex("<[^>]+>")
    private val MARKDOWN_LINK_REGEX = Regex("\\[([^\\]]+)]\\([^)]+\\)")
    private val TABLE_DIVIDER_REGEX = Regex("(?m)^\\s*\\|?[\\s:\\-|]+\\|\\s*$")
    private val CODE_FENCE_REGEX = Regex("```[a-zA-Z0-9_-]*")
    private val EMOJI_AND_SYMBOL_REGEX = Regex("[\\p{So}\\p{Cs}]+")
    private val BULLET_LINE_START_REGEX = Regex("(?m)^\\s*[-*+]\\s+")
    private val MULTI_PUNCT_REGEX = Regex("([,;:.!?])\\s*([,;:.!?])+")

    val LOCALE_EN_IN = Locale("en", "IN")
    val INDIAN_LANGUAGE_CODES = setOf("en", "hi", "ta", "te", "kn", "ml", "mr", "bn", "gu", "pa", "or", "ur", "as")

    fun toSpeakableText(rawMarkdown: String): String {
        if (rawMarkdown.isBlank()) return ""
        return rawMarkdown
            .replace("\r\n", "\n")
            .replace(CODE_FENCE_REGEX, " ")
            .replace(MARKDOWN_LINK_REGEX, "$1")
            .replace(HTML_TAG_REGEX, " ")
            .replace(TABLE_DIVIDER_REGEX, "\n")
            .replace(Regex("(?m)^\\s*\\|\\s*"), "")
            .replace(Regex("(?m)\\s*\\|\\s*$"), "")
            .replace("|", ", ")
            .replace(BULLET_LINE_START_REGEX, ". ")
            .replace(EMOJI_AND_SYMBOL_REGEX, " ")
            .replace(Regex("[#*`_>~]+"), " ")
            .replace(Regex("(?m)^\\s*-{3,}\\s*$"), " ")
            .replace(Regex("\\n+"), ". ")
            .replace(Regex("\\s+"), " ")
            .replace(Regex("\\s*,\\s*"), ", ")
            .replace(MULTI_PUNCT_REGEX, "$1 ")
            .trim()
            .trimStart('.', ',', ' ')
    }

    /**
     * Detects dominant Indic or non-Latin script in [text] so multilingual AI
     * responses and scanned prescriptions automatically speak in the matching voice.
     * Returns null when [text] is Latin/English so the user's preferred Indian English
     * voice is used.
     */
    fun detectSpeechLocale(text: String): Locale? {
        if (text.isBlank()) return null
        val counts = mutableMapOf<String, Int>()
        for (ch in text) {
            val code = ch.code
            val lang = when (code) {
                in 0x0900..0x097F -> "hi"
                in 0x0980..0x09FF -> "bn"
                in 0x0A00..0x0A7F -> "pa"
                in 0x0A80..0x0AFF -> "gu"
                in 0x0B00..0x0B7F -> "or"
                in 0x0B80..0x0BFF -> "ta"
                in 0x0C00..0x0C7F -> "te"
                in 0x0C80..0x0CFF -> "kn"
                in 0x0D00..0x0D7F -> "ml"
                in 0x0600..0x06FF -> "ur"
                else -> null
            }
            if (lang != null) {
                counts[lang] = (counts[lang] ?: 0) + 1
            }
        }
        val best = counts.maxByOrNull { it.value } ?: return null
        if (best.value < 4) return null
        return Locale(best.key, "IN")
    }

    fun formatVoiceLanguageLabel(locale: Locale): String {
        val lang = locale.language.lowercase(Locale.US)
        val country = locale.country.uppercase(Locale.US)
        val base = when (lang) {
            "en" -> if (country == "IN") "Indian English" else "English ($country)"
            "hi" -> "Hindi"
            "ta" -> "Tamil"
            "te" -> "Telugu"
            "kn" -> "Kannada"
            "ml" -> "Malayalam"
            "mr" -> "Marathi"
            "bn" -> "Bengali"
            "gu" -> "Gujarati"
            "pa" -> "Punjabi"
            "or" -> "Odia"
            "ur" -> "Urdu"
            else -> locale.getDisplayLanguage(Locale.ENGLISH).ifBlank { lang.uppercase(Locale.US) }
        }
        return if (country.isNotBlank() && !(lang == "en" && country != "IN")) {
            "$base ($lang-$country)"
        } else {
            base
        }
    }

    fun sampleGreetingForLocale(locale: Locale): String {
        return when (locale.language.lowercase(Locale.US)) {
            "hi" -> "नमस्ते, आपका स्वास्थ्य पास भारतीय आवाज़ तैयार है।"
            "ta" -> "வணக்கம், உங்கள் ஸ்வாஸ்த்பாஸ் இந்திய குரல் தயாராக உள்ளது."
            "te" -> "నమస్కారం, మీ స్వాస్థ్‌పాస్ భారతీయ వాయిస్ సిద్ధంగా ఉంది."
            "kn" -> "ನಮಸ್ಕಾರ, ನಿಮ್ಮ ಸ್ವಾಸ್ಥ್‌ಪಾಸ್ ಭಾರತೀಯ ಧ್ವನಿ ಸಿದ್ಧವಾಗಿದೆ."
            "ml" -> "നമസ്കാരം, നിങ്ങളുടെ സ്വാസ്ഥ്പാസ് ഇന്ത്യൻ ശബ്ദം തയ്യാറാണ്."
            "mr" -> "नमस्कार, तुमचा स्वास्थपास भारतीय आवाज तयार आहे."
            "bn" -> "নমস্কার, আপনার স্বাস্থপাস ভারতীয় ভয়েস প্রস্তুত।"
            "gu" -> "નમસ્તે, તમારો સ્વાસ્થપાસ ભારતીય અવાજ તૈયાર છે."
            "pa" -> "ਸਤ ਸ੍ਰੀ ਅਕਾਲ, ਤੁਹਾਡੀ ਸਵਾਸਥਪਾਸ ਭਾਰਤੀ ਆਵਾਜ਼ ਤਿਆਰ ਹੈ।"
            else -> "Namaste, your Swasthpass Indian voice is ready."
        }
    }

    fun chunkForTts(text: String, maxChunkChars: Int = 3200): List<String> {
        val cleaned = text.trim()
        if (cleaned.isEmpty()) return emptyList()
        val limit = maxChunkChars.coerceAtLeast(200)
        if (cleaned.length <= limit) return listOf(cleaned)

        val chunks = mutableListOf<String>()
        var cursor = 0
        while (cursor < cleaned.length) {
            val remaining = cleaned.length - cursor
            if (remaining <= limit) {
                val tail = cleaned.substring(cursor).trim()
                if (tail.isNotEmpty()) chunks.add(tail)
                break
            }
            val windowEnd = cursor + limit
            var splitAt = -1
            for (delim in listOf(". ", "! ", "? ", "। ", "\n", ", ", " ")) {
                val found = cleaned.lastIndexOf(delim, windowEnd - 1)
                if (found >= cursor + limit / 3) {
                    splitAt = found + delim.length
                    break
                }
            }
            if (splitAt <= cursor) {
                splitAt = windowEnd
            }
            val part = cleaned.substring(cursor, splitAt).trim()
            if (part.isNotEmpty()) chunks.add(part)
            cursor = splitAt
            while (cursor < cleaned.length && cleaned[cursor].isWhitespace()) {
                cursor++
            }
        }
        return chunks
    }
}
