package com.kolstr.m3iptv.data

/**
 * Returns the channel [direction] steps away from [currentStreamId] within [channels],
 * wrapping around at both ends. Returns null when there is nothing to switch to.
 */
fun channelInDirection(
    channels: List<LiveChannel>,
    currentStreamId: Int,
    direction: Int,
): LiveChannel? {
    if (channels.size <= 1 || direction == 0) return null
    val index = channels.indexOfFirst { it.streamId == currentStreamId }
    if (index < 0) return null
    val targetIndex = ((index + direction) % channels.size + channels.size) % channels.size
    return channels[targetIndex].takeIf { it.streamId != currentStreamId }
}
