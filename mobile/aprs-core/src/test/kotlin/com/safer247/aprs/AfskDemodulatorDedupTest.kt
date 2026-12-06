package com.safer247.aprs

import com.safer247.aprs.afsk.AfskConfig
import com.safer247.aprs.afsk.AfskDemodulator
import com.safer247.aprs.afsk.AfskModulator
import com.safer247.aprs.model.AprsPacket
import com.safer247.aprs.protocol.Payload
import org.junit.Assert.assertEquals
import org.junit.Test

class AfskDemodulatorDedupTest {

    @Test
    fun identicalRetransmittedPacketsAreBothDecoded() {
        val aprsTx = AprsTx()
        val aprsRx = AprsRx()
        val modulator = AfskModulator(
            sampleRate = AfskConfig.SAMPLE_RATE_HZ,
            txDelayUnits = 20,
            txTailUnits = 5
        )

        // No-GPS fallback produces byte-identical AX.25 frames across retransmissions
        val encoded = aprsTx.encodePacket(
            payload = Payload.QuickMessage(sender = "Alpha", message = "Repeat check"),
            location = null
        )
        val packetAudio = modulator.modulateToPcm16(encoded)
        val silenceGap = ShortArray(AfskConfig.SAMPLE_RATE_HZ / 2) // 500 ms silence

        val decoded = mutableListOf<AprsPacket>()
        val demodulator = AfskDemodulator(sampleRate = AfskConfig.SAMPLE_RATE_HZ) { ax25 ->
            aprsRx.decodeAx25(ax25)?.let { decoded.add(it) }
        }

        // Feed in 40 ms chunks just like AfskAudioReceiver
        val chunkSize = (AfskConfig.SAMPLE_RATE_HZ * 40) / 1000
        fun feedChunked(samples: ShortArray) {
            var offset = 0
            while (offset < samples.size) {
                val count = minOf(chunkSize, samples.size - offset)
                val slice = samples.copyOfRange(offset, offset + count)
                demodulator.feedPcm16(slice, count)
                offset += count
            }
        }

        feedChunked(packetAudio)
        feedChunked(silenceGap)
        feedChunked(packetAudio)
        feedChunked(silenceGap)

        assertEquals("Expected both identical transmissions to decode once each", 2, decoded.size)
        decoded.forEach { pkt ->
            val safer = pkt as AprsPacket.Safer247
            val qm = safer.payload as Payload.QuickMessage
            assertEquals("Alpha", qm.sender)
            assertEquals("Repeat check", qm.message)
        }
    }
}
