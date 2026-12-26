package com.kolstr.m3iptv.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.Base64

class EpgTest {
    private fun listing(
        title: String,
        start: Long,
        stop: Long,
        nowPlaying: Boolean = false,
    ) = EpgListing(EpgProgram(title, null, start, stop), nowPlaying)

    @Test
    fun selectCurrentProgramPicksProgramCoveringNow() {
        val listings = listOf(
            listing("Past", 0, 100),
            listing("Now", 100, 200),
            listing("Next", 200, 300),
        )

        assertEquals("Past", selectCurrentProgram(listings, 50)?.title)
        assertEquals("Now", selectCurrentProgram(listings, 150)?.title)
        assertEquals("Now", selectCurrentProgram(listings, 100)?.title)
        assertEquals("Next", selectCurrentProgram(listings, 200)?.title)
        assertNull(selectCurrentProgram(listings, 300))
    }

    @Test
    fun selectCurrentProgramFallsBackToNowPlayingFlag() {
        val listings = listOf(
            listing("Flagged", 0, 100, nowPlaying = true),
            listing("Other", 0, 50),
        )

        assertEquals("Flagged", selectCurrentProgram(listings, 500)?.title)
    }

    @Test
    fun selectCurrentProgramPrefersLatestStartOnOverlap() {
        val listings = listOf(
            listing("Long", 0, 1000),
            listing("Short", 400, 600),
        )

        assertEquals("Short", selectCurrentProgram(listings, 500)?.title)
    }

    @Test
    fun progressClampsBetweenZeroAndOne() {
        val program = EpgProgram("Show", null, startMillis = 1_000, stopMillis = 2_000)

        assertEquals(0f, program.progressAt(500), 0.001f)
        assertEquals(0f, program.progressAt(1_000), 0.001f)
        assertEquals(0.5f, program.progressAt(1_500), 0.001f)
        assertEquals(1f, program.progressAt(2_500), 0.001f)
        assertEquals(0f, EpgProgram("Zero", null, 1_000, 1_000).progressAt(1_000), 0.001f)
        assertTrue(program.isLiveAt(1_500))
        assertFalse(program.isLiveAt(2_000))
    }

    @Test
    fun decodeEpgTextHandlesBase64PlainTextAndBlank() {
        assertEquals("Morning Show", decodeEpgText(Base64.getEncoder().encodeToString("Morning Show".toByteArray())))
        val unpadded = Base64.getEncoder().encodeToString("Sports News".toByteArray()).trimEnd('=')
        assertEquals("Sports News", decodeEpgText(unpadded))
        assertEquals("CNN", decodeEpgText("CNN"))
        assertEquals("News", decodeEpgText("News"))
        assertEquals("Plain title", decodeEpgText("Plain title"))
        assertNull(decodeEpgText(null))
        assertNull(decodeEpgText("   "))
    }

    @Test
    fun parseEpgEpochHandlesSecondsMillisAndDateTime() {
        assertEquals(1_735_000_000_000L, parseEpgEpoch("1735000000"))
        assertEquals(1_735_000_000_000L, parseEpgEpoch("1735000000000"))
        assertEquals(
            LocalDateTime.of(2024, 12, 24, 12, 0)
                .atZone(ZoneId.systemDefault())
                .toInstant()
                .toEpochMilli(),
            parseEpgEpoch("2024-12-24 12:00:00"),
        )
        assertNull(parseEpgEpoch("not a date"))
        assertNull(parseEpgEpoch(null))
    }

    @Test
    fun addRecentEntryMovesToFrontAndRespectsPerPlaylistLimit() {
        val a1 = RecentRef("p1", 1)
        val a2 = RecentRef("p1", 2)
        val a3 = RecentRef("p1", 3)
        val b1 = RecentRef("p2", 1)

        val initial = listOf(a1, a2, b1)
        assertEquals(listOf(a2, a1, b1), addRecentEntry(initial, a2))
        assertEquals(listOf(a3, a2, b1), addRecentEntry(listOf(a2, b1, a1), a3, perPlaylistLimit = 2))
    }
}
