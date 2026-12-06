package com.safer247.mobile.radio

import com.safer247.aprs.afsk.AfskAudioReceiver
import com.safer247.aprs.afsk.AfskAudioTransmitter
import com.safer247.aprs.afsk.AfskConfig
import com.safer247.aprs.afsk.ReceivedAprsPacket
import com.safer247.aprs.afsk.RxState
import com.safer247.aprs.protocol.GeoPoint
import com.safer247.aprs.protocol.Payload
import com.safer247.mobile.data.MessageStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import android.util.Log
import java.time.Instant
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * Process-scoped coordinator owning the single [AfskAudioReceiver] + [AfskAudioTransmitter]
 * pair. Received messages are saved by [MessageStore] (Room); only the transmit progress is
 * still kept in memory in [feed] until M.8 replaces it.
 *
 * Shared between [RadioForegroundService] (background lifecycle) and the UI.
 */
object RadioRepository {

    private const val MAX_FEED_ITEMS = 500

    private val repoScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val receiver = AfskAudioReceiver()
    private val transmitter = AfskAudioTransmitter()

    private val idCounter = AtomicLong(1L)
    private val appInForeground = AtomicBoolean(false)
    private val rxLock = Any()

    @Volatile
    private var rxCollectorJob: Job? = null

    val rxState: StateFlow<RxState> = receiver.state
    val isChannelBusy: StateFlow<Boolean> = receiver.isChannelBusy
    val incomingPackets: SharedFlow<ReceivedAprsPacket> = receiver.packets

    private val _isServiceRunning = MutableStateFlow(false)
    val isServiceRunning: StateFlow<Boolean> = _isServiceRunning.asStateFlow()

    private val _receivedCount = MutableStateFlow(0)
    val receivedCount: StateFlow<Int> = _receivedCount.asStateFlow()

    private val _lastReceivedSender = MutableStateFlow<String?>(null)
    val lastReceivedSender: StateFlow<String?> = _lastReceivedSender.asStateFlow()

    private val _isTransmitting = MutableStateFlow(false)
    val isTransmitting: StateFlow<Boolean> = _isTransmitting.asStateFlow()

    private val _feed = MutableStateFlow<List<FeedItem>>(emptyList())
    val feed: StateFlow<List<FeedItem>> = _feed.asStateFlow()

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
                            store.record(received.packet, received.receivedAt)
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
     * Transmits a single APRS packet immediately on click.
     * Automatically mutes RX for the playback duration + [AfskConfig.TX_MUTE_TAIL_MS] settle tail
     * and records live TX progress in [feed].
     */
    fun transmit(
        mode: PayloadMode,
        payload: Payload,
        location: GeoPoint?,
        previewTnc2: String
    ) {
        if (!_isTransmitting.compareAndSet(false, true)) return

        val itemId = idCounter.getAndIncrement()
        val initialItem = FeedItem.Transmitted(
            id = itemId,
            timestamp = Instant.now(),
            mode = mode,
            payload = payload,
            includeGps = location != null,
            tnc2 = previewTnc2,
            frameBytes = null,
            status = TxStatus.Sending
        )
        prependFeedItem(initialItem)

        repoScope.launch {
            try {
                val encoded = transmitter.transmitPayload(
                    payload = payload,
                    location = location,
                    setRxMuted = { muted -> receiver.mutedForTx = muted },
                    muteTailMs = AfskConfig.TX_MUTE_TAIL_MS
                )
                updateTxItem(itemId) { item ->
                    item.copy(
                        tnc2 = encoded.tnc2,
                        frameBytes = encoded.ax25Bytes.size,
                        status = TxStatus.AudioComplete
                    )
                }
            } catch (e: CancellationException) {
                updateTxItem(itemId) { item ->
                    item.copy(status = TxStatus.Failed("Transmission canceled."))
                }
                throw e
            } catch (e: Exception) {
                updateTxItem(itemId) { item ->
                    item.copy(status = TxStatus.Failed(e.message ?: "Transmission failed."))
                }
            } finally {
                _isTransmitting.value = false
            }
        }
    }

    fun clearFeed() {
        _feed.value = emptyList()
        _receivedCount.value = 0
        _lastReceivedSender.value = null
    }

    private fun prependFeedItem(item: FeedItem) {
        _feed.update { current ->
            val updated = ArrayList<FeedItem>(minOf(current.size + 1, MAX_FEED_ITEMS))
            updated.add(item)
            val limit = MAX_FEED_ITEMS - 1
            if (current.size <= limit) {
                updated.addAll(current)
            } else {
                updated.addAll(current.subList(0, limit))
            }
            updated
        }
    }

    private fun updateTxItem(
        id: Long,
        transform: (FeedItem.Transmitted) -> FeedItem.Transmitted
    ) {
        _feed.update { list ->
            list.map { entry ->
                if (entry is FeedItem.Transmitted && entry.id == id) {
                    transform(entry)
                } else {
                    entry
                }
            }
        }
    }
}
