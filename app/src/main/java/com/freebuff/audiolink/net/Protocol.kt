package com.freebuff.audiolink.net

/**
 * Shared constants and small helpers for the audio link protocol.
 *
 * UDP port is fixed. The host listens on it. Phone B sends a HELLO packet
 * with the 4-digit code. When the code is correct, the host sends OK and
 * starts to stream Opus packets to the address of phone B.
 */
object Protocol {

    const val PORT = 48765

    const val SAMPLE_RATE = 48000
    const val CHANNELS = 2
    const val FRAME_MS = 20
    const val FRAME_SAMPLES = SAMPLE_RATE * FRAME_MS / 1000      // 960 frames per channel
    const val FRAME_SHORTS = FRAME_SAMPLES * CHANNELS            // 1920 shorts

    const val HEADER_BYTES = 12
    const val MAGIC_AUDIO: Byte = 0xA1.toByte()

    const val TEXT_PREFIX = "ALINK1"

    fun hello(code: String): ByteArray = "$TEXT_PREFIX HELLO $code".toByteArray(Charsets.UTF_8)
    fun ok(): ByteArray = "$TEXT_PREFIX OK".toByteArray(Charsets.UTF_8)
    fun deny(): ByteArray = "$TEXT_PREFIX DENY".toByteArray(Charsets.UTF_8)
    fun bye(): ByteArray = "$TEXT_PREFIX BYE".toByteArray(Charsets.UTF_8)

    fun putInt(bytes: ByteArray, offset: Int, value: Int) {
        bytes[offset] = (value ushr 24).toByte()
        bytes[offset + 1] = (value ushr 16).toByte()
        bytes[offset + 2] = (value ushr 8).toByte()
        bytes[offset + 3] = value.toByte()
    }

    fun getInt(bytes: ByteArray, offset: Int): Int {
        return ((bytes[offset].toInt() and 0xFF) shl 24) or
            ((bytes[offset + 1].toInt() and 0xFF) shl 16) or
            ((bytes[offset + 2].toInt() and 0xFF) shl 8) or
            (bytes[offset + 3].toInt() and 0xFF)
    }
}
