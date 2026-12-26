@file:androidx.annotation.OptIn(UnstableApi::class)

package com.kolstr.m3iptv.data

import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StreamInfoTest {
    // SPS from a 1920x1080 progressive 25 fps H.264 stream (TS), prefixed with start code.
    private val progressiveSps = hexToBytes("0000000167640028ac2b403c0113f2e02d4040405000003e80000c350e00000301312d00004c4b4bbcb82800")

    // Synthetic SPS: 1920x1080 interlaced, timing 50 fields/s (num_units_in_tick=1, time_scale=50).
    private val interlacedSps = hexToBytes("0000000167640028ace501e0111f780880000003008000001942")

    @Test
    fun parsesProgressiveSpsFromTsStream() {
        val info = parseH264Sps(progressiveSps)

        assertEquals(1920, info?.width)
        assertEquals(1080, info?.height)
        assertFalse(info?.interlaced ?: true)
        assertEquals(25.0, info?.frameRate ?: 0.0, 0.001)
    }

    @Test
    fun parsesInterlacedSps() {
        val info = parseH264Sps(interlacedSps)

        assertEquals(1920, info?.width)
        assertEquals(1080, info?.height)
        assertTrue(info?.interlaced ?: false)
        assertEquals(25.0, info?.frameRate ?: 0.0, 0.001)
    }

    @Test
    fun labelFormatsProgressiveStream() {
        val format = Format.Builder()
            .setSampleMimeType(MimeTypes.VIDEO_H264)
            .setInitializationData(listOf(progressiveSps, byteArrayOf(0x68.toByte())))
            .build()

        val info = videoStreamInfo(1920, 1080, format)

        assertEquals("1080p@25fps", info?.label)
    }

    @Test
    fun labelFormatsInterlacedStreamWithFieldRate() {
        val format = Format.Builder()
            .setSampleMimeType(MimeTypes.VIDEO_H264)
            .setInitializationData(listOf(interlacedSps))
            .build()

        val info = videoStreamInfo(1920, 1080, format)

        assertEquals("1080i@50fps", info?.label)
    }

    @Test
    fun fallsBackToFormatFrameRateWithoutSps() {
        val format = Format.Builder()
            .setSampleMimeType(MimeTypes.VIDEO_H265)
            .setFrameRate(50f)
            .build()

        val info = videoStreamInfo(1280, 720, format)

        assertEquals("720p@50fps", info?.label)
    }

    @Test
    fun omitsFrameRateWhenUnknown() {
        val format = Format.Builder()
            .setSampleMimeType(MimeTypes.VIDEO_H264)
            .build()

        assertEquals("720p", videoStreamInfo(1280, 720, format)?.label)
    }

    @Test
    fun usesSpsDimensionsWhenVideoSizeMissing() {
        val format = Format.Builder()
            .setSampleMimeType(MimeTypes.VIDEO_H264)
            .setInitializationData(listOf(progressiveSps))
            .build()

        assertEquals("1080p@25fps", videoStreamInfo(0, 0, format)?.label)
    }

    @Test
    fun returnsNullForUnknownSizeAndFormat() {
        assertNull(videoStreamInfo(0, 0, null))
        assertNull(parseH264Sps(byteArrayOf(0, 0, 1, 0x68)))
        assertNull(parseH264Sps(hexToBytes("0000000167640028")))
    }

    private fun hexToBytes(hex: String): ByteArray =
        hex.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
}
