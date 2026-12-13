package com.ntscrt.android.pipeline

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.net.Uri
import android.os.Build
import java.io.File
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

data class VideoInfo(
    val durationMs: Long,
    val width: Int,
    val height: Int,
    val rotation: Int,
    val frameRate: Float,
)

object VideoProcessor {

    fun readInfo(resolver: ContentResolver, uri: Uri): VideoInfo? {
        val mmr = MediaMetadataRetriever()
        val pfd = try { resolver.openFileDescriptor(uri, "r") } catch (_: Throwable) { null } ?: return null
        return try {
            mmr.setDataSource(pfd.fileDescriptor)
            val durationMs = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            val w = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
            val h = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
            val rot = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
            val fps = if (Build.VERSION.SDK_INT >= 23) {
                mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_CAPTURE_FRAMERATE)?.toFloatOrNull()
                    ?: mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_FRAME_COUNT)?.toLongOrNull()?.let { count ->
                        if (durationMs > 0) (count * 1000f / durationMs) else null
                    } ?: 30f
            } else 30f
            if (w <= 0 || h <= 0) return null
            VideoInfo(durationMs = durationMs, width = w, height = h, rotation = rot, frameRate = fps.coerceIn(5f, 60f))
        } catch (_: Throwable) {
            null
        } finally {
            try { mmr.release() } catch (_: Throwable) {}
            try { pfd.close() } catch (_: Throwable) {}
        }
    }

    fun readInfo(resolver: ContentResolver, uri: Uri): VideoInfo? {
        val mmr = MediaMetadataRetriever()
        val pfd = try { resolver.openFileDescriptor(uri, "r") } catch (_: Throwable) { null } ?: return null
        return try {
            mmr.setDataSource(pfd.fileDescriptor)
            val durationMs = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            val w = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
            val h = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
            val rot = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
            val fps = if (Build.VERSION.SDK_INT >= 23) {
                mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_CAPTURE_FRAMERATE)?.toFloatOrNull()
                    ?: mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_FRAME_COUNT)?.toLongOrNull()?.let { count ->
                        if (durationMs > 0) (count * 1000f / durationMs) else null
                    } ?: 30f
            } else 30f
            if (w <= 0 || h <= 0) return null
            VideoInfo(durationMs = durationMs, width = w, height = h, rotation = rot, frameRate = fps.coerceIn(5f, 60f))
        } catch (_: Throwable) {
            null
        } finally {
            try { mmr.release() } catch (_: Throwable) {}
            try { pfd.close() } catch (_: Throwable) {}
        }
    }

    /**
     * Export processed video to [outputFile] (MP4/H264). Calls [onProgress] with 0..1.
     * Returns null on success or an error message.
     */
    fun exportVideo(
        resolver: ContentResolver,
        inputUri: Uri,
        outputFile: File,
        settings: AppSettings,
        fps: Float = 24f,
        maxSide: Int = 960,
        onProgress: (Float) -> Unit = {},
    ): String? {
        val info = readInfo(resolver, inputUri) ?: return "Couldn't read video"
        val durationMs = info.durationMs.coerceAtLeast(1L)
        val outFps = fps.coerceIn(10f, 30f)
        val frameIntervalUs = (1_000_000f / outFps).toLong()
        val totalFrames = max(1, (durationMs * outFps / 1000f).roundToInt())

        val mmr = MediaMetadataRetriever()
        val pfd = try { resolver.openFileDescriptor(inputUri, "r") } catch (_: Throwable) { null } ?: return "Couldn't open video"
        var encoder: MediaCodec? = null
        var muxer: MediaMuxer? = null
        var muxerStarted = false
        var trackIndex = -1

        try {
            mmr.setDataSource(pfd.fileDescriptor)

            // Determine output size from the first frame after pipeline scaling rules.
            val first = mmr.getFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                ?: return "Couldn't decode video frame"
            val rotatedFirst = rotateIfNeeded(first, info.rotation)
            val processedFirst = ImagePipeline.process(rotatedFirst, settings, 0, maxSide)
            val outW = even(processedFirst.width.coerceIn(64, 1920))
            val outH = even(processedFirst.height.coerceIn(64, 1920))

            val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, outW, outH).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
                setInteger(MediaFormat.KEY_BIT_RATE, calcBitrate(outW, outH, outFps))
                setInteger(MediaFormat.KEY_FRAME_RATE, outFps.roundToInt().coerceAtLeast(10))
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            }

            encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
            encoder.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            encoder.start()

            if (outputFile.exists()) outputFile.delete()
            muxer = MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)

            val bufferInfo = MediaCodec.BufferInfo()

            for (i in 0 until totalFrames) {
                val timeUs = i * frameIntervalUs
                val srcFrame = mmr.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST)
                    ?: mmr.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    ?: rotatedFirst
                val rotated = rotateIfNeeded(srcFrame, info.rotation)
                val processed = ImagePipeline.process(rotated, settings, i, maxSide)
                val frameBitmap = scaleTo(processed, outW, outH)

                // Feed encoder input buffer (YUV420 flexible).
                val inIndex = encoder.dequeueInputBuffer(10_000)
                if (inIndex >= 0) {
                    val inputImage = encoder.getInputImage(inIndex)
                    if (inputImage != null) {
                        fillYuv420(inputImage, frameBitmap)
                    } else {
                        val buf = encoder.getInputBuffer(inIndex)
                        if (buf != null) {
                            buf.clear()
                            buf.put(bitmapToNv12(frameBitmap, outW, outH))
                        }
                    }
                    encoder.queueInputBuffer(inIndex, 0, yuvSize(outW, outH), timeUs, 0)
                }

                val drained = drain(encoder, muxer, bufferInfo, muxerStarted, trackIndex)
                muxerStarted = drained.first; trackIndex = drained.second

                onProgress((i + 1).toFloat() / totalFrames)
            }

            // Signal end of stream.
            val inIndex = encoder.dequeueInputBuffer(10_000)
            if (inIndex >= 0) {
                encoder.queueInputBuffer(inIndex, 0, 0, totalFrames * frameIntervalUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
            }
            drain(encoder, muxer, bufferInfo, muxerStarted, trackIndex, endOfStream = true)

            muxer.stop()
            muxerStarted = false
            return null
        } catch (t: Throwable) {
            return t.message ?: "Video export failed"
        } finally {
            try { if (muxerStarted) muxer?.stop() } catch (_: Throwable) {}
            try { muxer?.release() } catch (_: Throwable) {}
            try { encoder?.stop() } catch (_: Throwable) {}
            try { encoder?.release() } catch (_: Throwable) {}
            try { mmr.release() } catch (_: Throwable) {}
            try { pfd.close() } catch (_: Throwable) {}
        }
    }

    private fun scaleTo(src: Bitmap, outW: Int, outH: Int): Bitmap {
        if (src.width == outW && src.height == outH) return src
        val out = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawColor(android.graphics.Color.BLACK)
        val scale = min(outW.toFloat() / src.width, outH.toFloat() / src.height)
        val dw = src.width * scale
        val dh = src.height * scale
        val left = (outW - dw) / 2f
        val top = (outH - dh) / 2f
        canvas.drawBitmap(src, null, android.graphics.RectF(left, top, left + dw, top + dh), Paint(Paint.FILTER_BITMAP_FLAG))
        return out
    }

    private fun yuvSize(w: Int, h: Int): Int = w * h * 3 / 2

    private fun bitmapToNv12(src: Bitmap, w: Int, h: Int): ByteArray {
        val argb = IntArray(w * h)
        src.getPixels(argb, 0, w, 0, 0, w, h)
        val out = ByteArray(yuvSize(w, h))
        var yIndex = 0
        var uvIndex = w * h
        var i = 0
        for (y in 0 until h) {
            for (x in 0 until w) {
                val c = argb[i++]
                val r = (c shr 16) and 0xFF
                val g = (c shr 8) and 0xFF
                val b = c and 0xFF
                val yv = ((66 * r + 129 * g + 25 * b + 128) shr 8) + 16
                out[yIndex++] = yv.coerceIn(0, 255).toByte()
                if ((y % 2 == 0) && (x % 2 == 0)) {
                    val u = ((-38 * r - 74 * g + 112 * b + 128) shr 8) + 128
                    val v = ((112 * r - 94 * g - 18 * b + 128) shr 8) + 128
                    out[uvIndex++] = u.coerceIn(0, 255).toByte()
                    out[uvIndex++] = v.coerceIn(0, 255).toByte()
                }
            }
        }
        return out
    }

    private fun fillYuv420(image: android.media.Image, bitmap: Bitmap) {
        val w = image.width
        val h = image.height
        val argb = IntArray(w * h)
        val scaled = if (bitmap.width == w && bitmap.height == h) bitmap else scaleTo(bitmap, w, h)
        scaled.getPixels(argb, 0, w, 0, 0, w, h)

        val yPlane = image.planes[0]
        val uPlane = image.planes[1]
        val vPlane = image.planes[2]
        val yBuf = yPlane.buffer
        val uBuf = uPlane.buffer
        val vBuf = vPlane.buffer
        val yRowStride = yPlane.rowStride
        val yPixelStride = yPlane.pixelStride
        val uRowStride = uPlane.rowStride
        val uPixelStride = uPlane.pixelStride
        val vRowStride = vPlane.rowStride
        val vPixelStride = vPlane.pixelStride

        var i = 0
        for (y in 0 until h) {
            val yRow = yRowStride * y
            val uvRow = (y / 2) * uRowStride
            val vvRow = (y / 2) * vRowStride
            for (x in 0 until w) {
                val c = argb[i++]
                val r = (c shr 16) and 0xFF
                val g = (c shr 8) and 0xFF
                val b = c and 0xFF
                val yv = ((66 * r + 129 * g + 25 * b + 128) shr 8) + 16
                yBuf.put(yRow + x * yPixelStride, yv.coerceIn(0, 255).toByte())
                if ((y % 2 == 0) && (x % 2 == 0)) {
                    val u = ((-38 * r - 74 * g + 112 * b + 128) shr 8) + 128
                    val v = ((112 * r - 94 * g - 18 * b + 128) shr 8) + 128
                    uBuf.put(uvRow + (x / 2) * uPixelStride, u.coerceIn(0, 255).toByte())
                    vBuf.put(vvRow + (x / 2) * vPixelStride, v.coerceIn(0, 255).toByte())
                }
            }
        }
    }

    private fun drain(
        encoder: MediaCodec,
        muxer: MediaMuxer,
        bufferInfo: MediaCodec.BufferInfo,
        started: Boolean,
        track: Int,
        endOfStream: Boolean = false,
    ): Pair<Boolean, Int> {
        var muxerStarted = started
        var trackIndex = track
        val timeoutUs = if (endOfStream) 10_000L else 0L
        while (true) {
            val outIndex = encoder.dequeueOutputBuffer(bufferInfo, timeoutUs)
            when {
                outIndex == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                    if (!endOfStream) return muxerStarted to trackIndex
                }
                outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    if (!muxerStarted) {
                        trackIndex = muxer.addTrack(encoder.outputFormat)
                        muxer.start()
                        muxerStarted = true
                    }
                }
                outIndex >= 0 -> {
                    val encoded = encoder.getOutputBuffer(outIndex) ?: continue
                    if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0) {
                        bufferInfo.size = 0
                    }
                    if (bufferInfo.size != 0 && muxerStarted) {
                        encoded.position(bufferInfo.offset)
                        encoded.limit(bufferInfo.offset + bufferInfo.size)
                        muxer.writeSampleData(trackIndex, encoded, bufferInfo)
                    }
                    encoder.releaseOutputBuffer(outIndex, false)
                    if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                        return muxerStarted to trackIndex
                    }
                }
            }
            if (!endOfStream && outIndex == MediaCodec.INFO_TRY_AGAIN_LATER) break
        }
        return muxerStarted to trackIndex
    }

    fun rotateIfNeeded(src: Bitmap, rotation: Int): Bitmap {
        if (rotation == 0) return src
        return try {
            val m = android.graphics.Matrix().apply { postRotate(rotation.toFloat()) }
            Bitmap.createBitmap(src, 0, 0, src.width, src.height, m, true)
        } catch (_: Throwable) { src }
    }

    private fun even(v: Int): Int = if (v % 2 == 0) v else v - 1

    private fun calcBitrate(w: Int, h: Int, fps: Float): Int {
        val bpp = 0.12f
        return max(1_500_000, (w * h * fps * bpp).toInt())
    }
}
