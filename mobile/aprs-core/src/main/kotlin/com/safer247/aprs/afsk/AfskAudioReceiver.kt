package com.safer247.aprs.afsk

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.util.Log
import com.safer247.aprs.AprsRx
import com.safer247.aprs.model.AprsPacket
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.time.Instant
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Operational state of [AfskAudioReceiver].
 */
sealed interface RxState {
    data object Idle : RxState
    data object Listening : RxState
    data object MutedForTx : RxState
    data class Error(val message: String) : RxState
}

/**
 * A decoded APRS packet captured from live audio along with its raw AX.25 frame bytes and timestamp.
 */
data class ReceivedAprsPacket(
    val packet: AprsPacket,
    val rawAx25: ByteArray,
    val receivedAt: Instant = Instant.now()
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ReceivedAprsPacket) return false
        return packet == other.packet &&
            rawAx25.contentEquals(other.rawAx25) &&
            receivedAt == other.receivedAt
    }

    override fun hashCode(): Int {
        var result = packet.hashCode()
        result = 31 * result + rawAx25.contentHashCode()
        result = 31 * result + receivedAt.hashCode()
        return result
    }
}

/**
 * Continuous coroutine-based Android [AudioRecord] Bell 202 AFSK-1200 receiver.
 *
 * - Captures 48,000 Hz mono `ENCODING_PCM_16BIT` audio in ~40 ms chunks
 * - Uses [MediaRecorder.AudioSource.UNPROCESSED] (avoids AGC/noise-suppression distortion) with
 *   automatic fallback to [MediaRecorder.AudioSource.MIC]
 * - Feeds incoming samples into [AfskDemodulator] (`javAX25` 0 dB + 6 dB) -> [AprsRx.decodeAx25]
 * - Emits all valid decoded [AprsPacket] instances on [packets]
 * - Supports half-duplex muting via [mutedForTx] (continues draining [AudioRecord] while muted so
 *   no stale local TX audio leaks into the demodulator upon unmuting)
 * - Optional [onPcmChunk] fan-out hook for sharing the single [AudioRecord] stream with future
 *   SSTV (`robot36`) decoding
 * - Automatically retries with capped backoff on transient [AudioRecord] errors
 */
