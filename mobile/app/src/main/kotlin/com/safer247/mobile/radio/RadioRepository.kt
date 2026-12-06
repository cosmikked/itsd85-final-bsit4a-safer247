package com.safer247.mobile.radio

import com.safer247.aprs.afsk.AfskAudioReceiver
import com.safer247.aprs.afsk.AfskAudioTransmitter
import com.safer247.aprs.afsk.AfskConfig
import com.safer247.aprs.afsk.ReceivedAprsPacket
import com.safer247.aprs.afsk.RxState
import com.safer247.aprs.protocol.GeoPoint
import com.safer247.aprs.protocol.Payload
import com.safer247.mobile.data.MessageEntity
import com.safer247.mobile.data.MessageKind
import com.safer247.mobile.data.MessageStore
import com.safer247.mobile.data.TxStatus
import com.safer247.mobile.location.PositionFix
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import android.util.Log
import java.time.Instant
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Process-scoped coordinator owning the single [AfskAudioReceiver] + [AfskAudioTransmitter]
 * pair. Received messages and the messages this phone sends are both saved by [MessageStore]
 * (Room); the Feed shows them, including how far a send has got.
 *
 * Shared between [RadioForegroundService] (background lifecycle) and the UI.
 */
object RadioRepository {

    private val repoScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val receiver = AfskAudioReceiver()
    private val transmitter = AfskAudioTransmitter()

    private val appInForeground = AtomicBoolean(false)
    private val rxLock = Any()

    @Volatile
    private var rxCollectorJob: Job? = null

    val rxState: StateFlow<RxState> = receiver.state
    val isChannelBusy: StateFlow<Boolean> = receiver.isChannelBusy
    val incomingPackets: SharedFlow<ReceivedAprsPacket> = receiver.packets

    private val _incomingMessages = MutableSharedFlow<MessageEntity>(extraBufferCapacity = 16)

    /** Every message the feed shows, as it is saved (with its id). The notifications are built from this. */
    val incomingMessages: SharedFlow<MessageEntity> = _incomingMessages.asSharedFlow()

    private val _isServiceRunning = MutableStateFlow(false)
    val isServiceRunning: StateFlow<Boolean> = _isServiceRunning.asStateFlow()

    private val _receivedCount = MutableStateFlow(0)
    val receivedCount: StateFlow<Int> = _receivedCount.asStateFlow()

    private val _lastReceivedSender = MutableStateFlow<String?>(null)
    val lastReceivedSender: StateFlow<String?> = _lastReceivedSender.asStateFlow()

    private val _isTransmitting = MutableStateFlow(false)
    val isTransmitting: StateFlow<Boolean> = _isTransmitting.asStateFlow()

    private val _lastTxError = MutableStateFlow<String?>(null)

    /** A one-line reason the last send failed, shown on the Feed until dismissed. Null when none. */
    val lastTxError: StateFlow<String?> = _lastTxError.asStateFlow()

    fun dismissTxError() {
        _lastTxError.value = null
    }

    val isAppInForeground: Boolean
        get() = appInForeground.get()

    fun setAppInForeground(inForeground: Boolean) {
        appInForeground.set(inForeground)
    }

    /**
     * Starts continuous background reception on [serviceScope].
     * Idempotent when called repeatedly while already active.
     */
    fun startReceiving(serviceScope: CoroutineScope, store: MessageStore) {
        synchronized(rxLock) {
            _isServiceRunning.value = true
            if (rxCollectorJob?.isActive != true) {
                rxCollectorJob = serviceScope.launch {
                    receiver.packets.collect { received ->
                        _receivedCount.update { it + 1 }
                        _lastReceivedSender.value = received.packet.displaySender()
                        // A database error must never stop the phone from listening.
                        try {
                            store.recordSaved(received.packet, received.receivedAt)?.let { _incomingMessages.tryEmit(it) }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            Log.e("RadioRepository", "Could not save a received message", e)
                        }
                    }
                }
            }
            receiver.start(serviceScope)
        }
    }

    /** Stops continuous reception and detaches the service collector. */
    fun stopReceiving() {
        synchronized(rxLock) {
            receiver.stop()
            rxCollectorJob?.cancel()
            rxCollectorJob = null
            _isServiceRunning.value = false
        }
    }

