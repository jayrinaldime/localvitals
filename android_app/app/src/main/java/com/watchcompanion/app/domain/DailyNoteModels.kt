package com.watchcompanion.app.domain

import java.util.Locale
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class NapWindow(val start: String, val end: String, val note: String? = null)

object DailyNoteCodec {
    val PRESET_TAGS: List<String> = listOf("workout", "caffeine", "travel", "alcohol", "sick")
    const val MAX_NAP_WINDOWS = 8

    private val TIME_REGEX = Regex("^(?:[01]\\d|2[0-3]):[0-5]\\d$")
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = false
    }

    fun isValidHhmm(value: String): Boolean = TIME_REGEX.matches(value)

    fun formatHhmm(hour: Int, minute: Int): String = String.format(Locale.US, "%02d:%02d", hour, minute)

    fun parseHhmm(value: String?): Pair<Int, Int>? {
        val valid = value?.takeIf(::isValidHhmm) ?: return null
        val parts = valid.split(':')
        val hour = parts.getOrNull(0)?.toIntOrNull() ?: return null
        val minute = parts.getOrNull(1)?.toIntOrNull() ?: return null
        return hour to minute
    }

    fun parseNapWindows(rawJson: String?): List<NapWindow> {
        if (rawJson.isNullOrBlank()) return emptyList()
        return runCatching {
            json.decodeFromString<List<NapWindow>>(rawJson)
                .filter { isValidHhmm(it.start) && isValidHhmm(it.end) }
                .take(MAX_NAP_WINDOWS)
        }.getOrDefault(emptyList())
    }

    fun encodeNapWindows(naps: List<NapWindow>): String? {
        val sanitized = naps
            .filter { isValidHhmm(it.start) && isValidHhmm(it.end) }
            .take(MAX_NAP_WINDOWS)
            .map { nap ->
                nap.copy(note = nap.note?.trim()?.takeIf { it.isNotEmpty() })
            }
        return if (sanitized.isEmpty()) null else json.encodeToString(sanitized)
    }

    fun parseTags(rawJson: String?): List<String> {
        if (rawJson.isNullOrBlank()) return emptyList()
        return runCatching {
            json.decodeFromString<List<String>>(rawJson)
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .distinct()
        }.getOrDefault(emptyList())
    }

    fun encodeTags(tags: List<String>): String? {
        val cleaned = tags.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        return if (cleaned.isEmpty()) null else json.encodeToString(cleaned)
    }

    fun normalizeTag(raw: String): String = raw.trim().lowercase(Locale.US).replace(Regex("\\s+"), "-")
}
