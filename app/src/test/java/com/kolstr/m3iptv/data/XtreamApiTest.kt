package com.kolstr.m3iptv.data

import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.util.Base64

class XtreamApiTest {
    private val accountJson = """
        {
          "user_info": {"username": "alice", "auth": 1, "status": "Active", "is_trial": "0"},
          "server_info": {"url": "example.com", "port": "8080"}
        }
    """.trimIndent()

    private fun withServer(block: (MockWebServer) -> Unit) {
        val server = MockWebServer()
        server.start()
        try {
            block(server)
        } finally {
            server.shutdown()
        }
    }

    private fun baseUrl(server: MockWebServer) = server.url("/").toString().trimEnd('/')

    private fun playlist(server: MockWebServer) = Playlist(
        id = "playlist-1",
        name = "Test",
        serverUrl = baseUrl(server),
        username = "alice",
        password = "s3cret",
    )

    @Test
    fun verifyCredentialsRequestsPlayerApi() = withServer { server ->
        server.enqueue(MockResponse().setBody(accountJson))
        val api = XtreamApi(OkHttpClient())

        val account = runBlocking {
            api.verifyCredentials(baseUrl(server), "alice", "s3cret")
        }

        assertEquals("alice", account.username)
        assertEquals("Active", account.status)
        val request = server.takeRequest()
        val path = request.path.orEmpty()
        assertTrue(path.startsWith("/player_api.php?"))
        assertTrue(path.contains("username=alice"))
        assertTrue(path.contains("password=s3cret"))
    }

    @Test
    fun fetchLiveStreamsRequestsActionAndParsesResponse() = withServer { server ->
        server.enqueue(
            MockResponse().setBody(
                """[{"stream_id": 7, "name": "Channel 7", "stream_icon": "http://icon/7.png", "category_id": "3"}]""",
            ),
        )
        val api = XtreamApi(OkHttpClient())

        val streams = runBlocking { api.fetchLiveStreams(playlist(server)) }

        assertEquals(1, streams.size)
        assertEquals(7, streams[0].streamId)
        assertEquals("Channel 7", streams[0].name)
        assertEquals("3", streams[0].categoryId)
        val path = server.takeRequest().path.orEmpty()
        assertTrue(path.contains("action=get_live_streams"))
    }

    @Test
    fun fetchShortEpgRequestsStreamIdAndDecodesListings() = withServer { server ->
        val title = Base64.getEncoder().encodeToString("Late Night".toByteArray())
        server.enqueue(
            MockResponse().setBody(
                """{"epg_listings":[{"title":"$title","start_timestamp":"100","stop_timestamp":"200","now_playing":"1"}]}""",
            ),
        )
        val api = XtreamApi(OkHttpClient())

        val listings = runBlocking { api.fetchShortEpg(playlist(server), streamId = 12) }

        assertEquals(1, listings.size)
        assertEquals("Late Night", listings[0].program.title)
        assertEquals(100_000L, listings[0].program.startMillis)
        assertTrue(listings[0].nowPlaying)
        val path = server.takeRequest().path.orEmpty()
        assertTrue(path.contains("action=get_short_epg"))
        assertTrue(path.contains("stream_id=12"))
        assertTrue(path.contains("limit=4"))
    }

    @Test
    fun httpServerErrorBecomesServerException() = withServer { server ->
        server.enqueue(MockResponse().setResponseCode(500))
        val api = XtreamApi(OkHttpClient())

        try {
            runBlocking { api.fetchLiveCategories(playlist(server)) }
            fail("Expected server exception")
        } catch (e: XtreamException) {
            assertEquals(XtreamException.Kind.Server, e.kind)
        }
    }

    @Test
    fun httpAuthErrorBecomesAuthException() = withServer { server ->
        server.enqueue(MockResponse().setResponseCode(401))
        val api = XtreamApi(OkHttpClient())

        try {
            runBlocking { api.fetchLiveCategories(playlist(server)) }
            fail("Expected auth exception")
        } catch (e: XtreamException) {
            assertEquals(XtreamException.Kind.Auth, e.kind)
        }
    }

    @Test
    fun disconnectedServerBecomesNetworkException() = withServer { server ->
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AT_START))
        val api = XtreamApi(OkHttpClient())

        try {
            runBlocking { api.fetchLiveCategories(playlist(server)) }
            fail("Expected network exception")
        } catch (e: XtreamException) {
            assertEquals(XtreamException.Kind.Network, e.kind)
            assertEquals("Could not reach the server. Check the URL and your connection.", e.userMessage())
        }
    }

    @Test
    fun invalidJsonBecomesParsingException() = withServer { server ->
        server.enqueue(MockResponse().setBody("<html>not json</html>"))
        val api = XtreamApi(OkHttpClient())

        try {
            runBlocking { api.fetchLiveCategories(playlist(server)) }
            fail("Expected parsing exception")
        } catch (e: XtreamException) {
            assertEquals(XtreamException.Kind.Parsing, e.kind)
        }
    }
}
