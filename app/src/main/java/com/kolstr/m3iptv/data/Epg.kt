package com.kolstr.m3iptv.data

import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Base64
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets

fun selectCurrentProgram(listings: List<EpgListing>, nowMillis: Long): EpgProgram? {
    val live = listings.filter { it.program.isLiveAt(nowMillis) }
    if (live.isNotEmpty()) return live.maxByOrNull { it.program.startMillis }?.program
    return listings.firstOrNull { it.nowPlaying }?.program
}

private val BASE64_PATTERN = Regex("^[A-Za-z0-9+/]+$")

fun decodeEpgText(raw: String?): String? {
    val text = raw?.trim().orEmpty()
    if (text.isEmpty()) return null
    val unpadded = text.trimEnd('=')
    if (unpadded.length >= 4 && BASE64_PATTERN.matches(unpadded)) {
        val padding = (4 - unpadded.length % 4) % 4
        val bytes = runCatching { Base64.getDecoder().decode(unpadded + "=".repeat(padding)) }.getOrNull()
        if (bytes != null) {
            val decoded = decodeUtf8Strict(bytes)
            if (decoded != null && decoded.none { it != '\n' && it != '\r' && it != '\t' && it.isISOControl() }) {
                return decoded.trim().takeIf { it.isNotEmpty() }
            }
        }
    }
    return text
}

private fun decodeUtf8Strict(bytes: ByteArray): String? = runCatching {
    StandardCharsets.UTF_8.newDecoder()
        .onMalformedInput(CodingErrorAction.REPORT)
        .onUnmappableCharacter(CodingErrorAction.REPORT)
        .decode(ByteBuffer.wrap(bytes))
        .toString()
}.getOrNull()

private val EPG_DATE_TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")

fun parseEpgEpoch(raw: String?): Long? {
    val text = raw?.trim().orEmpty()
    if (text.isEmpty()) return null
    text.toLongOrNull()?.let { value ->
        return if (value > 100_000_000_000L) value else value * 1000L
    }
    return runCatching { LocalDateTime.parse(text, EPG_DATE_TIME).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli() }
        .getOrNull()
}

private val CLOCK_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

fun formatClock(millis: Long): String =
    Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).format(CLOCK_FORMAT)

fun EpgProgram.timeRangeLabel(): String = "${formatClock(startMillis)} – ${formatClock(stopMillis)}"

fun addRecentEntry(list: List<RecentRef>, ref: RecentRef, perPlaylistLimit: Int = 20): List<RecentRef> {
    val ordered = listOf(ref) + list.filterNot { it.playlistId == ref.playlistId && it.streamId == ref.streamId }
    val counts = HashMap<String, Int>()
    return ordered.filter { entry ->
        val count = counts.getOrDefault(entry.playlistId, 0)
        if (count < perPlaylistLimit) {
            counts[entry.playlistId] = count + 1
            true
        } else {
            false
        }
    }
}
