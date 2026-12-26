@file:androidx.annotation.OptIn(UnstableApi::class)

package com.kolstr.m3iptv.data

import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import kotlin.math.roundToInt

data class VideoStreamInfo(
    val width: Int,
    val height: Int,
    val interlaced: Boolean,
    val fps: Int?,
) {
    val label: String
        get() {
            if (width <= 0 || height <= 0) return ""
            val base = "$height${if (interlaced) "i" else "p"}"
            return if (fps != null && fps > 0) "$base@${fps}fps" else base
        }
}

internal data class SpsInfo(
    val width: Int,
    val height: Int,
    val interlaced: Boolean,
    val frameRate: Double?,
)

/**
 * Builds the resolution/framerate label shown in the player overlay, e.g. `1080p@50fps`,
 * `720p@25fps` or `1080i@50fps`.
 *
 * Media3's TS extractor does not populate [Format.frameRate], so the H.264 SPS is parsed from
 * [Format.initializationData] for progressive/interlaced detection and VUI timing. For other
 * formats [Format.frameRate] is used as a fallback.
 */
fun videoStreamInfo(width: Int, height: Int, format: Format?): VideoStreamInfo? {
    val sps = if (format?.sampleMimeType == MimeTypes.VIDEO_H264) {
        format.initializationData.asSequence().mapNotNull(::parseH264Sps).firstOrNull()
    } else {
        null
    }
    val resolvedWidth = if (width > 0) width else sps?.width ?: 0
    val resolvedHeight = if (height > 0) height else sps?.height ?: 0
    if (resolvedWidth <= 0 || resolvedHeight <= 0) return null

    val interlaced = sps?.interlaced ?: false
    val frameRate = sps?.frameRate ?: format?.frameRate?.takeIf { it > 0f }?.toDouble()
    // Interlaced streams report their field rate (1080i50), progressive streams their frame rate.
    val displayFps = frameRate?.let { fps ->
        val effective = if (interlaced) fps * 2 else fps
        effective.takeIf { it > 0.0 }?.roundToInt()
    }
    return VideoStreamInfo(resolvedWidth, resolvedHeight, interlaced, displayFps)
}

private const val H264_SPS_NAL_TYPE = 7
private val HIGH_PROFILES = setOf(100, 110, 122, 244, 44, 83, 86, 118, 128, 138, 139, 134, 135)

internal fun parseH264Sps(data: ByteArray): SpsInfo? {
    val nal = extractH264SpsNal(data) ?: return null
    val rbsp = removeEmulationPrevention(nal, start = 1)
    if (rbsp.isEmpty()) return null
    return try {
        parseSpsRbsp(rbsp)
    } catch (_: Exception) {
        null
    }
}

private fun extractH264SpsNal(data: ByteArray): ByteArray? {
    if (data.isEmpty()) return null
    // Raw NAL unit without a start code.
    if ((data[0].toInt() and 0x1f) == H264_SPS_NAL_TYPE && data.size > 1) return data

    var i = 0
    while (i + 3 <= data.size) {
        val startLength = when {
            i + 4 <= data.size && data[i] == ZERO && data[i + 1] == ZERO && data[i + 2] == ZERO && data[i + 3] == ONE -> 4
            data[i] == ZERO && data[i + 1] == ZERO && data[i + 2] == ONE -> 3
            else -> 0
        }
        if (startLength == 0) {
            i++
            continue
        }
        val nalStart = i + startLength
        if (nalStart < data.size && (data[nalStart].toInt() and 0x1f) == H264_SPS_NAL_TYPE) {
            var end = nalStart + 1
            while (end + 2 < data.size) {
                if (data[end] == ZERO && data[end + 1] == ZERO && data[end + 2] == ONE) break
                end++
            }
            if (end + 2 >= data.size) end = data.size
            return data.copyOfRange(nalStart, end)
        }
        i = nalStart
    }
    return null
}

private const val ZERO: Byte = 0
private const val ONE: Byte = 1

private fun removeEmulationPrevention(nal: ByteArray, start: Int): ByteArray {
    val out = ArrayList<Byte>(nal.size)
    var zeros = 0
    for (index in start until nal.size) {
        val value = nal[index].toInt() and 0xff
        if (zeros >= 2 && value == 0x03) {
            zeros = 0
            continue
        }
        out.add(value.toByte())
        zeros = if (value == 0) zeros + 1 else 0
    }
    return out.toByteArray()
}

