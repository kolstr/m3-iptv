package com.kolstr.m3iptv.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.Base64

class XtreamParserTest {
    private fun accountJson(auth: Int, status: String) = """
        {
          "user_info": {
            "username": "alice",
            "password": "secret",
            "auth": $auth,
            "status": "$status",
            "is_trial": "1",
            "max_connections": "2"
          },
          "server_info": {"url": "example.com", "port": "8080"}
        }
    """.trimIndent()

    @Test
    fun parseAccountReadsActiveAccount() {
        val account = XtreamParser.parseAccount(accountJson(auth = 1, status = "Active"))

        assertEquals("alice", account.username)
        assertEquals("Active", account.status)
        assertTrue(account.isTrial)
    }

    @Test
    fun parseAccountRejectsFailedAuth() {
        try {
            XtreamParser.parseAccount(accountJson(auth = 0, status = "Active"))
            fail("Expected authentication failure")
        } catch (e: XtreamException) {
            assertEquals(XtreamException.Kind.Auth, e.kind)
        }
    }

    @Test
    fun parseAccountRejectsExpiredAccount() {
        try {
            XtreamParser.parseAccount(accountJson(auth = 1, status = "Expired"))
            fail("Expected expired account rejection")
        } catch (e: XtreamException) {
            assertEquals(XtreamException.Kind.Auth, e.kind)
            assertEquals("Account is Expired", e.message)
        }
    }

    @Test
    fun parseCategoriesKeepsApiOrderAndDropsDuplicates() {
        val body = """
            [
              {"category_id": "7", "category_name": "News"},
              {"category_id": "2", "category_name": " Sports "},
              {"category_id": 7, "category_name": "News again"}
            ]
        """.trimIndent()

        val categories = XtreamParser.parseCategories(body)

        assertEquals(listOf("7", "2"), categories.map { it.id })
        assertEquals(listOf("News", "Sports"), categories.map { it.name })
    }

    @Test
    fun parseCategoriesReportsAuthFailureObject() {
        try {
            XtreamParser.parseCategories("""{"user_info":{"auth":0}}""")
            fail("Expected authentication failure")
        } catch (e: XtreamException) {
            assertEquals(XtreamException.Kind.Auth, e.kind)
        }
    }

    @Test
    fun parseStreamsAcceptsStringAndNumericFields() {
        val body = """
            [
              {"stream_id": 101, "name": " ARD ", "stream_icon": "http://img/ard.png", "epg_channel_id": "ard.de", "category_id": "5"},
              {"stream_id": "102", "name": "ZDF", "stream_icon": "not-a-url", "category_id": 5},
              {"stream_id": 103, "name": "No icon", "stream_icon": ""},
              {"stream_id": 104, "name": ""},
              {"name": "Missing id"}
            ]
        """.trimIndent()

        val streams = XtreamParser.parseStreams(body)

        assertEquals(listOf(101, 102, 103), streams.map { it.streamId })
        assertEquals("ARD", streams[0].name)
        assertEquals("http://img/ard.png", streams[0].icon)
        assertEquals("ard.de", streams[0].epgChannelId)
        assertEquals("5", streams[0].categoryId)
        assertNull(streams[1].icon)
        assertEquals("5", streams[1].categoryId)
        assertNull(streams[2].icon)
        assertEquals("", streams[2].categoryId)
    }

    @Test
    fun parseEpgDecodesBase64AndSkipsInvalidListings() {
        val title = Base64.getEncoder().encodeToString("Morning Show".toByteArray())
        val description = Base64.getEncoder().encodeToString("News and weather".toByteArray())
        val plainTitle = Base64.getEncoder().encodeToString("Evening News".toByteArray())
        val body = """
            {
              "epg_listings": [
                {"title": "$title", "description": "$description", "start_timestamp": "1735000000", "stop_timestamp": "1735003600", "now_playing": 1},
                {"title": "$plainTitle", "start": "2024-12-24 12:00:00", "end": "2024-12-24 13:00:00", "now_playing": 0},
                {"title": "Broken", "start_timestamp": "1735000000", "stop_timestamp": "1734990000"}
              ]
            }
        """.trimIndent()

        val listings = XtreamParser.parseEpg(body)

        assertEquals(2, listings.size)
        assertEquals("Morning Show", listings[0].program.title)
        assertEquals("News and weather", listings[0].program.description)
        assertEquals(1_735_000_000_000L, listings[0].program.startMillis)
        assertEquals(1_735_003_600_000L, listings[0].program.stopMillis)
        assertTrue(listings[0].nowPlaying)
        assertEquals("Evening News", listings[1].program.title)
        val expectedStart = LocalDateTime.of(2024, 12, 24, 12, 0)
            .atZone(ZoneId.systemDefault())
            .toInstant()
            .toEpochMilli()
        assertEquals(expectedStart, listings[1].program.startMillis)
        assertFalse(listings[1].nowPlaying)
    }

    @Test
    fun buildCatalogPreservesOrderAndAddsOrphans() {
        val categories = listOf(
            CategoryInfo("10", "Sports"),
            CategoryInfo("20", "News"),
            CategoryInfo("30", "Empty"),
        )
        val streams = listOf(
            LiveStreamInfo(3, "Sport 3", null, null, "10"),
            LiveStreamInfo(1, "News 1", null, null, "20"),
            LiveStreamInfo(2, "Sport 2", null, null, "10"),
            LiveStreamInfo(3, "Sport 3 duplicate", null, null, "10"),
            LiveStreamInfo(9, "Orphan", null, null, "99"),
        )

        val catalog = buildCatalog(categories, streams, fetchedAt = 1234L)

        assertEquals(listOf("Sports", "News", "Other channels"), catalog.categories.map { it.name })
        assertEquals(listOf(3, 2), catalog.categories[0].channels.map { it.streamId })
        assertEquals(listOf(1), catalog.categories[1].channels.map { it.streamId })
        assertEquals(listOf(9), catalog.categories[2].channels.map { it.streamId })
        assertEquals("10", catalog.categories[0].channels[0].categoryId)
        assertEquals(UNCATEGORIZED_ID, catalog.categories[2].channels[0].categoryId)
        assertEquals(4, catalog.channelCount)
        assertEquals(1234L, catalog.fetchedAt)
    }

    @Test
    fun buildCatalogUsesOtherChannelsWhenCategoriesMissing() {
        val streams = listOf(LiveStreamInfo(1, "Only channel", null, null, ""))

        val catalog = buildCatalog(emptyList(), streams, fetchedAt = 0L)

        assertEquals(listOf("Other channels"), catalog.categories.map { it.name })
        assertEquals(1, catalog.channelCount)
    }
}