class AfskAudioReceiver(
    val sampleRate: Int = AfskConfig.SAMPLE_RATE_HZ,
    private val aprsRx: AprsRx = AprsRx(),
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val chunkDurationMs: Int = DEFAULT_CHUNK_DURATION_MS,
    private val onPcmChunk: ((ShortArray, Int) -> Unit)? = null
) {
    companion object {
        private const val TAG = "AfskRx"
        const val DEFAULT_CHUNK_DURATION_MS: Int = 40
        private const val BUSY_DEBOUNCE_CHUNKS: Int = 4 // ~160 ms sustained DCD to ignore ambient noise spikes
        private const val INITIAL_RETRY_DELAY_MS: Long = 1_000L
        private const val MAX_RETRY_DELAY_MS: Long = 5_000L
    }

    private val running = AtomicBoolean(false)
    private val muted = AtomicBoolean(false)
    private val lifecycleLock = Any()

    @Volatile
    private var activeJob: Job? = null

    private val _state = MutableStateFlow<RxState>(RxState.Idle)
    val state: StateFlow<RxState> = _state.asStateFlow()

    private val _isChannelBusy = MutableStateFlow(false)
    val isChannelBusy: StateFlow<Boolean> = _isChannelBusy.asStateFlow()

    private val _packets = MutableSharedFlow<ReceivedAprsPacket>(
        replay = 0,
        extraBufferCapacity = 64
    )
    val packets: SharedFlow<ReceivedAprsPacket> = _packets.asSharedFlow()

    /**
     * Thread-safe half-duplex mute flag intended for [AfskAudioTransmitter]'s `setRxMuted` callback.
     *
     * While `true`, [AudioRecord] continues draining hardware buffers so buffered local TX audio
     * is discarded rather than fed into the demodulator once TX finishes.
     */
    var mutedForTx: Boolean
        get() = muted.get()
        set(value) {
            muted.set(value)
            if (value) {
                _isChannelBusy.value = false
                if (_state.value is RxState.Listening) {
                    _state.value = RxState.MutedForTx
                }
            } else {
                if (_state.value is RxState.MutedForTx) {
                    _state.value = RxState.Listening
                }
            }
        }

    val isRunning: Boolean
        get() = running.get()

    /**
     * Starts continuous audio capture and demodulation on [scope].
     * Caller must hold `android.permission.RECORD_AUDIO`.
     * Calling [start] while already running is a no-op.
     */
    fun start(scope: CoroutineScope) {
        synchronized(lifecycleLock) {
            if (!running.compareAndSet(false, true)) return
            activeJob = scope.launch(dispatcher) {
                try {
                    runCaptureLoop()
                } finally {
                    running.set(false)
                    _isChannelBusy.value = false
                    if (_state.value !is RxState.Error) {
                        _state.value = RxState.Idle
                    }
                }
            }
        }
    }

    /** Stops audio capture and releases [AudioRecord]. Safe to call multiple times. */
    fun stop() {
        synchronized(lifecycleLock) {
            running.set(false)
            activeJob?.cancel()
            activeJob = null
            _isChannelBusy.value = false
            _state.value = RxState.Idle
        }
    }

    private suspend fun runCaptureLoop() {
        val chunkSamples = ((sampleRate.toLong() * chunkDurationMs) / 1000L)
            .toInt()
            .coerceAtLeast(256)
        val pcmBuffer = ShortArray(chunkSamples)
        var retryDelayMs = INITIAL_RETRY_DELAY_MS

        while (running.get() && currentCoroutineContext().isActive) {
            val demodulator = AfskDemodulator(sampleRate = sampleRate) { ax25WithoutCrc ->
                val decoded = aprsRx.decodeAx25(ax25WithoutCrc)
                if (decoded != null) {
                    val event = ReceivedAprsPacket(
                        packet = decoded,
                        rawAx25 = ax25WithoutCrc.copyOf(),
                        receivedAt = Instant.now()
                    )
                    if (!_packets.tryEmit(event)) {
                        Log.w(TAG, "Dropped decoded APRS packet: RX SharedFlow buffer full")
                    }
                }
            }

            var record: AudioRecord? = null
            try {
                record = openAudioRecord(chunkSamples)
                record.startRecording()
                if (record.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
                    throw IllegalStateException("AudioRecord failed to enter RECORDSTATE_RECORDING")
                }

                retryDelayMs = INITIAL_RETRY_DELAY_MS
                var consecutiveBusyChunks = 0
                _state.value = if (muted.get()) RxState.MutedForTx else RxState.Listening

                while (running.get() && currentCoroutineContext().isActive) {
                    val readCount = record.read(pcmBuffer, 0, pcmBuffer.size, AudioRecord.READ_BLOCKING)
                    when {
                        readCount > 0 -> {
                            if (muted.get()) {
                                consecutiveBusyChunks = 0
                                if (_state.value !is RxState.MutedForTx) {
                                    _state.value = RxState.MutedForTx
                                }
                                if (_isChannelBusy.value) {
                                    _isChannelBusy.value = false
                                }
                            } else {
                                if (_state.value !is RxState.Listening) {
                                    _state.value = RxState.Listening
                                }
                                onPcmChunk?.invoke(pcmBuffer, readCount)
                                demodulator.feedPcm16(pcmBuffer, readCount)
                                if (demodulator.isChannelBusy) {
                                    if (consecutiveBusyChunks < BUSY_DEBOUNCE_CHUNKS) {
                                        consecutiveBusyChunks++
                                    }
                                    if (consecutiveBusyChunks >= BUSY_DEBOUNCE_CHUNKS && !_isChannelBusy.value) {
                                        _isChannelBusy.value = true
                                    }
                                } else {
                                    consecutiveBusyChunks = 0
                                    if (_isChannelBusy.value) {
                                        _isChannelBusy.value = false
                                    }
                                }
                            }
                        }

                        readCount == 0 -> {
                            delay(10L)
                        }

                        else -> {
                            throw IllegalStateException("AudioRecord.read failed with error code $readCount")
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: SecurityException) {
                Log.e(TAG, "Microphone permission missing/revoked", e)
                _isChannelBusy.value = false
                _state.value = RxState.Error("Microphone permission required")
                return
            } catch (e: Exception) {
                Log.w(TAG, "Audio capture interrupted; retrying in ${retryDelayMs} ms", e)
                _isChannelBusy.value = false
                _state.value = RxState.Error(e.message ?: "Microphone unavailable — retrying")
                if (running.get() && currentCoroutineContext().isActive) {
                    delay(retryDelayMs)
                    retryDelayMs = (retryDelayMs * 2L).coerceAtMost(MAX_RETRY_DELAY_MS)
                }
            } finally {
                record?.let { r ->
                    runCatching {
                        if (r.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                            r.stop()
                        }
                    }
                    runCatching { r.release() }
                }
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun openAudioRecord(chunkSamples: Int): AudioRecord {
        val minBufBytes = AudioRecord.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        check(minBufBytes > 0) {
            "AudioRecord.getMinBufferSize failed (code=$minBufBytes, sampleRate=$sampleRate)."
        }

        // Allocate at least 4 chunks or 2x hardware minimum to absorb background scheduling jitter
        val desiredBytes = maxOf(minBufBytes * 2, chunkSamples * 2 * 4)
        val audioFormat = AudioFormat.Builder()
            .setSampleRate(sampleRate)
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
            .build()

        val sources = intArrayOf(
            MediaRecorder.AudioSource.UNPROCESSED,
            MediaRecorder.AudioSource.MIC
        )

        var lastError: Throwable? = null
        for (source in sources) {
            try {
                val candidate = AudioRecord.Builder()
                    .setAudioSource(source)
                    .setAudioFormat(audioFormat)
                    .setBufferSizeInBytes(desiredBytes)
                    .build()

                if (candidate.state == AudioRecord.STATE_INITIALIZED) {
                    val sourceName = if (source == MediaRecorder.AudioSource.UNPROCESSED) "UNPROCESSED" else "MIC"
                    Log.i(TAG, "Opened AudioRecord ($sourceName, $sampleRate Hz, buf=${desiredBytes}B)")
                    return candidate
                }
                candidate.release()
            } catch (se: SecurityException) {
                throw se
            } catch (e: Exception) {
                lastError = e
                Log.w(TAG, "Failed to initialize AudioRecord with source=$source", e)
            }
        }

        throw IllegalStateException(
            "Unable to initialize AudioRecord (UNPROCESSED and MIC both failed).",
            lastError
        )
    }
}
