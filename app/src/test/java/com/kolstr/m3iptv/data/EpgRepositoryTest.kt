package com.kolstr.m3iptv.data

import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.Base64

class EpgRepositoryTest {
    private fun epgResponse(title: String, startSec: Long, stopSec: Long): MockResponse {
        val encoded = Base64.getEncoder().encodeToString(title.toByteArray())
        return MockResponse().setBody(
            """{"epg_listings":[{"title":"$encoded","start_timestamp":"$startSec","stop_timestamp":"$stopSec"}]}""",
        )
    }

    @Test
    fun currentProgramIsCachedUntilItEnds() {
        val server = MockWebServer()
        server.start()
        try {
            val now = 1_000_000L
            var clock = now
            val api = XtreamApi(OkHttpClient())
            val repository = EpgRepository(api, clock = { clock })
            val playlist = Playlist(
                id = "p1",
                name = "Test",
                serverUrl = server.url("/").toString().trimEnd('/'),
                username = "u",
                password = "p",
            )
            server.enqueue(epgResponse("Current Show", startSec = 990, stopSec = 1010))
            server.enqueue(epgResponse("Next Show", startSec = 1010, stopSec = 1050))

            val first = runBlocking { repository.currentProgram(playlist, 5) }
            assertEquals("Current Show", first?.title)
            assertEquals(1, server.requestCount)

            val cached = runBlocking { repository.currentProgram(playlist, 5) }
            assertEquals("Current Show", cached?.title)
            assertEquals(1, server.requestCount)

            clock = 1_011_000L
            val next = runBlocking { repository.currentProgram(playlist, 5) }
            assertEquals("Next Show", next?.title)
            assertEquals(2, server.requestCount)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun failedRequestReturnsNullAndBacksOff() {
        val server = MockWebServer()
        server.start()
        try {
            var clock = 5_000_000L
            val api = XtreamApi(OkHttpClient())
            val repository = EpgRepository(api, clock = { clock })
            val playlist = Playlist(
                id = "p1",
                name = "Test",
                serverUrl = server.url("/").toString().trimEnd('/'),
                username = "u",
                password = "p",
            )
            server.enqueue(MockResponse().setResponseCode(500))
            server.enqueue(epgResponse("Recovered", startSec = 4_990, stopSec = 5_100))

            assertNull(runBlocking { repository.currentProgram(playlist, 5) })
            assertEquals(1, server.requestCount)

            clock += 10_000L
            assertNull(runBlocking { repository.currentProgram(playlist, 5) })
            assertEquals(1, server.requestCount)

            clock += 25_000L
            assertEquals("Recovered", runBlocking { repository.currentProgram(playlist, 5) }?.title)
            assertEquals(2, server.requestCount)
        } finally {
            server.shutdown()
        }
    }
}
