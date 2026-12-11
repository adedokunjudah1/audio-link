package com.freebuff.audiolink.audio

import com.freebuff.audiolink.net.Protocol
import io.github.jaredmdobson.concentus.OpusApplication
import io.github.jaredmdobson.concentus.OpusDecoder
import io.github.jaredmdobson.concentus.OpusEncoder
import io.github.jaredmdobson.concentus.OpusSignal

/**
 * Opus settings for the link.
 * 48 kHz, stereo, 20 ms frames, 96 kbit/s variable bitrate.
 */
object OpusCodec {

    fun newEncoder(): OpusEncoder {
        val encoder = OpusEncoder(Protocol.SAMPLE_RATE, Protocol.CHANNELS, OpusApplication.OPUS_APPLICATION_AUDIO)
        encoder.setBitrate(96_000)
        encoder.setComplexity(4)
        encoder.setUseVBR(true)
        encoder.setSignalType(OpusSignal.OPUS_SIGNAL_MUSIC)
        return encoder
    }

    fun newDecoder(): OpusDecoder {
        return OpusDecoder(Protocol.SAMPLE_RATE, Protocol.CHANNELS)
    }
}
