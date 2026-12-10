package de.pixelpods.core.service

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.AudioManager
import android.os.Build
import android.os.IBinder
import android.telephony.TelephonyCallback
import android.telephony.TelephonyManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import de.pixelpods.MainActivity
import de.pixelpods.PixelPodsApp
import de.pixelpods.R
import de.pixelpods.core.model.NoiseControlMode
import de.pixelpods.core.model.PodsUiState
import de.pixelpods.core.telephony.PhoneCallPhase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Leichtgewichtiger Foreground-Service (`connectedDevice`), der aktiv bleibt, solange die
 * AirPods Pro 2 mit dem Pixel 8 Pro verbunden sind:
 * - Hält den AAP-L2CAP-Socket offen für < 100 ms Moduswechsel aus dem Homescreen-Widget.
 * - Überwacht Mobilfunk- (`TelephonyCallback`) und VoIP-Gespräche (`AudioManager.OnModeChangedListener`)
 *   für den Smart Call Enhancer.
 * - Zeigt eine dezente Pixel-Benachrichtigung mit L/R/Case-Akku und direkten 1-Tap-Modus-Aktionen.
 */
class PodsForegroundService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var notificationManager: NotificationManager
    private var telephonyManager: TelephonyManager? = null
    private var audioManager: AudioManager? = null

    private var carrierCallState: Int = TelephonyManager.CALL_STATE_IDLE
    private var currentAudioMode: Int = AudioManager.MODE_NORMAL

    private val callStateCallback = object : TelephonyCallback(), TelephonyCallback.CallStateListener {
        override fun onCallStateChanged(state: Int) {
            carrierCallState = state
            recomputeAndDispatchCallPhase()
        }
    }

    private val audioModeListener = AudioManager.OnModeChangedListener { mode ->
        currentAudioMode = mode
        recomputeAndDispatchCallPhase()
    }

    override fun onCreate() {
        super.onCreate()
        notificationManager = getSystemService(NotificationManager::class.java)
        telephonyManager = getSystemService(TelephonyManager::class.java)
        audioManager = getSystemService(AudioManager::class.java)

        ensureNotificationChannel()
        val repo = (application as PixelPodsApp).repository

        startForegroundCompat(buildStatusNotification(repo.state.value))
        registerCallAndVoipObservers()

        serviceScope.launch {
            repo.state.collect { uiState ->
                notificationManager.notify(NOTIFICATION_ID, buildStatusNotification(uiState))
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val repo = (application as PixelPodsApp).repository
        when (intent?.action) {
            ACTION_SET_ANC -> repo.setNoiseControlMode(NoiseControlMode.ANC)
            ACTION_SET_ADAPTIVE -> repo.setNoiseControlMode(NoiseControlMode.ADAPTIVE)
            ACTION_SET_TRANSPARENCY -> repo.setNoiseControlMode(NoiseControlMode.TRANSPARENCY)
            ACTION_SET_OFF -> repo.setNoiseControlMode(NoiseControlMode.OFF)
            ACTION_STOP_SERVICE -> {
                repo.onDeviceDisconnected()
                stopSelf()
                return START_NOT_STICKY
            }
            else -> {
                repo.connectToPairedAirPods(startForegroundServiceIfConnected = false)
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        unregisterCallAndVoipObservers()
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun registerCallAndVoipObservers() {
        audioManager?.let { am ->
            currentAudioMode = am.mode
            runCatching { am.addOnModeChangedListener(mainExecutor, audioModeListener) }
        }

        val hasPhonePerm = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.READ_PHONE_STATE
        ) == PackageManager.PERMISSION_GRANTED
        if (hasPhonePerm) {
            runCatching {
                telephonyManager?.registerTelephonyCallback(mainExecutor, callStateCallback)
            }
        }
    }

    private fun unregisterCallAndVoipObservers() {
        runCatching { audioManager?.removeOnModeChangedListener(audioModeListener) }
        runCatching { telephonyManager?.unregisterTelephonyCallback(callStateCallback) }
    }

    private fun recomputeAndDispatchCallPhase() {
        val phase = when {
            carrierCallState == TelephonyManager.CALL_STATE_RINGING ||
                currentAudioMode == AudioManager.MODE_RINGTONE -> PhoneCallPhase.RINGING

            carrierCallState == TelephonyManager.CALL_STATE_OFFHOOK ||
                currentAudioMode == AudioManager.MODE_IN_CALL ||
                currentAudioMode == AudioManager.MODE_IN_COMMUNICATION -> PhoneCallPhase.ACTIVE_CALL

            else -> PhoneCallPhase.IDLE
        }
        (application as PixelPodsApp).repository.onPhoneCallPhaseUpdated(phase)
    }

    private fun startForegroundCompat(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun ensureNotificationChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.notification_channel_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = getString(R.string.notification_channel_desc)
            setShowBadge(false)
        }
        notificationManager.createNotificationChannel(channel)
    }

    private fun buildStatusNotification(state: PodsUiState): Notification {
        val openAppIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val leftTxt = state.battery.left.levelPercent?.let { "L $it%" } ?: "L –"
        val rightTxt = state.battery.right.levelPercent?.let { "R $it%" } ?: "R –"
        val caseTxt = state.battery.case.levelPercent?.let { "Case $it%" } ?: "Case –"
        val callBadge = if (state.isCallActive) " • Telefonat-Modus" else ""

        val title = "${state.metadata.name} • ${state.noiseMode.shortLabelDe}$callBadge"
        val body = "$leftTxt  ·  $rightTxt  ·  $caseTxt"

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_pods_anc)
            .setContentTitle(title)
            .setContentText(body)
            .setContentIntent(openAppIntent)
            .setOngoing(true)
            .setSilent(true)
            .addAction(0, "ANC", buildModePendingIntent(ACTION_SET_ANC, 101))
            .addAction(0, "Adaptiv", buildModePendingIntent(ACTION_SET_ADAPTIVE, 102))
            .addAction(0, "Transparenz", buildModePendingIntent(ACTION_SET_TRANSPARENCY, 103))
            .build()
    }

    private fun buildModePendingIntent(action: String, requestCode: Int): PendingIntent {
        val intent = Intent(this, PodsForegroundService::class.java).apply {
            this.action = action
        }
        return PendingIntent.getService(
            this,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    companion object {
        private const val CHANNEL_ID = "pixelpods_live_status"
        private const val NOTIFICATION_ID = 4202

        const val ACTION_CONNECT = "de.pixelpods.action.CONNECT"
        const val ACTION_SET_ANC = "de.pixelpods.action.SET_ANC"
        const val ACTION_SET_ADAPTIVE = "de.pixelpods.action.SET_ADAPTIVE"
        const val ACTION_SET_TRANSPARENCY = "de.pixelpods.action.SET_TRANSPARENCY"
        const val ACTION_SET_OFF = "de.pixelpods.action.SET_OFF"
        const val ACTION_STOP_SERVICE = "de.pixelpods.action.STOP"

        fun startOrConnect(context: Context) {
            val intent = Intent(context, PodsForegroundService::class.java).apply {
                action = ACTION_CONNECT
            }
            runCatching {
                ContextCompat.startForegroundService(context, intent)
            }
        }
    }
}
