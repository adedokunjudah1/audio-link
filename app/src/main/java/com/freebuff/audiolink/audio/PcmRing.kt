package com.freebuff.audiolink.audio

/**
 * A simple ring buffer of 16-bit stereo samples.
 * The network thread writes. The audio track thread reads.
 */
class PcmRing(capacityShorts: Int) {

    private val buffer = ShortArray(capacityShorts)
    private var readPos = 0
    private var writePos = 0
    private var count = 0

    private fun freeLocked(): Int = buffer.size - count

    private fun skipLocked(n: Int) {
        val step = n.coerceAtMost(count)
        readPos = (readPos + step) % buffer.size
        count -= step
    }

    @Synchronized
    fun write(src: ShortArray, offset: Int, length: Int) {
        if (length <= 0) return
        if (length >= buffer.size) {
            // Keep only the newest part.
            val start = offset + (length - buffer.size)
            System.arraycopy(src, start, buffer, 0, buffer.size)
            readPos = 0
            writePos = 0
            count = buffer.size
            return
        }
        val free = freeLocked()
        if (length > free) skipLocked(length - free)

        val first = length.coerceAtMost(buffer.size - writePos)
        System.arraycopy(src, offset, buffer, writePos, first)
        if (first < length) {
            System.arraycopy(src, offset + first, buffer, 0, length - first)
        }
        writePos = (writePos + length) % buffer.size
        count += length
    }

    @Synchronized
    fun read(dst: ShortArray, maxLength: Int): Int {
        val n = maxLength.coerceAtMost(count)
        if (n <= 0) return 0
        val first = n.coerceAtMost(buffer.size - readPos)
        System.arraycopy(buffer, readPos, dst, 0, first)
        if (first < n) {
            System.arraycopy(buffer, 0, dst, first, n - first)
        }
        readPos = (readPos + n) % buffer.size
        count -= n
        return n
    }

    @Synchronized
    fun available(): Int = count

    @Synchronized
    fun skip(n: Int) {
        skipLocked(n)
    }

    @Synchronized
    fun clear() {
        readPos = 0
        writePos = 0
        count = 0
    }
}
