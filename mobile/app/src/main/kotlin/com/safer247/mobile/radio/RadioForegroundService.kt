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
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.safer247.aprs.afsk.RxState
import com.safer247.aprs.model.AprsPacket
import com.safer247.mobile.MainActivity
import com.safer247.mobile.data.MessageStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicInteger

/**
 * Persistent microphone [Service] that keeps [AfskAudioReceiver] listening in the background
 * and while the screen is off.
 *
 * - Started automatically from [MainActivity] once `RECORD_AUDIO` permission is granted
 * - Acquires a [PowerManager.PARTIAL_WAKE_LOCK] so Doze/screen-off does not starve `AudioRecord`
 * - Uses VOX-safe silent/vibrate-only notifications (zero audio output so radios are never keyed)
 * - Stops cleanly when the user swipes the app away from Recents ([onTaskRemoved])
 */
class RadioForegroundService : Service() {

    companion object {
        private const val TAG = "RadioFgService"

        private const val CHANNEL_LISTENER_ID = "safer247_radio_listener"
        private const val CHANNEL_INCOMING_ID = "safer247_incoming_aprs"

        private const val ONGOING_NOTIFICATION_ID = 24701
        private const val INCOMING_NOTIFICATION_BASE_ID = 24800

        private const val WAKELOCK_TAG = "safer247:RadioRxWakeLock"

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
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val incomingNotifCounter = AtomicInteger(0)

    private var wakeLock: PowerManager.WakeLock? = null
    private var notificationObserverJob: Job? = null
    private var packetAlertJob: Job? = null

    override fun onCreate() {
        super.onCreate()
        ensureNotificationChannels()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED
        ) {
            Log.w(TAG, "RECORD_AUDIO not granted; stopping RadioForegroundService")
            stopSelf()
            return START_NOT_STICKY
        }

        val initialNotification = buildOngoingNotification(
            rxState = RadioRepository.rxState.value,
            receivedCount = RadioRepository.receivedCount.value,
            lastSender = RadioRepository.lastReceivedSender.value
        )

        try {
            ServiceCompat.startForeground(
                this,
                ONGOING_NOTIFICATION_ID,
                initialNotification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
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
                    RadioRepository.receivedCount,
                    RadioRepository.lastReceivedSender
                ) { state, count, lastSender ->
                    Triple(state, count, lastSender)
                }.collect { (state, count, lastSender) ->
                    updateOngoingNotification(state, count, lastSender)
                }
            }
        }

        if (packetAlertJob?.isActive != true) {
            packetAlertJob = serviceScope.launch {
                RadioRepository.incomingPackets.collect { received ->
                    if (!RadioRepository.isAppInForeground) {
                        postIncomingPacketNotification(received.packet)
                    }
                }
            }
        }
    }

    private fun ensureNotificationChannels() {
        val manager = getSystemService(NotificationManager::class.java) ?: return

        val listenerChannel = NotificationChannel(
            CHANNEL_LISTENER_ID,
            "RF Background Listener",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Persistent status while SAFER 247 listens for APRS packets"
            setSound(null, null)
            enableVibration(false)
            setShowBadge(false)
        }

        val incomingChannel = NotificationChannel(
            CHANNEL_INCOMING_ID,
            "Incoming APRS Packets (Silent)",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Silent/vibrate alerts for decoded APRS packets (no audio to protect radio VOX)"
            setSound(null, null)
            enableVibration(true)
            vibrationPattern = longArrayOf(0L, 180L, 100L, 180L)
        }

        manager.createNotificationChannel(listenerChannel)
        manager.createNotificationChannel(incomingChannel)
    }

    private fun buildOngoingNotification(
        rxState: RxState,
        receivedCount: Int,
        lastSender: String?
    ): Notification {
        val statusText = when (rxState) {
            RxState.Idle -> "Starting APRS receiver..."
            RxState.Listening -> {
                if (receivedCount == 0) {
                    "Listening for APRS packets on microphone"
                } else {
                    val lastSuffix = lastSender?.let { " · last: $it" }.orEmpty()
                    "Listening · $receivedCount received$lastSuffix"
                }
            }

            RxState.MutedForTx -> "Muted during APRS transmission..."
            is RxState.Error -> "Audio issue: ${rxState.message}"
        }

        return NotificationCompat.Builder(this, CHANNEL_LISTENER_ID)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("SAFER 247 Receiver Active")
            .setContentText(statusText)
            .setContentIntent(createLaunchPendingIntent())
            .setOngoing(true)
            .setSilent(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    @SuppressLint("MissingPermission")
    private fun updateOngoingNotification(
        rxState: RxState,
        receivedCount: Int,
        lastSender: String?
    ) {
        if (!canPostNotifications()) return
        val notification = buildOngoingNotification(rxState, receivedCount, lastSender)
        NotificationManagerCompat.from(this).notify(ONGOING_NOTIFICATION_ID, notification)
    }

    @SuppressLint("MissingPermission")
    private fun postIncomingPacketNotification(packet: AprsPacket) {
        if (!canPostNotifications()) return

        val notification = NotificationCompat.Builder(this, CHANNEL_INCOMING_ID)
            .setSmallIcon(android.R.drawable.stat_notify_chat)
            .setContentTitle(packet.notificationTitle())
            .setContentText(packet.notificationPreview())
            .setStyle(NotificationCompat.BigTextStyle().bigText(packet.notificationPreview()))
            .setContentIntent(createLaunchPendingIntent())
            .setAutoCancel(true)
            .setSound(null)
            .setDefaults(NotificationCompat.DEFAULT_VIBRATE)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .build()

        val notifId = INCOMING_NOTIFICATION_BASE_ID + (incomingNotifCounter.getAndIncrement() % 20)
        NotificationManagerCompat.from(this).notify(notifId, notification)
    }

    private fun createLaunchPendingIntent(): PendingIntent {
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        return PendingIntent.getActivity(
            this,
            0,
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
