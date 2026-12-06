package com.safer247.mobile.radio

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.safer247.aprs.afsk.RxState
import com.safer247.aprs.protocol.Payload
import com.safer247.mobile.MainActivity
import com.safer247.mobile.R
import com.safer247.mobile.data.DispatchParser
import com.safer247.mobile.data.MessageStore
import com.safer247.mobile.data.TxStatus
import com.safer247.mobile.identity.IdentityRepository
import com.safer247.mobile.identity.IdentityState
import com.safer247.mobile.location.LocationProvider
import com.safer247.mobile.ui.navigation.OpenRequest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicInteger

/**
 * Persistent microphone [Service] that keeps [AfskAudioReceiver] listening in the background
 * and while the screen is off.
 *
 * - Started automatically from [MainActivity] once `RECORD_AUDIO` permission is granted
 * - Acquires a [PowerManager.PARTIAL_WAKE_LOCK] so Doze/screen-off does not starve `AudioRecord`
 * - Shows the quiet always-on row, and an alert for each message the Feed shows (prototype S12). Alerts only
 *   vibrate, never make a sound, so a radio next to the phone is never keyed
 * - Stops cleanly when the user swipes the app away from Recents ([onTaskRemoved])
 */
class RadioForegroundService : Service() {

    companion object {
        private const val TAG = "RadioFgService"

        private const val CHANNEL_LISTENER_ID = "safer247_radio_listener"
        private const val CHANNEL_DISPATCH_ID = "safer247_dispatch"
        private const val CHANNEL_REPORTS_ID = "safer247_reports"
        private const val CHANNEL_CHATTER_ID = "safer247_chatter"

        /** The one channel of earlier versions: its sound and importance cannot be changed, so it is replaced. */
        private const val CHANNEL_OLD_INCOMING_ID = "safer247_incoming_aprs"

        private const val ONGOING_NOTIFICATION_ID = 24701
        private const val SUMMARY_NOTIFICATION_ID = 24790
        private const val ALERT_NOTIFICATION_BASE_ID = 24800
        private const val GROUP_KEY = "com.safer247.mobile.ALERTS"

        private const val WAKELOCK_TAG = "safer247:RadioRxWakeLock"

        /** Sent by the notification's STOP BEACON button. */
        private const val ACTION_STOP_BEACON = "com.safer247.mobile.action.STOP_BEACON"

        /** Sent by the dispatch alert's EN ROUTE button. */
        private const val ACTION_EN_ROUTE = "com.safer247.mobile.action.EN_ROUTE"
        private const val EXTRA_REPORT_CODE = "com.safer247.mobile.extra.REPORT_CODE"
        private const val EXTRA_ALERT_ID = "com.safer247.mobile.extra.ALERT_ID"

        private const val COLOR_ACCENT = 0xFF005EB3.toInt()
        private const val COLOR_ALERT = 0xFFC21919.toInt()

        fun start(context: Context) {
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED
            ) {
                return
            }
            val intent = Intent(context, RadioForegroundService::class.java)
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, RadioForegroundService::class.java))
        }

        /** Takes every message alert (and the stack line) out of the shade; the always-on row stays. */
        fun clearAlerts(context: Context) {
            val manager = NotificationManagerCompat.from(context)
            for (i in 0 until NotificationContent.MAX_ALERTS) manager.cancel(ALERT_NOTIFICATION_BASE_ID + i)
            manager.cancel(SUMMARY_NOTIFICATION_ID)
        }
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val alertCounter = AtomicInteger(0)

    /** The alerts posted by this service, by notification id, so one can be rebuilt with a new line of text. */
    private val postedAlerts = mutableMapOf<Int, AlertContent>()

    private var wakeLock: PowerManager.WakeLock? = null
    private var notificationObserverJob: Job? = null
    private var packetAlertJob: Job? = null

    private val identityRepository by lazy { IdentityRepository(applicationContext) }

    /** This phone's call sign, or null until the phone is set up. */
    private val callSignFlow: Flow<String?> by lazy {
        identityRepository.state.map { (it as? IdentityState.Present)?.identity?.callSign }
    }

    override fun onCreate() {
        super.onCreate()
        ensureNotificationChannels()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP_BEACON -> {
                // The notification button: stop beaconing, keep listening.
                BeaconScheduler.stop()
                return START_NOT_STICKY
            }
            ACTION_EN_ROUTE -> {
                val code = intent.getStringExtra(EXTRA_REPORT_CODE)
                val alertId = intent.getIntExtra(EXTRA_ALERT_ID, -1)
                if (code != null && alertId >= 0) confirmEnRoute(code, alertId)
                return START_NOT_STICKY
            }
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED
        ) {
            Log.w(TAG, "RECORD_AUDIO not granted; stopping RadioForegroundService")
            stopSelf()
            return START_NOT_STICKY
        }

        val initialNotification = buildOngoingNotification(
            rxState = RadioRepository.rxState.value,
            callSign = null,
            beaconLabel = BeaconScheduler.notificationLabelNow()
        )

        try {
            ServiceCompat.startForeground(
                this,
                ONGOING_NOTIFICATION_ID,
                initialNotification,
                foregroundTypes()
            )
        } catch (e: Exception) {
            Log.e(TAG, "Failed to promote RadioForegroundService to foreground", e)
            stopSelf()
            return START_NOT_STICKY
        }

        acquireWakeLock()
        RadioRepository.startReceiving(serviceScope, MessageStore(applicationContext))
        startNotificationObservers()

        return START_NOT_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        super.onTaskRemoved(rootIntent)
        Log.i(TAG, "App swiped from Recents; stopping RadioForegroundService")
        stopSelf()
    }

    override fun onDestroy() {
        notificationObserverJob?.cancel()
        packetAlertJob?.cancel()
        RadioRepository.stopReceiving()
        BeaconScheduler.stop()
        releaseWakeLock()
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun startNotificationObservers() {
        if (notificationObserverJob?.isActive != true) {
            notificationObserverJob = serviceScope.launch {
                combine(
                    RadioRepository.rxState,
                    callSignFlow,
                    BeaconScheduler.notificationLabel
                ) { state, callSign, beaconLabel ->
                    OngoingInfo(state, callSign, beaconLabel)
                }.collect { info ->
                    updateOngoingNotification(info.rxState, info.callSign, info.beaconLabel)
                }
            }
        }

        if (packetAlertJob?.isActive != true) {
            packetAlertJob = serviceScope.launch {
                // Only messages the Feed shows, and only while the app is not in front of the user.
                RadioRepository.incomingMessages.collect { row ->
                    if (!RadioRepository.isAppInForeground) {
                        val callSign = callSignFlow.first()
                        NotificationContent.forMessage(row, callSign)?.let { postAlert(it) }
                    }
                }
            }
        }
    }

    private fun ensureNotificationChannels() {
        val manager = getSystemService(NotificationManager::class.java) ?: return
        manager.deleteNotificationChannel(CHANNEL_OLD_INCOMING_ID)

        val listenerChannel = NotificationChannel(
            CHANNEL_LISTENER_ID,
            "Listening",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "The quiet always-on row while SAFER 247 listens on the channel"
            setSound(null, null)
            enableVibration(false)
            setShowBadge(false)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }

        // No channel makes a sound: a phone placed next to a radio must never key it (VOX). They only vibrate.
        val dispatchChannel = NotificationChannel(
            CHANNEL_DISPATCH_ID,
            "Dispatch",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "You have been dispatched to an incident. Strong vibration, no sound."
            setSound(null, null)
            enableVibration(true)
            vibrationPattern = longArrayOf(0L, 400L, 150L, 400L, 150L, 400L)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }

        val reportsChannel = NotificationChannel(
            CHANNEL_REPORTS_ID,
            "Incident reports",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Incident reports heard on the channel. Short vibration, no sound."
            setSound(null, null)
            enableVibration(true)
            vibrationPattern = longArrayOf(0L, 180L, 100L, 180L)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }

        val chatterChannel = NotificationChannel(
            CHANNEL_CHATTER_ID,
            "Messages",
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = "Quick messages heard on the channel. One light vibration, no pop-up, no sound."
            setSound(null, null)
            enableVibration(true)
            vibrationPattern = longArrayOf(0L, 120L)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }

        manager.createNotificationChannel(listenerChannel)
        manager.createNotificationChannel(dispatchChannel)
        manager.createNotificationChannel(reportsChannel)
        manager.createNotificationChannel(chatterChannel)
    }

    /** What the always-on row shows; [beaconLabel] is null when not beaconing. */
    private data class OngoingInfo(
        val rxState: RxState,
        val callSign: String?,
        val beaconLabel: String?
    )

    /**
     * Always the microphone; also the location type once location permission is granted, so the repeating
     * beacon can read the position with the screen off. Declaring `location` without the permission would
     * crash on Android 14, so it is added only when granted. Starting the service again (the Beacon tab does,
     * after the user grants location) updates the type.
     */
    private fun foregroundTypes(): Int {
        var types = ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
        val located =
            ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
                ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (located) types = types or ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
        return types
    }

    private fun createStopBeaconPendingIntent(): PendingIntent {
        val intent = Intent(this, RadioForegroundService::class.java).setAction(ACTION_STOP_BEACON)
        return PendingIntent.getService(this, 1, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    private fun buildOngoingNotification(rxState: RxState, callSign: String?, beaconLabel: String?): Notification {
        val builder = NotificationCompat.Builder(this, CHANNEL_LISTENER_ID)
            .setSmallIcon(R.drawable.ic_stat_safer247)
            .setColor(COLOR_ACCENT)
            .setContentTitle(NotificationContent.ongoingTitle(rxState))
            .setContentText(NotificationContent.ongoingText(rxState, callSign, beaconLabel))
            .setContentIntent(createOpenPendingIntent(OpenRequest.TARGET_FEED, -1L, 0))
            .setOngoing(true)
            .setSilent(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
        if (beaconLabel != null) builder.addAction(0, "STOP BEACON", createStopBeaconPendingIntent())
        return builder.build()
    }

    @SuppressLint("MissingPermission")
    private fun updateOngoingNotification(rxState: RxState, callSign: String?, beaconLabel: String?) {
        if (!canPostNotifications()) return
        val notification = buildOngoingNotification(rxState, callSign, beaconLabel)
        NotificationManagerCompat.from(this).notify(ONGOING_NOTIFICATION_ID, notification)
    }

    /** One alert for a received message, stacked with the others (prototype S12). */
    @SuppressLint("MissingPermission")
    private fun postAlert(content: AlertContent) {
        if (!canPostNotifications()) return

        val id = ALERT_NOTIFICATION_BASE_ID + alertCounter.getAndIncrement() % NotificationContent.MAX_ALERTS
        postedAlerts[id] = content
        NotificationManagerCompat.from(this).notify(id, buildAlert(id, content, content.text, withActions = true))
        postSummary()
    }

    /** Builds the alert notification [id] for [content] showing [text], with or without its EN ROUTE button. */
    private fun buildAlert(id: Int, content: AlertContent, text: String, withActions: Boolean): Notification {
        val (channel, priority) = when (content.kind) {
            AlertKind.DISPATCH -> CHANNEL_DISPATCH_ID to NotificationCompat.PRIORITY_HIGH
            AlertKind.REPORT -> CHANNEL_REPORTS_ID to NotificationCompat.PRIORITY_HIGH
            AlertKind.MESSAGE -> CHANNEL_CHATTER_ID to NotificationCompat.PRIORITY_DEFAULT
        }
        val targetName = if (content.target == AlertTarget.REPORT) OpenRequest.TARGET_REPORT else OpenRequest.TARGET_FEED

        val builder = NotificationCompat.Builder(this, channel)
            .setSmallIcon(R.drawable.ic_stat_safer247)
            .setColor(if (content.kind == AlertKind.DISPATCH) COLOR_ALERT else COLOR_ACCENT)
            .setContentTitle(content.title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(createOpenPendingIntent(targetName, content.messageId, id))
            .setAutoCancel(true)
            .setGroup(GROUP_KEY)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setPriority(priority)
            .setShowWhen(true)
            .setWhen(System.currentTimeMillis())
        content.subText?.let { builder.setSubText(it) }
        if (withActions) content.reportCode?.let { builder.addAction(0, "EN ROUTE", createEnRoutePendingIntent(it, id)) }
        return builder.build()
    }

    /** The collapsed stack: `SAFER 247 · 3 new messages`. It never alerts; each message already did. */
    @SuppressLint("MissingPermission")
    private fun postSummary() {
        val system = getSystemService(NotificationManager::class.java) ?: return
        val count = system.activeNotifications.count {
            it.id in ALERT_NOTIFICATION_BASE_ID until ALERT_NOTIFICATION_BASE_ID + NotificationContent.MAX_ALERTS
        }
        if (count == 0) return
        val summary = NotificationCompat.Builder(this, CHANNEL_CHATTER_ID)
            .setSmallIcon(R.drawable.ic_stat_safer247)
            .setColor(COLOR_ACCENT)
            .setContentTitle("SAFER 247")
            .setContentText(NotificationContent.summaryText(count))
            .setStyle(NotificationCompat.InboxStyle().setSummaryText(NotificationContent.summaryText(count)))
            .setContentIntent(createOpenPendingIntent(OpenRequest.TARGET_FEED, -1L, SUMMARY_NOTIFICATION_ID))
            .setAutoCancel(true)
            .setGroup(GROUP_KEY)
            .setGroupSummary(true)
            .setGroupAlertBehavior(NotificationCompat.GROUP_ALERT_CHILDREN)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .build()
        NotificationManagerCompat.from(this).notify(SUMMARY_NOTIFICATION_ID, summary)
    }

    /**
     * The `EN ROUTE` button of a dispatch alert: sends the same confirmation as the Feed's dispatch card
     * (`ACK <code> En route`, with the position the phone already has) and then says how it went on the alert.
     */
    private fun confirmEnRoute(reportCode: String, alertId: Int) {
        serviceScope.launch {
            val callSign = callSignFlow.first() ?: return@launch
            if (RadioRepository.isTransmitting.value) {
                rewriteAlert(alertId, "The radio is busy sending. Tap EN ROUTE again.", keepActions = true)
                return@launch
            }
            val store = MessageStore(applicationContext)
            val fix = LocationProvider(applicationContext).quick()
            RadioRepository.send(Payload.QuickMessage(callSign, DispatchParser.ackText(reportCode)), fix, store)
            RadioRepository.isTransmitting.first { !it }

            val ack = DispatchParser.ackText(reportCode)
            val sent = store.all.first().firstOrNull { it.outgoing && it.body == ack }?.txStatus == TxStatus.SENT
            if (sent) {
                rewriteAlert(alertId, "En route sent · Report $reportCode", keepActions = false)
            } else {
                rewriteAlert(alertId, "Could not send. Tap EN ROUTE to try again.", keepActions = true)
            }
        }
    }

    /** Changes the text of a posted alert in place, optionally taking its buttons away. */
    @SuppressLint("MissingPermission")
    private fun rewriteAlert(alertId: Int, text: String, keepActions: Boolean) {
        if (!canPostNotifications()) return
        val content = postedAlerts[alertId] ?: return
        val notification = buildAlert(alertId, content, text, withActions = keepActions)
        notification.flags = notification.flags or Notification.FLAG_ONLY_ALERT_ONCE
        NotificationManagerCompat.from(this).notify(alertId, notification)
    }

    private fun createEnRoutePendingIntent(reportCode: String, alertId: Int): PendingIntent {
        val intent = Intent(this, RadioForegroundService::class.java)
            .setAction(ACTION_EN_ROUTE)
            .putExtra(EXTRA_REPORT_CODE, reportCode)
            .putExtra(EXTRA_ALERT_ID, alertId)
        return PendingIntent.getService(this, alertId, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    /**
     * Opens the app at [target] (the Feed, or the report [messageId]). The intent carries its own `data` address
     * so every alert has its own pending intent and the extras of one never replace another's.
     */
    private fun createOpenPendingIntent(target: String, messageId: Long, requestCode: Int): PendingIntent {
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            data = Uri.parse("safer247://open/$requestCode/$messageId")
            putExtra(OpenRequest.EXTRA_TARGET, target)
            putExtra(OpenRequest.EXTRA_MESSAGE_ID, messageId)
        }
        return PendingIntent.getActivity(
            this,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun canPostNotifications(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        return ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
    }

    private fun acquireWakeLock() {
        val existing = wakeLock
        if (existing != null && existing.isHeld) return
        val pm = getSystemService(PowerManager::class.java) ?: return
        val lock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, WAKELOCK_TAG).apply {
            setReferenceCounted(false)
            acquire()
        }
        wakeLock = lock
    }

    private fun releaseWakeLock() {
        wakeLock?.let { lock ->
            runCatching {
                if (lock.isHeld) lock.release()
            }
        }
        wakeLock = null
    }
}
