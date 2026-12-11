package com.freebuff.audiolink.net

import android.os.SystemClock
import com.freebuff.audiolink.audio.AudioPlayer
import com.freebuff.audiolink.audio.OpusCodec
import com.freebuff.audiolink.audio.PcmRing
import io.github.jaredmdobson.concentus.OpusDecoder
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.SocketTimeoutException

/**
 * Phone B side. It sends HELLO with the code, waits for OK, then receives
 * Opus packets, decodes them, and plays the sound.
 */
class ClientLink(private val onStatus: (String) -> Unit) {

    private val ring = PcmRing(Protocol.SAMPLE_RATE * Protocol.CHANNELS * 10) // 10 seconds
    private val player = AudioPlayer(ring)

    private var socket: DatagramSocket? = null
    private var rxThread: Thread? = null
    private var decoder: OpusDecoder? = null

    @Volatile
    private var running = false

    @Volatile
    private var connected = false

    val isConnected: Boolean
        get() = connected

    fun setTargetMs(ms: Int) {
        player.setTargetMs(ms)
    }

    fun join(host: String, port: Int, code: String): Boolean {
        stop()
        val s = DatagramSocket()
        s.soTimeout = 1000
        socket = s

        val address: InetAddress = try {
            InetAddress.getByName(host)
        } catch (e: Exception) {
            onStatus("Bad host address.")
            s.close()
            socket = null
            return false
        }

        val hello = Protocol.hello(code)
        val reply = ByteArray(128)
        val deadline = SystemClock.uptimeMillis() + 6000
        var accepted = false

        while (SystemClock.uptimeMillis() < deadline) {
            try {
                s.send(DatagramPacket(hello, hello.size, address, port))
                val packet = DatagramPacket(reply, reply.size)
                s.receive(packet)
                val text = String(packet.data, 0, packet.length, Charsets.UTF_8).trim()
                if (text.startsWith("${Protocol.TEXT_PREFIX} OK")) {
                    accepted = true
                    break
                }
                if (text.startsWith("${Protocol.TEXT_PREFIX} DENY")) {
                    onStatus("The host rejected the code.")
                    s.close()
                    socket = null
                    return false
                }
            } catch (_: SocketTimeoutException) {
                // Try again until the deadline.
            } catch (e: Exception) {
                onStatus("Cannot reach the host: ${e.message}")
                s.close()
                socket = null
                return false
            }
        }

        if (!accepted) {
            s.close()
            socket = null
            return false
        }

        decoder = OpusCodec.newDecoder()
        ring.clear()
        running = true
        connected = true
        player.start()
        rxThread = Thread({ receiveLoop(s) }, "audio-rx").also { it.start() }
        return true
    }

    fun stop() {
        running = false
        connected = false
        try {
            socket?.close()
        } catch (_: Exception) {
        }
        rxThread?.join(800)
        rxThread = null
        socket = null
        player.stop()
        ring.clear()
        decoder = null
    }

    private fun receiveLoop(s: DatagramSocket) {
        val buffer = ByteArray(4096)
        val pcm = ShortArray(Protocol.FRAME_SHORTS)
        while (running) {
            try {
                val packet = DatagramPacket(buffer, buffer.size)
                s.receive(packet)
                if (packet.length < Protocol.HEADER_BYTES) continue

                if (buffer[0] == Protocol.MAGIC_AUDIO) {
                    val length = ((buffer[10].toInt() and 0xFF) shl 8) or (buffer[11].toInt() and 0xFF)
                    if (length <= 0 || packet.length < Protocol.HEADER_BYTES + length) continue
                    val dec = decoder ?: continue
                    val frames = dec.decode(
                        buffer,
                        Protocol.HEADER_BYTES,
                        length,
                        pcm,
                        0,
                        Protocol.FRAME_SAMPLES,
                        false
                    )
                    if (frames > 0) {
                        ring.write(pcm, 0, frames * Protocol.CHANNELS)
                    }
                } else {
                    val text = String(buffer, 0, packet.length, Charsets.UTF_8).trim()
                    if (text.startsWith("${Protocol.TEXT_PREFIX} BYE")) {
                        onStatus("The host stopped.")
                        break
                    }
                }
            } catch (_: SocketTimeoutException) {
                continue
            } catch (e: Exception) {
                if (running) onStatus("Connection lost: ${e.message}")
                break
            }
        }
        connected = false
    }
}
