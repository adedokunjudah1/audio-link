package com.freebuff.audiolink.audio

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.os.SystemClock
import com.freebuff.audiolink.net.Protocol

/**
 * Reads the audio track of a local MP3 or MP4 file and gives 20 ms stereo
 * frames at 48 kHz, in real time. The phone speaker stays silent for the host,
 * because this class only decodes the file and never plays it.
 */
class MediaAudioReader {

    interface Sink {
        fun onFrame(pcm: ShortArray, length: Int, mediaPosMs: Long)
        fun onFinished()
        fun onError(message: String)
    }

    @Volatile
    private var running = false
    private var thread: Thread? = null

    fun start(context: Context, uri: Uri, sink: Sink) {
        stop()
        running = true
        thread = Thread({ run(context.applicationContext, uri, sink) }, "audio-reader").also { it.start() }
    }

    fun stop() {
        running = false
        thread?.join(1000)
        thread = null
    }

    private fun run(context: Context, uri: Uri, sink: Sink) {
        var extractor: MediaExtractor? = null
        var codec: MediaCodec? = null
        try {
            val ex = MediaExtractor()
            extractor = ex
            ex.setDataSource(context, uri, null)

            var trackIndex = -1
            var format: MediaFormat? = null
            for (i in 0 until ex.trackCount) {
                val f = ex.getTrackFormat(i)
                val mime = f.getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("audio/")) {
                    trackIndex = i
                    format = f
                    break
                }
            }
            if (trackIndex < 0 || format == null) {
                sink.onError("This file has no audio track.")
                return
            }
            ex.selectTrack(trackIndex)

            val mime = format.getString(MediaFormat.KEY_MIME)!!
            val decoder = MediaCodec.createDecoderByType(mime)
            codec = decoder
            decoder.configure(format, null, null, 0)
            decoder.start()

            var inputRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var inputChannels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            var resampler: StereoResampler? = null

            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
            val frame = ShortArray(Protocol.FRAME_SHORTS)
            var fill = 0
            var framesSent = 0L
            var origin = 0L

            fun emitStereo(pcm: ShortArray, frames: Int) {
                var off = 0
                while (off < frames) {
                    val n = minOf(frames - off, Protocol.FRAME_SAMPLES - fill)
                    System.arraycopy(
                        pcm,
                        off * Protocol.CHANNELS,
                        frame,
                        fill * Protocol.CHANNELS,
                        n * Protocol.CHANNELS
                    )
                    fill += n
                    off += n
                    if (fill == Protocol.FRAME_SAMPLES) {
                        val pos = framesSent * 1000L / Protocol.SAMPLE_RATE
                        if (origin == 0L) origin = SystemClock.uptimeMillis() - pos
                        val target = origin + pos
                        val now = SystemClock.uptimeMillis()
                        if (target > now) SystemClock.sleep(minOf(target - now, 100))
                        sink.onFrame(frame.copyOf(), fill, pos)
                        framesSent += Protocol.FRAME_SAMPLES
                        fill = 0
                    }
                }
            }

            while (running && !outputDone) {
                if (!inputDone) {
                    val inIndex = decoder.dequeueInputBuffer(10_000)
                    if (inIndex >= 0) {
                        val inputBuffer = decoder.getInputBuffer(inIndex)!!
                        val size = ex.readSampleData(inputBuffer, 0)
                        if (size < 0) {
                            decoder.queueInputBuffer(inIndex, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            decoder.queueInputBuffer(inIndex, 0, size, ex.sampleTime, 0)
                            ex.advance()
                        }
                    }
                }

                val outIndex = decoder.dequeueOutputBuffer(info, 10_000)
                if (outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    val f = decoder.outputFormat
                    inputRate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    inputChannels = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    resampler = StereoResampler(inputRate)
                } else if (outIndex >= 0) {
                    val outputBuffer = decoder.getOutputBuffer(outIndex)!!
                    outputBuffer.position(info.offset)
                    outputBuffer.limit(info.offset + info.size)
                    val count = info.size / 2
                    val pcm = ShortArray(count)
                    outputBuffer.asShortBuffer().get(pcm)
                    decoder.releaseOutputBuffer(outIndex, false)

                    if (resampler == null) resampler = StereoResampler(inputRate)
                    val stereo = toStereo(pcm, count, inputChannels)
                    val frames = stereo.size / Protocol.CHANNELS
                    resampler.process(stereo, frames) { data, n -> emitStereo(data, n) }

                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
                }
            }
            sink.onFinished()
        } catch (e: Exception) {
            if (running) sink.onError("Cannot read this file: ${e.message}")
        } finally {
            running = false
            try {
                codec?.stop()
            } catch (_: Exception) {
            }
            try {
                codec?.release()
            } catch (_: Exception) {
            }
            try {
                extractor?.release()
            } catch (_: Exception) {
            }
        }
    }

    private fun toStereo(src: ShortArray, count: Int, channels: Int): ShortArray {
        if (channels == Protocol.CHANNELS) return src
        val frames = if (channels > 0) count / channels else 0
        val out = ShortArray(frames * Protocol.CHANNELS)
        if (channels == 1) {
            for (i in 0 until frames) {
                val v = src[i]
                out[i * 2] = v
                out[i * 2 + 1] = v
            }
        } else if (channels > 1) {
            for (i in 0 until frames) {
                out[i * 2] = src[i * channels]
                out[i * 2 + 1] = src[i * channels + 1]
            }
        }
        return out
    }
}

/**
 * Linear resampler from any rate to 48 kHz. Good enough for music and speech.
 */
internal class StereoResampler(private val inputRate: Int) {

    private var leftover = ShortArray(0)
    private var leftoverFrames = 0
    private var phase = 0.0

    fun process(input: ShortArray, frames: Int, emit: (ShortArray, Int) -> Unit) {
        if (frames <= 0) return
        if (inputRate == Protocol.SAMPLE_RATE) {
            emit(input, frames)
            return
        }

        val total = leftoverFrames + frames
        val merged = ShortArray(total * 2)
        System.arraycopy(leftover, 0, merged, 0, leftoverFrames * 2)
        System.arraycopy(input, 0, merged, leftoverFrames * 2, frames * 2)

        val step = inputRate.toDouble() / Protocol.SAMPLE_RATE
        val maxOut = (((total - phase) / step).toInt() + 2).coerceAtLeast(1)
        val out = ShortArray(maxOut * 2)
        var o = 0

        while (phase + 1.0 < total) {
            val i = phase.toInt()
            val f = phase - i
            val l = merged[i * 2] * (1.0 - f) + merged[(i + 1) * 2] * f
            val r = merged[i * 2 + 1] * (1.0 - f) + merged[(i + 1) * 2 + 1] * f
            out[o++] = l.toInt().toShort()
            out[o++] = r.toInt().toShort()
            phase += step
        }

        val consumed = phase.toInt()
        val remain = total - consumed
        val next = ShortArray(remain * 2)
        System.arraycopy(merged, consumed * 2, next, 0, remain * 2)
        leftover = next
        leftoverFrames = remain
        phase -= consumed

        if (o > 0) emit(out, o / 2)
    }
}
