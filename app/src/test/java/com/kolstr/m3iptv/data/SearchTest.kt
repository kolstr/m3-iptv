package com.kolstr.m3iptv.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchTest {
    private val entries = listOf(
        "Das Erste",
        "Erste Hilfe",
        "Tagesschau",
        "ARD 1",
        "ARD ZDF",
        "Café TV",
        "Sport1",
        "EuroSport",
    ).mapIndexed { index, name ->
        buildChannelEntry(
            LiveChannel(streamId = index + 1, name = name, categoryId = "c1"),
            categoryName = "General",
        )
    }

    @Test
    fun normalizeSearchStripsDiacriticsAndSeparators() {
        assertEquals("cafe tv", normalizeSearch("  Café-TV  "))
        assertEquals("ard 1", normalizeSearch("ARD-1"))
        assertEquals("", normalizeSearch("  --- "))
    }

    @Test
    fun exactMatchesRankFirstThenPrefixes() {
        val result = searchChannels(entries, "ard 1")

        assertEquals(listOf("ARD 1"), result.hits.map { it.channel.name })
    }

    @Test
    fun searchIsCaseAndDiacriticInsensitive() {
        val result = searchChannels(entries, "CAFE")

        assertEquals(listOf("Café TV"), result.hits.map { it.channel.name })
    }

    @Test
    fun compactQueryMatchesChannelWithSeparator() {
        val result = searchChannels(entries, "ard1")

        assertEquals(listOf("ARD 1"), result.hits.map { it.channel.name })
    }

    @Test
    fun allTokensMustMatch() {
        val result = searchChannels(entries, "das erste")

        assertEquals(listOf("Das Erste"), result.hits.map { it.channel.name })
    }

    @Test
    fun prefixMatchesComeBeforeContainsMatches() {
        val result = searchChannels(entries, "sport")

        assertEquals(listOf("Sport1", "EuroSport"), result.hits.map { it.channel.name })
    }

    @Test
    fun noMatchAndEmptyQueryReturnEmptyResult() {
        assertTrue(searchChannels(entries, "doesnotexist").hits.isEmpty())
        assertTrue(searchChannels(entries, "   ").hits.isEmpty())
        assertFalse(searchChannels(entries, "ard").truncated)
    }

    @Test
    fun limitTruncatesResults() {
        val result = searchChannels(entries, "ard", limit = 1)

        assertEquals(1, result.hits.size)
        assertTrue(result.truncated)
    }

    @Test
    fun catalogIndexResolvesCategoriesAndStreamIds() {
        val catalog = LiveCatalog(
            categories = listOf(
                LiveCategory(
                    id = "sports",
                    name = "Sports",
                    channels = listOf(LiveChannel(1, "Sport1", categoryId = "sports")),
                ),
                LiveCategory(
                    id = "news",
                    name = "News",
                    channels = listOf(LiveChannel(2, "Tagesschau", categoryId = "news")),
                ),
            ),
            fetchedAt = 0L,
        )
        val index = CatalogIndex(catalog)

        assertEquals("Sports", index.category("sports")?.name)
        assertEquals(listOf(1), index.category("sports")?.channels?.map { it.streamId })
        assertEquals("Tagesschau", index.byStreamId[2]?.name)
        assertEquals("News", index.search("tagesschau").hits.single().categoryName)
    }
}
