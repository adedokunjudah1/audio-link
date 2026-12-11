package com.freebuff.audiolink.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.SystemClock
import com.freebuff.audiolink.net.Protocol

/**
 * Plays the PCM that the network thread writes into the ring buffer.
 * targetMs is the buffer depth. Phone B keeps this many milliseconds of
 * sound ready before it starts to play, and drops extra sound later.
 */
class AudioPlayer(private val ring: PcmRing) {

    @Volatile
    private var running = false

    @Volatile
    private var targetMs = 150

    private var thread: Thread? = null
    private var track: AudioTrack? = null

    fun setTargetMs(ms: Int) {
        targetMs = ms.coerceIn(20, 2000)
    }

    fun start() {
        if (running) return
        running = true
        thread = Thread({ loop() }, "audio-out").also { it.start() }
    }

    fun stop() {
        running = false
        thread?.join(1500)
        thread = null
        val t = track
        track = null
        if (t != null) {
            try {
                t.pause()
                t.flush()
                t.stop()
            } catch (_: Exception) {
            }
            t.release()
        }
    }

    private fun loop() {
        val minBytes = AudioTrack.getMinBufferSize(
            Protocol.SAMPLE_RATE,
            AudioFormat.CHANNEL_OUT_STEREO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        val bufferBytes = maxOf(minBytes * 2, Protocol.SAMPLE_RATE * Protocol.CHANNELS * 2 * 120 / 1000)

        val t = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(Protocol.SAMPLE_RATE)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                    .build()
            )
            .setBufferSizeInBytes(bufferBytes)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()

        if (t.state != AudioTrack.STATE_INITIALIZED) {
            t.release()
            return
        }
        track = t
        t.play()

        // Prebuffer: wait for the target depth before the first sound.
        while (running) {
            val targetShorts = targetMs * 48 * Protocol.CHANNELS
            if (ring.available() >= targetShorts) break
            SystemClock.sleep(5)
        }

        val chunk = ShortArray(Protocol.FRAME_SHORTS)
        while (running) {
            val targetShorts = targetMs * 48 * Protocol.CHANNELS
            val avail = ring.available()
            val maxExtra = Protocol.SAMPLE_RATE * Protocol.CHANNELS / 2   // 500 ms
            if (avail > targetShorts + maxExtra) {
                ring.skip(avail - targetShorts)
            }

            val got = ring.read(chunk, chunk.size)
            if (got < chunk.size) {
                java.util.Arrays.fill(chunk, got, chunk.size, 0.toShort())
            }
            try {
                t.write(chunk, 0, chunk.size)
            } catch (_: Exception) {
                break
            }
        }
    }
}
