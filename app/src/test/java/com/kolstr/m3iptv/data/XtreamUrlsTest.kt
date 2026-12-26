package com.kolstr.m3iptv.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class XtreamUrlsTest {
    @Test
    fun normalizeServerUrlAddsSchemeAndRemovesTrailingSlash() {
        assertEquals("http://example.com:8080", XtreamUrls.normalizeServerUrl(" example.com:8080/ "))
        assertEquals("https://example.com", XtreamUrls.normalizeServerUrl("https://example.com///"))
        assertEquals("", XtreamUrls.normalizeServerUrl("   "))
    }

    @Test
    fun isValidServerUrlRequiresHost() {
        assertTrue(XtreamUrls.isValidServerUrl("example.com:8080"))
        assertTrue(XtreamUrls.isValidServerUrl("https://iptv.example.com"))
        assertFalse(XtreamUrls.isValidServerUrl(""))
        assertFalse(XtreamUrls.isValidServerUrl("http://"))
    }

    @Test
    fun streamUrlEncodesCredentialsAndSupportsFallbackExtension() {
        val playlist = Playlist(
            id = "p1",
            name = "Test",
            serverUrl = "http://example.com:8080/",
            username = "user name",
            password = "p&ss/1",
        )

        assertEquals(
            "http://example.com:8080/live/user%20name/p%26ss%2F1/123.m3u8",
            XtreamUrls.streamUrl(playlist, 123, hls = true),
        )
        assertEquals(
            "http://example.com:8080/live/user%20name/p%26ss%2F1/123.ts",
            XtreamUrls.streamUrl(playlist, 123, hls = false),
        )
    }

    @Test
    fun apiUrlEncodesParameters() {
        val url = XtreamUrls.apiUrl(
            serverUrl = "example.com",
            username = "a b",
            password = "p&w",
            action = "get_short_epg",
            params = mapOf("stream_id" to "7", "limit" to "4"),
        )

        assertEquals(
            "http://example.com/player_api.php?username=a+b&password=p%26w" +
                "&action=get_short_epg&stream_id=7&limit=4",
            url,
        )
    }

    @Test
    fun derivePlaylistNameUsesHostAndNonDefaultPort() {
        assertEquals("example.com:8080", XtreamUrls.derivePlaylistName("http://www.example.com:8080/live"))
        assertEquals("example.com", XtreamUrls.derivePlaylistName("https://example.com"))
        assertEquals("192.168.1.5:25461", XtreamUrls.derivePlaylistName("192.168.1.5:25461"))
    }
}
