package com.example.audio

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.AudioRecordingConfiguration
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import com.example.MainActivity
import com.example.R
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Persistent foreground service that prevents Android from downgrading Bluetooth A2DP stereo
 * output to low-quality HFP/SCO during VoIP calls (WhatsApp, Discord, Telegram, Meet) and
 * microphone usage, keeping voice capture routed to the phone's internal microphone.
 */
class AudioGuardService : LifecycleService() {

    companion object {
        private const val TAG = "AudioGuardService"
        private const val CHANNEL_ID = "audiomax_guard_channel"
        private const val NOTIFICATION_ID = 4102

        const val ACTION_START = "com.example.audio.ACTION_START"
        const val ACTION_STOP = "com.example.audio.ACTION_STOP"
        const val ACTION_FORCE_CODEC = "com.example.audio.ACTION_FORCE_CODEC"

        fun start(context: Context) {
            val intent = Intent(context, AudioGuardService::class.java).apply {
                action = ACTION_START
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context, AudioGuardService::class.java).apply {
                action = ACTION_STOP
            }
            context.startService(intent)
        }

        fun requestCodecRefresh(context: Context) {
            if (!AudioStateRepository.state.value.isProtectionActive) return
            val intent = Intent(context, AudioGuardService::class.java).apply {
                action = ACTION_FORCE_CODEC
            }
            context.startService(intent)
        }
    }

    private lateinit var audioManager: AudioManager
    private lateinit var shizukuCodecManager: ShizukuCodecManager
    private val mainHandler = Handler(Looper.getMainLooper())
    private var reenforceJob: Job? = null
    private var isMonitoringRegistered = false
    private var lastScoBlockTimestampMs = 0L

    private val modeChangedListener = AudioManager.OnModeChangedListener { newMode ->
        Log.d(TAG, "Audio mode changed -> $newMode")
        handleAudioStateChange(reason = "mode:$newMode")
    }

    private val recordingCallback = object : AudioManager.AudioRecordingCallback() {
        override fun onRecordingConfigChanged(configs: MutableList<AudioRecordingConfiguration>) {
            Log.d(TAG, "Recording configs changed -> count=${configs.size}")
            handleAudioStateChange(
                reason = "recording:${configs.size}",
                recordingConfigs = configs
            )
        }
    }

    private val communicationDeviceChangedListener =
        AudioManager.OnCommunicationDeviceChangedListener { device ->
            Log.d(TAG, "Communication device changed -> ${device?.type}")
            if (device?.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO) {
                // Another VoIP app attempted to force HFP/SCO — override immediately
                scheduleScoOverride()
            } else {
                AudioStateRepository.refreshFromAudioManager(this)
            }
        }