    /**
     * Sends [payload] now. The message is saved first (marked SENDING) so the Feed shows it at once,
     * then played as audio; the same row then becomes SENT or FAILED. The radio is muted for
     * the playback plus [AfskConfig.TX_MUTE_TAIL_MS] so the phone does not hear itself.
     *
     * Runs on the repository's own scope, so leaving the composer does not cancel it. Does nothing
     * if a send is already in progress (the composer disables its button, this is the safety net).
     * [fix] is the position that goes with the message, if any; the packet carries its own time.
     */
    fun send(payload: Payload.QuickMessage, fix: PositionFix?, store: MessageStore) =
        launchSend(payload, fix, store) { at ->
            store.recordOutgoing(payload.sender, payload.message, fix, at)
        }

    /**
     * Sends an incident report the same way: saved as a report row (type, report ID and
     * description) marked SENDING, played as audio, then marked SENT or FAILED.
     */
    fun send(payload: Payload.IncidentReport, fix: PositionFix?, store: MessageStore) =
        launchSend(payload, fix, store) { at ->
            store.recordOutgoing(
                payload.sender, payload.description, fix, at,
                kind = MessageKind.REPORT, typeName = payload.typeName, reportId = payload.reportId
            )
        }

    /**
     * Sends [row] (a message or report this phone sent earlier) again: the same text and stored position, and
     * for a report the same report ID. The same row goes back to SENDING with a new time and one more attempt,
     * then SENT or FAILED; nothing is added to the Feed. Does nothing if a send is in progress or [row] is not
     * something this phone sent.
     */
    fun retransmit(row: MessageEntity, store: MessageStore) {
        val payload = Retransmit.payloadFor(row) ?: return
        val fix = Retransmit.fixFor(row, System.currentTimeMillis())
        launchSend(payload, fix, store) { at ->
            store.recordRetransmit(row.id, at)
            row.id
        }
    }

    /**
     * Plays one position beacon (`[BCN|<sender>]` carrying [fix], with the fix's own time) and returns when it
     * is done: true if it went out, false if the audio failed or another send is already in progress.
     * A beacon is not a message, so nothing is saved to the Feed; [BeaconScheduler] records the result.
     * The radio is muted for the playback plus [AfskConfig.TX_MUTE_TAIL_MS], like every send.
     */
    suspend fun sendBeacon(sender: String, fix: PositionFix): Boolean {
        if (!_isTransmitting.compareAndSet(false, true)) return false
        return try {
            transmitter.transmitPayload(
                payload = Payload.Beacon(sender),
                location = GeoPoint(fix.latitude, fix.longitude),
                timestamp = Instant.ofEpochMilli(fix.atMillis),
                setRxMuted = { muted -> receiver.mutedForTx = muted },
                muteTailMs = AfskConfig.TX_MUTE_TAIL_MS
            )
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e("RadioRepository", "Beacon send failed", e)
            false
        } finally {
            _isTransmitting.value = false
        }
    }

    /** The shared send: [record] saves the SENDING row and returns its id. */
    private fun launchSend(
        payload: Payload,
        fix: PositionFix?,
        store: MessageStore,
        record: suspend (Instant) -> Long
    ) {
        if (!_isTransmitting.compareAndSet(false, true)) return
        _lastTxError.value = null

        repoScope.launch {
            var rowId: Long? = null
            try {
                rowId = record(Instant.now())
                transmitter.transmitPayload(
                    payload = payload,
                    location = fix?.let { GeoPoint(it.latitude, it.longitude) },
                    timestamp = fix?.let { Instant.ofEpochMilli(it.atMillis) } ?: Instant.now(),
                    setRxMuted = { muted -> receiver.mutedForTx = muted },
                    muteTailMs = AfskConfig.TX_MUTE_TAIL_MS
                )
                store.markTx(rowId, TxStatus.SENT)
            } catch (e: CancellationException) {
                rowId?.let { withContext(NonCancellable) { store.markTx(it, TxStatus.FAILED) } }
                throw e
            } catch (e: Exception) {
                Log.e("RadioRepository", "Send failed", e)
                _lastTxError.value = "Could not send. Check the speaker volume and try again."
                rowId?.let { store.markTx(it, TxStatus.FAILED) }
            } finally {
                _isTransmitting.value = false
            }
        }
    }
}
