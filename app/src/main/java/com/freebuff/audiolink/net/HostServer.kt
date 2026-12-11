package com.freebuff.audiolink.net

import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.SocketAddress
import java.net.SocketTimeoutException

/**
 * Host side UDP server.
 * It listens for the HELLO packet of phone B, checks the 4-digit code, and
 * sends Opus packets to the address of that phone.
 */
class HostServer {

    private var socket: DatagramSocket? = null
    private var thread: Thread? = null
    private var sequence = 0

    @Volatile
    private var running = false

    @Volatile
    private var clientAddress: InetAddress? = null

    @Volatile
    private var clientPort = 0

    @Volatile
    private var code = ""

    var onEvent: ((String) -> Unit)? = null

    val isRunning: Boolean
        get() = running

    val hasClient: Boolean
        get() = clientAddress != null

    fun start(port: Int, pairingCode: String): Boolean {
        stop()
        code = pairingCode
        return try {
            val s = DatagramSocket(null)
            s.reuseAddress = true
            s.bind(InetSocketAddress(port))
            s.soTimeout = 1000
            socket = s
            running = true
            thread = Thread({ receiveLoop(s) }, "audio-host").also { it.start() }
            true
        } catch (e: Exception) {
            onEvent?.invoke("Cannot open UDP port $port: ${e.message}")
            false
        }
    }

    fun stop() {
        running = false
        try {
            socket?.close()
        } catch (_: Exception) {
        }
        socket = null
        thread?.join(800)
        thread = null
        clientAddress = null
        clientPort = 0
    }

    private fun receiveLoop(s: DatagramSocket) {
        val buffer = ByteArray(512)
        while (running) {
            try {
                val packet = DatagramPacket(buffer, buffer.size)
                s.receive(packet)
                val text = String(packet.data, 0, packet.length, Charsets.UTF_8).trim()
                if (text.startsWith("${Protocol.TEXT_PREFIX} HELLO")) {
                    val given = text.split(" ").getOrNull(2) ?: ""
                    if (given == code) {
                        clientAddress = packet.address
                        clientPort = packet.port
                        sendBytes(s, Protocol.ok(), packet.address, packet.port)
                        onEvent?.invoke("Phone B joined from ${packet.address.hostAddress}.")
                    } else {
                        sendBytes(s, Protocol.deny(), packet.address, packet.port)
                    }
                }
            } catch (_: SocketTimeoutException) {
            } catch (_: Exception) {
                if (!running) break
            }
        }
    }

    private fun sendBytes(s: DatagramSocket, data: ByteArray, address: InetAddress, port: Int) {
        try {
            synchronized(this) {
                s.send(DatagramPacket(data, data.size, address, port))
            }
        } catch (_: Exception) {
        }
    }

    fun sendAudio(payload: ByteArray, length: Int, mediaPosMs: Long) {
        val address = clientAddress ?: return
        val port = clientPort
        val s = socket ?: return
        if (length <= 0) return

        val packet = ByteArray(Protocol.HEADER_BYTES + length)
        packet[0] = Protocol.MAGIC_AUDIO
        packet[1] = 1
        Protocol.putInt(packet, 2, sequence++)
        Protocol.putInt(packet, 6, mediaPosMs.toInt())
        packet[10] = ((length shr 8) and 0xFF).toByte()
        packet[11] = (length and 0xFF).toByte()
        System.arraycopy(payload, 0, packet, Protocol.HEADER_BYTES, length)

        sendBytes(s, packet, address, port)
    }

    @Suppress("unused")
    private fun remote(): SocketAddress? {
        val a = clientAddress ?: return null
        return InetSocketAddress(a, clientPort)
    }
}