    private val audioDeviceCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) {
            AudioStateRepository.refreshFromAudioManager(this@AudioGuardService)
            if (addedDevices.any { it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP }) {
                shizukuCodecManager.bindA2dpProxyIfPermitted()
                shizukuCodecManager.enforceMaxCodecIfAuthorized()
            }
            if (isVoipOrRecordingActive()) {
                enforceHighQualityA2dp()
            }
        }

        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>) {
            AudioStateRepository.refreshFromAudioManager(this@AudioGuardService)
        }
    }

    override fun onCreate() {
        super.onCreate()
        audioManager = getSystemService(AudioManager::class.java)
        shizukuCodecManager = ShizukuCodecManager(applicationContext)
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        when (intent?.action) {
            ACTION_STOP -> {
                stopProtectionAndSelf()
                return START_NOT_STICKY
            }

            ACTION_FORCE_CODEC -> {
                if (isMonitoringRegistered) {
                    shizukuCodecManager.enforceMaxCodecIfAuthorized()
                    AudioStateRepository.refreshFromAudioManager(this)
                }
                return START_STICKY
            }

            else -> {
                startForegroundGuard()
                registerAudioMonitors()
                shizukuCodecManager.start()
                AudioStateRepository.setProtectionActive(true)
                handleAudioStateChange(reason = "service_start")
                return START_STICKY
            }
        }
    }

    override fun onDestroy() {
        reenforceJob?.cancel()
        unregisterAudioMonitors()
        runCatching { audioManager.clearCommunicationDevice() }
        shizukuCodecManager.stop()
        AudioStateRepository.setProtectionActive(false)
        AudioStateRepository.refreshFromAudioManager(this)
        super.onDestroy()
    }

    private fun startForegroundGuard() {
        val notification = buildNotification(isVoipActive = isVoipOrRecordingActive())
        val serviceType = resolveForegroundServiceType()
        runCatching {
            ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, serviceType)
        }.onFailure { error ->
            Log.w(TAG, "Primary foreground start failed, retrying minimal type: ${error.message}")
            runCatching {
                ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, 0)
            }
        }
    }

    private fun resolveForegroundServiceType(): Int {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            return ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE or
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
        }

        val hasBt = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.BLUETOOTH_CONNECT
        ) == PackageManager.PERMISSION_GRANTED
        val hasMic = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED

        var mask = 0
        if (hasBt) mask = mask or ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
        if (hasMic) mask = mask or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
        return if (mask != 0) mask else ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
    }

    private fun registerAudioMonitors() {
        if (isMonitoringRegistered) return
        runCatching {
            audioManager.addOnModeChangedListener(mainExecutor, modeChangedListener)
            audioManager.registerAudioRecordingCallback(recordingCallback, mainHandler)
            audioManager.addOnCommunicationDeviceChangedListener(
                mainExecutor,
                communicationDeviceChangedListener
            )
            audioManager.registerAudioDeviceCallback(audioDeviceCallback, mainHandler)
            isMonitoringRegistered = true
        }.onFailure {
            Log.e(TAG, "Failed registering audio listeners", it)
        }
    }

    private fun unregisterAudioMonitors() {
        if (!isMonitoringRegistered) return
        runCatching { audioManager.removeOnModeChangedListener(modeChangedListener) }
        runCatching { audioManager.unregisterAudioRecordingCallback(recordingCallback) }
        runCatching {
            audioManager.removeOnCommunicationDeviceChangedListener(
                communicationDeviceChangedListener
            )
        }
        runCatching { audioManager.unregisterAudioDeviceCallback(audioDeviceCallback) }
        isMonitoringRegistered = false
    }

    private fun isVoipOrRecordingActive(
        recordingConfigs: List<AudioRecordingConfiguration>? = null
    ): Boolean {
        val mode = audioManager.mode
        val activeRecs = recordingConfigs ?: runCatching {
            audioManager.activeRecordingConfigurations
        }.getOrDefault(emptyList())
        return mode == AudioManager.MODE_IN_COMMUNICATION || activeRecs.isNotEmpty()
    }

    private fun handleAudioStateChange(
        reason: String,
        recordingConfigs: List<AudioRecordingConfiguration>? = null
    ) {
        val mode = audioManager.mode
        val activeRecs = recordingConfigs ?: runCatching {
            audioManager.activeRecordingConfigurations
        }.getOrDefault(emptyList())

        val shouldGuardA2dp = mode == AudioManager.MODE_IN_COMMUNICATION || activeRecs.isNotEmpty()

        if (shouldGuardA2dp) {
            Log.d(TAG, "Enforcing A2DP Stereo + Internal Mic ($reason)")
            enforceHighQualityA2dp()
            shizukuCodecManager.enforceMaxCodecIfAuthorized()
        } else if (mode == AudioManager.MODE_NORMAL) {
            Log.d(TAG, "Returned to MODE_NORMAL -> clearing communication device")
            runCatching { audioManager.clearCommunicationDevice() }
        }

        AudioStateRepository.refreshFromAudioManager(this, activeRecs)
        updateNotification(isVoipActive = shouldGuardA2dp)
    }

    private fun scheduleScoOverride() {
        reenforceJob?.cancel()
        reenforceJob = lifecycleScope.launch {
            delay(150L)
            if (isVoipOrRecordingActive()) {
                enforceHighQualityA2dp()
                AudioStateRepository.refreshFromAudioManager(this@AudioGuardService)
            }
        }
    }

    /**
     * Core anti-HFP/SCO logic:
     * 1. Terminates Bluetooth SCO (`stopBluetoothSco` & `isBluetoothScoOn = false`).
     * 2. Scans `availableCommunicationDevices` for `TYPE_BLUETOOTH_A2DP` or `TYPE_BUILTIN_MIC`
     *    (strictly rejecting `TYPE_BLUETOOTH_SCO`) and calls `setCommunicationDevice(...)`.
     */
    private fun enforceHighQualityA2dp() {
        val wasScoActive = runCatching {
            @Suppress("DEPRECATION")
            audioManager.isBluetoothScoOn ||
                audioManager.communicationDevice?.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO
        }.getOrDefault(false)

        // Step 1: Explicitly tear down HFP/SCO
        runCatching {
            @Suppress("DEPRECATION")
            audioManager.stopBluetoothSco()
            @Suppress("DEPRECATION")
            audioManager.isBluetoothScoOn = false
        }

        // Step 2: Select non-SCO communication device (A2DP stereo or Built-in Mic)
        val availableDevices = runCatching {
            audioManager.availableCommunicationDevices
        }.getOrDefault(emptyList())

        val preferredDevice =
            availableDevices.firstOrNull { it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP }
                ?: availableDevices.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_MIC }

        if (preferredDevice != null && preferredDevice.type != AudioDeviceInfo.TYPE_BLUETOOTH_SCO) {
            runCatching {
                audioManager.setCommunicationDevice(preferredDevice)
            }.onFailure {
                Log.w(TAG, "setCommunicationDevice failed: ${it.message}")
            }
        } else if (wasScoActive) {
            // If OEM didn't expose A2DP/BUILTIN_MIC directly in availableCommunicationDevices,
            // ensure SCO is cleared so media/VoIP stays off HFP.
            val nonScoFallback = availableDevices.firstOrNull {
                it.type != AudioDeviceInfo.TYPE_BLUETOOTH_SCO &&
                    (it.type == AudioDeviceInfo.TYPE_BLE_HEADSET ||
                        it.type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
                        it.type == AudioDeviceInfo.TYPE_USB_HEADSET)
            }
            runCatching {
                if (nonScoFallback != null) {
                    audioManager.setCommunicationDevice(nonScoFallback)
                } else {
                    audioManager.clearCommunicationDevice()
                }
            }
        }

        if (wasScoActive) {
            val now = System.currentTimeMillis()
            if (now - lastScoBlockTimestampMs > 1200L) {
                lastScoBlockTimestampMs = now
                AudioStateRepository.incrementScoBlocked()
            }
        }
    }

    private fun stopProtectionAndSelf() {
        reenforceJob?.cancel()
        unregisterAudioMonitors()
        runCatching { audioManager.clearCommunicationDevice() }
        AudioStateRepository.setProtectionActive(false)
        AudioStateRepository.refreshFromAudioManager(this)
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun createNotificationChannel() {
        val manager = getSystemService(NotificationManager::class.java) ?: return
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.notif_channel_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = getString(R.string.notif_channel_desc)
            setShowBadge(false)
            setSound(null, null)
            enableVibration(false)
        }
        manager.createNotificationChannel(channel)
    }

    private fun buildNotification(isVoipActive: Boolean): Notification {
        val openAppIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, AudioGuardService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val contentText = if (isVoipActive) {
            getString(R.string.notif_text_voip)
        } else {
            getString(R.string.notif_text_normal)
        }

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification_audiomax)
            .setContentTitle(getString(R.string.notif_title))
            .setContentText(contentText)
            .setOngoing(true)
            .setSilent(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setContentIntent(openAppIntent)
            .addAction(0, getString(R.string.notif_action_stop), stopIntent)
            .build()
    }

    private fun updateNotification(isVoipActive: Boolean) {
        val hasNotifPerm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
        if (!hasNotifPerm) return
        val manager = getSystemService(NotificationManager::class.java) ?: return
        manager.notify(NOTIFICATION_ID, buildNotification(isVoipActive))
    }
}
