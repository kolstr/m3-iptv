@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)

package com.kolstr.m3iptv.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kolstr.m3iptv.data.LiveCatalog
import com.kolstr.m3iptv.data.LiveCategory
import com.kolstr.m3iptv.data.Playlist
import com.kolstr.m3iptv.ui.components.EmptyState
import com.kolstr.m3iptv.ui.components.ErrorState
import com.kolstr.m3iptv.ui.components.LoadingState
import com.kolstr.m3iptv.ui.components.SectionHeader

@Composable
fun HomeScreen(
    activePlaylist: Playlist?,
    catalogState: CatalogState,
    recentCount: Int,
    onOpenPlaylists: () -> Unit,
    onAddPlaylist: () -> Unit,
    onOpenRecent: () -> Unit,
    onOpenBouquet: (String) -> Unit,
    onOpenSearch: () -> Unit,
    onRefresh: () -> Unit,
) {
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        HomeHeader(
            activePlaylist = activePlaylist,
            onOpenPlaylists = onOpenPlaylists,
            onOpenSearch = onOpenSearch,
        )
        when (catalogState) {
            CatalogState.NoPlaylist -> EmptyState(
                icon = Icons.Rounded.LiveTv,
                title = "Add your IPTV playlist",
                message = "Connect an Xtream Codes account to browse your live TV bouquets.",
                actionLabel = "Add playlist",
                onAction = onAddPlaylist,
            )

            CatalogState.Loading -> LoadingState(label = "Loading bouquets…")

            is CatalogState.Error -> ErrorState(
                message = catalogState.message,
                onRetry = onRefresh,
                title = "Couldn't load your playlist",
            )

            is CatalogState.Ready -> PullToRefreshBox(
                isRefreshing = catalogState.refreshing,
                onRefresh = onRefresh,
                modifier = Modifier.fillMaxSize(),
            ) {
                BouquetList(
                    catalog = catalogState.catalog,
                    recentCount = recentCount,
                    onOpenRecent = onOpenRecent,
                    onOpenBouquet = onOpenBouquet,
                )
            }
        }
    }
}

@Composable
private fun HomeHeader(
    activePlaylist: Playlist?,
    onOpenPlaylists: () -> Unit,
    onOpenSearch: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 4.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "Live TV",
                style = MaterialTheme.typography.headlineLarge,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            FilledTonalIconButton(
                onClick = onOpenPlaylists,
                shape = CircleShape,
                modifier = Modifier.size(48.dp),
            ) {
                Icon(Icons.AutoMirrored.Rounded.PlaylistPlay, contentDescription = "Playlists")
            }
        }
        if (activePlaylist != null) {
            Spacer(Modifier.height(2.dp))
            Surface(
                onClick = onOpenPlaylists,
                shape = CircleShape,
                color = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.widthIn(max = 300.dp),
            ) {
                Row(
                    modifier = Modifier.padding(start = 12.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Rounded.LiveTv, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = activePlaylist.name,
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.width(2.dp))
                    Icon(Icons.Rounded.ArrowDropDown, contentDescription = null, modifier = Modifier.size(20.dp))
                }
            }
            Spacer(Modifier.height(12.dp))
            Surface(
                onClick = onOpenSearch,
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 18.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Rounded.Search, contentDescription = null)
                    Spacer(Modifier.width(12.dp))
                    Text("Search channels", style = MaterialTheme.typography.bodyLarge)
                }
            }
        }
    }
}

@Composable
private fun BouquetList(
    catalog: LiveCatalog,
    recentCount: Int,
    onOpenRecent: () -> Unit,
    onOpenBouquet: (String) -> Unit,
) {
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .navigationBarsPadding(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item(key = "recent") {
            RecentlyViewedCard(
                count = recentCount,
                onClick = onOpenRecent,
                modifier = Modifier.animateItem(),
            )
        }
        item(key = "bouquets-header") {
            SectionHeader(
                title = "Bouquets",
                subtitle = "${catalog.categories.size} bouquets · ${catalog.channelCount} channels",
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp),
            )
        }
        itemsIndexed(
            items = catalog.categories,
            key = { _, category -> "category-${category.id}" },
        ) { index, category ->
            BouquetRow(
                category = category,
                colorIndex = index,
                onClick = { onOpenBouquet(category.id) },
                modifier = Modifier.animateItem(),
            )
        }
    }
}

@Composable
private fun RecentlyViewedCard(
    count: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Card(
        onClick = onClick,
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        ),
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.size(48.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.History, contentDescription = null, modifier = Modifier.size(26.dp))
                }
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text("Recently viewed", style = MaterialTheme.typography.titleLarge)
                Text(
                    text = when (count) {
                        0 -> "Channels you play will appear here"
                        1 -> "Last played channel"
                        else -> "Your last $count played channels"
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f),
                )
            }
            if (count > 0) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                ) {
                    Text(
                        text = count.toString(),
                        style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                }
                Spacer(Modifier.width(2.dp))
            }
            Icon(Icons.Rounded.ChevronRight, contentDescription = null)
        }
    }
}

@Composable
private fun BouquetRow(
    category: LiveCategory,
    colorIndex: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val palette = listOf(
        scheme.primaryContainer to scheme.onPrimaryContainer,
        scheme.secondaryContainer to scheme.onSecondaryContainer,
        scheme.tertiaryContainer to scheme.onTertiaryContainer,
    )
    val (container, content) = palette[colorIndex % palette.size]
    Surface(
        onClick = onClick,
        shape = MaterialTheme.shapes.large,
        color = scheme.surfaceContainerLow,
        contentColor = scheme.onSurface,
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(start = 12.dp, end = 10.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Surface(
                shape = MaterialTheme.shapes.medium,
                color = container,
                contentColor = content,
                modifier = Modifier.size(48.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.LiveTv, contentDescription = null, modifier = Modifier.size(24.dp))
                }
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = category.name,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = if (category.channels.size == 1) "1 channel" else "${category.channels.size} channels",
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.width(8.dp))
            Icon(
                imageVector = Icons.Rounded.ChevronRight,
                contentDescription = null,
                tint = scheme.onSurfaceVariant,
            )
        }
    }
}