private fun parseSpsRbsp(rbsp: ByteArray): SpsInfo {
    val reader = BitReader(rbsp)
    val profileIdc = reader.bits(8).toInt()
    reader.bits(8) // constraint flags
    reader.bits(8) // level_idc
    reader.ue() // seq_parameter_set_id

    var chromaFormatIdc = 1
    if (profileIdc in HIGH_PROFILES) {
        chromaFormatIdc = reader.ue()
        if (chromaFormatIdc == 3) reader.bit() // separate_colour_plane_flag
        reader.ue() // bit_depth_luma_minus8
        reader.ue() // bit_depth_chroma_minus8
        reader.bit() // qpprime_y_zero_transform_bypass_flag
        if (reader.bit() == 1) skipScalingLists(reader, chromaFormatIdc)
    }

    reader.ue() // log2_max_frame_num_minus4
    when (reader.ue()) {
        0 -> reader.ue() // log2_max_pic_order_cnt_lsb_minus4
        1 -> {
            reader.bit() // delta_pic_order_always_zero_flag
            reader.se() // offset_for_non_ref_pic
            reader.se() // offset_for_top_to_bottom_field
            repeat(reader.ue()) { reader.se() }
        }
    }
    reader.ue() // max_num_ref_frames
    reader.bit() // gaps_in_frame_num_value_allowed_flag

    val widthMbs = reader.ue() + 1
    val heightMapUnits = reader.ue() + 1
    val frameMbsOnly = reader.bit() == 1
    if (!frameMbsOnly) reader.bit() // mb_adaptive_frame_field_flag
    reader.bit() // direct_8x8_inference_flag

    var cropLeft = 0
    var cropRight = 0
    var cropTop = 0
    var cropBottom = 0
    if (reader.bit() == 1) {
        cropLeft = reader.ue()
        cropRight = reader.ue()
        cropTop = reader.ue()
        cropBottom = reader.ue()
    }

    val cropUnitX = when (chromaFormatIdc) {
        0 -> 1
        2 -> 2
        3 -> 1
        else -> 2
    }
    val cropUnitY = when (chromaFormatIdc) {
        0 -> 2 - (if (frameMbsOnly) 1 else 0)
        2 -> 1 * (2 - (if (frameMbsOnly) 1 else 0))
        else -> 2 * (2 - (if (frameMbsOnly) 1 else 0))
    }
    val frameHeightInMbs = (2 - (if (frameMbsOnly) 1 else 0)) * heightMapUnits
    val width = widthMbs * 16 - cropUnitX * (cropLeft + cropRight)
    val height = frameHeightInMbs * 16 - cropUnitY * (cropTop + cropBottom)

    var frameRate: Double? = null
    if (reader.bit() == 1) { // vui_parameters_present_flag
        if (reader.bit() == 1) { // aspect_ratio_info_present_flag
            val aspectRatioIdc = reader.bits(8).toInt()
            if (aspectRatioIdc == 255) {
                reader.bits(16) // sar_width
                reader.bits(16) // sar_height
            }
        }
        if (reader.bit() == 1) reader.bit() // overscan_info_present_flag, overscan_appropriate_flag
        if (reader.bit() == 1) { // video_signal_type_present_flag
            reader.bits(3) // video_format
            reader.bit() // video_full_range_flag
            if (reader.bit() == 1) { // colour_description_present_flag
                reader.bits(8) // colour_primaries
                reader.bits(8) // transfer_characteristics
                reader.bits(8) // matrix_coefficients
            }
        }
        if (reader.bit() == 1) { // chroma_loc_info_present_flag
            reader.ue()
            reader.ue()
        }
        if (reader.bit() == 1) { // timing_info_present_flag
            val numUnitsInTick = reader.bits(32)
            val timeScale = reader.bits(32)
            reader.bit() // fixed_frame_rate_flag
            if (numUnitsInTick > 0 && timeScale > 0) {
                frameRate = timeScale.toDouble() / (2.0 * numUnitsInTick)
            }
        }
    }

    return SpsInfo(
        width = width,
        height = height,
        interlaced = !frameMbsOnly,
        frameRate = frameRate,
    )
}

private fun skipScalingLists(reader: BitReader, chromaFormatIdc: Int) {
    val count = if (chromaFormatIdc == 3) 12 else 8
    for (listIndex in 0 until count) {
        if (reader.bit() == 1) {
            val size = if (listIndex < 6) 16 else 64
            var lastScale = 8
            var nextScale = 8
            for (j in 0 until size) {
                if (nextScale != 0) {
                    val deltaScale = reader.se()
                    nextScale = (lastScale + deltaScale + 256) % 256
                }
                lastScale = if (nextScale == 0) lastScale else nextScale
            }
        }
    }
}

private class BitReader(private val data: ByteArray) {
    private var bitIndex = 0
    private val bitCount = data.size * 8

    fun bit(): Int {
        require(bitIndex < bitCount) { "SPS truncated" }
        val value = (data[bitIndex shr 3].toInt() shr (7 - (bitIndex and 7))) and 1
        bitIndex++
        return value
    }

    fun bits(count: Int): Long {
        var value = 0L
        repeat(count) { value = (value shl 1) or bit().toLong() }
        return value
    }

    fun ue(): Int {
        var leadingZeros = 0
        while (bit() == 0) {
            leadingZeros++
            require(leadingZeros <= 31) { "SPS invalid exp-golomb" }
        }
        if (leadingZeros == 0) return 0
        val suffix = bits(leadingZeros).toInt()
        return ((1 shl leadingZeros) - 1) + suffix
    }

    fun se(): Int {
        val value = ue()
        return if (value and 1 == 1) (value + 1) / 2 else -(value / 2)
    }
}
