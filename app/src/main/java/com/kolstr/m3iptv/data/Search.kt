package com.kolstr.m3iptv.data

import java.text.Normalizer
import java.util.Locale

data class ChannelEntry(
    val channel: LiveChannel,
    val categoryName: String,
    val searchName: String,
    val compactName: String,
)

data class ChannelHit(
    val channel: LiveChannel,
    val categoryName: String,
)

data class SearchResult(
    val hits: List<ChannelHit> = emptyList(),
    val truncated: Boolean = false,
)

private val DIACRITICS = Regex("\\p{Mn}+")
private val SEPARATORS = Regex("[^\\p{L}\\p{N}]+")

fun normalizeSearch(text: String): String {
    val decomposed = Normalizer.normalize(text.lowercase(Locale.ROOT), Normalizer.Form.NFD)
    return decomposed.replace(DIACRITICS, "").replace(SEPARATORS, " ").trim()
}

fun buildChannelEntry(channel: LiveChannel, categoryName: String): ChannelEntry {
    val normalized = normalizeSearch(channel.name)
    return ChannelEntry(channel, categoryName, normalized, normalized.replace(" ", ""))
}

fun searchChannels(entries: List<ChannelEntry>, rawQuery: String, limit: Int = 200): SearchResult {
    val query = normalizeSearch(rawQuery)
    val tokens = query.split(' ').filter { it.isNotEmpty() }
    if (tokens.isEmpty()) return SearchResult()

    val compactQuery = tokens.joinToString("")
    val matches = ArrayList<ScoredHit>()
    entries.forEachIndexed { index, entry ->
        val name = entry.searchName
        val compact = entry.compactName
        val matchesAll = tokens.all { name.contains(it) } || compact.contains(compactQuery)
        if (!matchesAll) return@forEachIndexed

        val score = when {
            name == query || compact == compactQuery -> 0
            name.startsWith(query) || compact.startsWith(compactQuery) -> 1
            name.split(' ').any { word -> word.startsWith(tokens.first()) } -> 2
            else -> 3
        }
        matches += ScoredHit(score, index, entry)
    }

    matches.sortWith(compareBy({ it.score }, { it.entry.searchName.length }, { it.index }))
    val truncated = matches.size > limit
    return SearchResult(
        hits = matches.take(limit).map { ChannelHit(it.entry.channel, it.entry.categoryName) },
        truncated = truncated,
    )
}

private data class ScoredHit(
    val score: Int,
    val index: Int,
    val entry: ChannelEntry,
)

class CatalogIndex(val catalog: LiveCatalog) {
    private val entriesByCategory: Map<String, List<LiveChannel>> =
        catalog.categories.associate { it.id to it.channels }

    val entries: List<ChannelEntry> = catalog.categories.flatMap { category ->
        category.channels.map { buildChannelEntry(it, category.name) }
    }

    val byStreamId: Map<Int, LiveChannel> = entries.associate { it.channel.streamId to it.channel }

    private val categoryNames: Map<String, String> =
        catalog.categories.associate { it.id to it.name }

    fun category(categoryId: String): LiveCategory? =
        entriesByCategory[categoryId]?.let { channels ->
            LiveCategory(categoryId, categoryNames[categoryId].orEmpty(), channels)
        }

    fun search(query: String, limit: Int = 200): SearchResult = searchChannels(entries, query, limit)
}
