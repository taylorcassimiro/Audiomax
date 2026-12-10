package com.example.ui

import android.Manifest
import android.app.Application
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.audio.AudioGuardService
import com.example.audio.AudioGuardState
import com.example.audio.AudioStateRepository
import com.example.audio.PermissionSnapshot
import com.example.audio.ShizukuCodecManager
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class AudioMaxUiState(
    val guard: AudioGuardState = AudioGuardState(),
    val permissions: PermissionSnapshot = PermissionSnapshot()
)

class AudioMaxViewModel(application: Application) : AndroidViewModel(application) {

    private val shizukuCodecManager = ShizukuCodecManager(application.applicationContext)
    private val _permissions = MutableStateFlow(readPermissions())

    val uiState: StateFlow<AudioMaxUiState> = combine(
        AudioStateRepository.state,
        _permissions
    ) { guard, permissions ->
        AudioMaxUiState(guard = guard, permissions = permissions)
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = AudioMaxUiState(
            guard = AudioStateRepository.state.value,
            permissions = _permissions.value
        )
    )

    init {
        shizukuCodecManager.start()
        refreshAll()
        startLightweightTelemetryPoller()
    }

    override fun onCleared() {
        shizukuCodecManager.stop()
        super.onCleared()
    }

    fun refreshAll() {
        val ctx = getApplication<Application>()
        _permissions.value = readPermissions()
        AudioStateRepository.refreshFromAudioManager(ctx)
        shizukuCodecManager.refreshShizukuStatus()
        shizukuCodecManager.bindA2dpProxyIfPermitted()
        shizukuCodecManager.enforceMaxCodecIfAuthorized()
    }

    fun onPermissionsResult() {
        refreshAll()
    }

    fun toggleProtection(enable: Boolean) {
        val ctx = getApplication<Application>()
        if (enable) {
            AudioGuardService.start(ctx)
        } else {
            AudioGuardService.stop(ctx)
        }
        refreshAll()
    }

    fun requestShizukuAuthorization() {
        shizukuCodecManager.requestShizukuPermission()
    }

    fun forceMaxCodecNow() {
        val ctx = getApplication<Application>()
        shizukuCodecManager.enforceMaxCodecIfAuthorized()
        AudioGuardService.requestCodecRefresh(ctx)
    }

    fun requiredRuntimePermissions(): Array<String> {
        val list = mutableListOf(
            Manifest.permission.BLUETOOTH_CONNECT,
            Manifest.permission.RECORD_AUDIO
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            list.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        return list.toTypedArray()
    }

    private fun readPermissions(): PermissionSnapshot {
        val ctx = getApplication<Application>()
        val hasBt = ContextCompat.checkSelfPermission(
            ctx,
            Manifest.permission.BLUETOOTH_CONNECT
        ) == PackageManager.PERMISSION_GRANTED
        val hasMic = ContextCompat.checkSelfPermission(
            ctx,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        val hasNotif = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                ctx,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
        return PermissionSnapshot(
            hasBluetoothConnect = hasBt,
            hasRecordAudio = hasMic,
            hasPostNotifications = hasNotif
        )
    }

    /**
     * Periodically updates live AudioManager mode/device telemetry while UI is visible
     * even before the background guard service is started.
     */
    private fun startLightweightTelemetryPoller() {
        viewModelScope.launch {
            while (isActive) {
                delay(2_000L)
                AudioStateRepository.refreshFromAudioManager(getApplication())
            }
        }
    }
}
