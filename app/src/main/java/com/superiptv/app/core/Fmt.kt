package com.superiptv.app.core

import java.text.Normalizer
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.TimeUnit

/** Time, text and naming helpers. Pure Kotlin/JVM so they can be unit-tested without a device. */
object Fmt {
    private val clockFmt = DateTimeFormatter.ofPattern("HH:mm", Locale.getDefault())
    private val dayClockFmt = DateTimeFormatter.ofPattern("EEE d MMM · HH:mm", Locale.forLanguageTag("es"))
    private val dateFmt = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.forLanguageTag("es"))
    private val xmltvFmt = DateTimeFormatter.ofPattern("yyyyMMddHHmmss")

    fun clock(ms: Long, zone: ZoneId = ZoneId.systemDefault()): String =
        Instant.ofEpochMilli(ms).atZone(zone).format(clockFmt)

    fun dateClock(ms: Long, zone: ZoneId = ZoneId.systemDefault()): String =
        Instant.ofEpochMilli(ms).atZone(zone).format(dayClockFmt)

    fun dateShort(ms: Long, zone: ZoneId = ZoneId.systemDefault()): String =
        Instant.ofEpochMilli(ms).atZone(zone).format(dateFmt)

    fun timeRange(start: Long, end: Long, zone: ZoneId = ZoneId.systemDefault()): String =
        "${clock(start, zone)} – ${clock(end, zone)}"

    fun remaining(endMs: Long, nowMs: Long): String {
        val secs = ((endMs - nowMs) / 1000).coerceAtLeast(0)
        val m = secs / 60
        return if (m >= 60) "${m / 60} h ${m % 60} min" else "$m min"
    }

    /** 01:23:45 or 83:45 -> seconds. */
    fun parseDurationSeconds(raw: String): Int {
        val s = raw.trim()
        if (s.isEmpty()) return 0
        val parts = s.split(':').mapNotNull { it.trim().toIntOrNull() }
        return when (parts.size) {
            1 -> parts[0]
            2 -> parts[0] * 60 + parts[1]
            3 -> parts[0] * 3600 + parts[1] * 60 + parts[2]
            else -> 0
        }
    }

    fun formatDuration(seconds: Int): String {
        if (seconds <= 0) return ""
        val h = seconds / 3600
        val m = (seconds % 3600) / 60
        return if (h > 0) "${h} h ${m} min" else "$m min"
    }

    /** Position label for the VOD seek bar: mm:ss or h:mm:ss. */
    fun formatPosition(ms: Long): String {
        val total = (ms / 1000).coerceAtLeast(0)
        val h = total / 3600
        val m = (total % 3600) / 60
        val s = total % 60
        return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, s)
        else String.format(Locale.US, "%02d:%02d", m, s)
    }

    fun formatCount(n: Int): String = String.format(Locale.forLanguageTag("es"), "%,d", n).replace('\u00A0', '.')

    private val xmltvRegex = Regex("""^(\d{12,14})(?:\s*([+-])(\d{2}):?(\d{2}))?""")

    /**
     * Parses XMLTV timestamps: "20261216120000 +0100", "20261216120000", "202612161200 +0100".
     * Timestamps without an explicit offset are interpreted in the device time zone.
     */
    fun parseXmltvTime(raw: String?, defaultZone: ZoneId = ZoneId.systemDefault()): Long? {
        val s = raw?.trim().orEmpty()
        if (s.isEmpty()) return null
        val m = xmltvRegex.find(s) ?: return null
        val digits = m.groupValues[1].let { if (it.length == 12) "${it}00" else it }
        return try {
            val ldt = LocalDateTime.parse(digits, xmltvFmt)
            val sign = m.groupValues[2]
            if (sign == "+" || sign == "-") {
                val h = m.groupValues[3].toIntOrNull() ?: 0
                val min = m.groupValues[4].toIntOrNull() ?: 0
                val mult = if (sign == "-") -1 else 1
                val offset = ZoneOffset.ofHoursMinutes(mult * h, mult * min)
                ldt.atOffset(offset).toInstant().toEpochMilli()
            } else {
                ldt.atZone(defaultZone).toInstant().toEpochMilli()
            }
        } catch (_: Exception) {
            null
        }
    }

    /** Normalizes channel names for fuzzy EPG matching: lowercase, no accents, alphanumeric only. */
    fun normalizeEpgName(raw: String): String {
        val decomposed = Normalizer.normalize(raw, Normalizer.Form.NFD)
        val sb = StringBuilder(decomposed.length)
        for (ch in decomposed) {
            if (ch.code in 0x0300..0x036F) continue
            if (ch.isLetterOrDigit()) sb.append(ch.lowercaseChar())
        }
        return sb.toString()
    }

    /** Same as normalizeEpgName but drops common quality suffixes (HD, FHD, 4K...). */
    fun stripQualitySuffix(normalized: String): String {
        val suffixes = listOf("fullhd", "fhd", "uhd", "hd", "sd", "4k", "8k", "hq", "backup", "op1", "op2")
        var s = normalized
        var changed = true
        while (changed) {
            changed = false
            for (suffix in suffixes) {
                if (s.length > suffix.length + 1 && s.endsWith(suffix)) {
                    s = s.dropLast(suffix.length)
                    changed = true
                }
            }
        }
        return s
    }

    fun normalizeNameKey(raw: String): String = raw.trim().lowercase(Locale.ROOT)

    fun parseYear(raw: String): String {
        val m = Regex("""(19|20)\d{2}""").find(raw) ?: return ""
        return m.value
    }

    fun escapeLike(raw: String): String = raw.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")

    fun initials(name: String): String {
        val clean = name.trim()
        if (clean.isEmpty()) return "TV"
        val words = clean.split(Regex("""[\s\-_./:|]+""")).filter { it.isNotEmpty() }
        val letters = StringBuilder()
        for (w in words) {
            val c = w.firstOrNull { it.isLetterOrDigit() } ?: continue
            letters.append(c.uppercaseChar())
            if (letters.length >= 2) break
        }
        if (letters.isEmpty()) return "TV"
        if (letters.length == 1 && clean.length >= 2) {
            val second = clean.getOrNull(1)?.takeIf { it.isLetterOrDigit() }
            if (second != null) letters.append(second.uppercaseChar())
        }
        return letters.toString()
    }

    fun plural(n: Int, singular: String, plural: String): String = if (n == 1) "$n $singular" else "$n $plural"

    fun utcDay(ms: Long): Long = ms - Math.floorMod(ms, TimeUnit.DAYS.toMillis(1))
}
