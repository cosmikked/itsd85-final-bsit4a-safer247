package com.safer247.mobile

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.safer247.aprs.AprsTx
import com.safer247.aprs.afsk.AfskConfig
import com.safer247.aprs.afsk.RxState
import com.safer247.aprs.protocol.GeoPoint
import com.safer247.aprs.protocol.IncidentType
import com.safer247.aprs.protocol.Payload
import com.safer247.mobile.radio.FeedItem
import com.safer247.mobile.radio.PayloadMode
import com.safer247.mobile.radio.RadioRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update

data class TxComposerState(
    val mode: PayloadMode = PayloadMode.QUICK_MESSAGE,
    val body: String = "",
    val incidentType: IncidentType = IncidentType.FIRE,
    val includeGps: Boolean = true,
    val sampleRateHz: Int = AfskConfig.SAMPLE_RATE_HZ,
    val txDelayMs: Int = AfskConfig.TX_DELAY_UNITS * 10
) {
    /** Location Beacon always requires GPS coordinates. */
    val effectiveIncludeGps: Boolean
        get() = mode == PayloadMode.BEACON || includeGps

    fun buildPayload(): Payload = when (mode) {
        PayloadMode.QUICK_MESSAGE -> Payload.QuickMessage(
            sender = RadioViewModel.TEST_SENDER,
            message = body
        )

        PayloadMode.INCIDENT_REPORT -> Payload.IncidentReport(
            sender = RadioViewModel.TEST_SENDER,
            typeName = incidentType.displayName,
            reportId = RadioViewModel.TEST_REPORT_ID,
            description = body,
            hasImage = false
        )

        PayloadMode.BEACON -> Payload.Beacon(
            sender = RadioViewModel.TEST_SENDER
        )
    }

    val previewTnc2: String
        get() {
            val tagAndBody = when (mode) {
                PayloadMode.QUICK_MESSAGE ->
                    "[QM|${RadioViewModel.TEST_SENDER}]$body"

                PayloadMode.INCIDENT_REPORT ->
                    "[IR|${RadioViewModel.TEST_SENDER}|${incidentType.displayName}|${RadioViewModel.TEST_REPORT_ID}]$body"

                PayloadMode.BEACON ->
                    "[BCN|${RadioViewModel.TEST_SENDER}]"
            }
            val prefix = if (effectiveIncludeGps) {
                "/HHMMSSh${RadioViewModel.TEST_APRS_COORDS}>"
            } else {
                ":ALL      :"
            }
            return "${AprsTx.DEFAULT_SOURCE}>${AprsTx.DEFAULT_DESTINATION}:$prefix$tagAndBody"
        }
}

data class RadioUiState(
    val rxState: RxState = RxState.Idle,
    val isChannelBusy: Boolean = false,
    val isTransmitting: Boolean = false,
    val receivedCount: Int = 0,
    val feed: List<FeedItem> = emptyList()
)

class RadioViewModel : ViewModel() {

    companion object {
        const val TEST_SENDER: String = "Alpha-1"
        const val TEST_REPORT_ID: String = "RPT-4A9K2M"
        const val TEST_APRS_COORDS: String = "0755.12N/12519.72E"
        val TEST_LOCATION: GeoPoint = GeoPoint(latitude = 7.9186, longitude = 125.3286)
    }

    private val _composerState = MutableStateFlow(TxComposerState())
    val composerState: StateFlow<TxComposerState> = _composerState.asStateFlow()

    val radioState: StateFlow<RadioUiState> = combine(
        RadioRepository.rxState,
        RadioRepository.isChannelBusy,
        RadioRepository.isTransmitting,
        RadioRepository.receivedCount,
        RadioRepository.feed
    ) { rxState, busy, transmitting, receivedCount, feed ->
        RadioUiState(
            rxState = rxState,
            isChannelBusy = busy,
            isTransmitting = transmitting,
            receivedCount = receivedCount,
            feed = feed
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = RadioUiState(
            rxState = RadioRepository.rxState.value,
            isChannelBusy = RadioRepository.isChannelBusy.value,
            isTransmitting = RadioRepository.isTransmitting.value,
            receivedCount = RadioRepository.receivedCount.value,
            feed = RadioRepository.feed.value
        )
    )

    fun onModeChange(newMode: PayloadMode) {
        _composerState.update { it.copy(mode = newMode) }
    }

    fun onBodyChange(newText: String) {
        _composerState.update { it.copy(body = newText) }
    }

    fun onIncidentTypeChange(newType: IncidentType) {
        _composerState.update { it.copy(incidentType = newType) }
    }

    fun onIncludeGpsChange(enabled: Boolean) {
        _composerState.update { it.copy(includeGps = enabled) }
    }

    fun transmit() {
        val current = _composerState.value
        val payload = current.buildPayload()
        val location = if (current.effectiveIncludeGps) TEST_LOCATION else null
        RadioRepository.transmit(
            mode = current.mode,
            payload = payload,
            location = location,
            previewTnc2 = current.previewTnc2
        )
    }

    fun clearFeed() {
        RadioRepository.clearFeed()
    }
}
