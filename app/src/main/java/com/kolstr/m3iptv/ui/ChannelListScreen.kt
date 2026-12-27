@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.kolstr.m3iptv.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.kolstr.m3iptv.data.LiveChannel
import com.kolstr.m3iptv.ui.components.ChannelRow
import com.kolstr.m3iptv.ui.components.EmptyState
import com.kolstr.m3iptv.ui.components.ScreenHeader
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged

@Composable
fun ChannelListScreen(
    title: String,
    channels: List<LiveChannel>,
    epg: Map<Int, EpgUi>,
    emptyIcon: ImageVector,
    emptyTitle: String,
    emptyMessage: String,
    onBack: () -> Unit,
    onOpenSearch: () -> Unit,
    onPlay: (LiveChannel) -> Unit,
    onVisibleChannels: (List<Int>) -> Unit,
    topInset: Dp = 0.dp,
) {
    val listState = rememberLazyListState()
    val now by produceState(initialValue = System.currentTimeMillis()) {
        while (true) {
            delay(15_000)
            value = System.currentTimeMillis()
        }
    }

    Column(Modifier.fillMaxSize().statusBarsPadding().padding(top = topInset)) {
        ScreenHeader(title = title, onBack = onBack, onSearch = onOpenSearch)
        if (channels.isEmpty()) {
            EmptyState(icon = emptyIcon, title = emptyTitle, message = emptyMessage)
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .navigationBarsPadding(),
                contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                itemsIndexed(
                    items = channels,
                    key = { _, channel -> channel.streamId },
                ) { _, channel ->
                    ChannelRow(
                        channel = channel,
                        epgUi = epg[channel.streamId],
                        now = now,
                        onClick = { onPlay(channel) },
                        modifier = Modifier.animateItem(),
                    )
                }
            }
            LaunchedEffect(listState, channels) {
                snapshotFlow {
                    listState.layoutInfo.visibleItemsInfo.mapNotNull { info ->
                        channels.getOrNull(info.index)?.streamId
                    }
                }
                    .distinctUntilChanged()
                    .collectLatest { ids ->
                        if (ids.isNotEmpty()) {
                            delay(120)
                            onVisibleChannels(ids)
                        }
                    }
            }
        }
    }
}
