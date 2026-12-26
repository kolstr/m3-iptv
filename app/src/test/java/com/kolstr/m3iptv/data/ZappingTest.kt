package com.kolstr.m3iptv.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ZappingTest {
    private val channels = listOf(
        LiveChannel(streamId = 1, name = "One"),
        LiveChannel(streamId = 2, name = "Two"),
        LiveChannel(streamId = 3, name = "Three"),
    )

    @Test
    fun movesToNextAndPreviousChannel() {
        assertEquals(2, channelInDirection(channels, 1, 1)?.streamId)
        assertEquals(3, channelInDirection(channels, 2, 1)?.streamId)
        assertEquals(1, channelInDirection(channels, 2, -1)?.streamId)
    }

    @Test
    fun wrapsAroundAtBothEnds() {
        assertEquals(1, channelInDirection(channels, 3, 1)?.streamId)
        assertEquals(3, channelInDirection(channels, 1, -1)?.streamId)
    }

    @Test
    fun returnsNullWhenNothingToSwitchTo() {
        assertNull(channelInDirection(channels, 1, 0))
        assertNull(channelInDirection(channels, 99, 1))
        assertNull(channelInDirection(channels.take(1), 1, 1))
        assertNull(channelInDirection(emptyList(), 1, 1))
    }
}
