package com.example.audio

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.AudioRecordingConfiguration
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Centralized state holder shared between [AudioGuardService] and the UI layer.
 * Reads live [AudioManager] routing and recording state on demand so real-time
 * telemetry is always accurate, both while the guard service is active and on standby.
 */
object AudioStateRepository {

    private val _state = MutableStateFlow(AudioGuardState())
    val state: StateFlow<AudioGuardState> = _state.asStateFlow()

    fun setProtectionActive(active: Boolean) {
        _state.update { it.copy(isProtectionActive = active) }
    }

    fun incrementScoBlocked() {
        _state.update { it.copy(scoBlockedCount = it.scoBlockedCount + 1) }
    }

    fun updateShizukuStatus(status: ShizukuStatus) {
        _state.update { it.copy(shizukuStatus = status) }
    }

    fun updateCodecInfo(codecInfo: CodecInfo) {
        _state.update { it.copy(codecInfo = codecInfo) }
    }

    fun refreshFromAudioManager(
        context: Context,
        recordingConfigsOverride: List<AudioRecordingConfiguration>? = null
    ) {
        val audioManager = context.getSystemService(AudioManager::class.java) ?: return
        val mode = mapAudioMode(audioManager.mode)
        val outputSummary = resolveActiveOutput(audioManager)
        val recordings = recordingConfigsOverride ?: runCatching {
            audioManager.activeRecordingConfigurations
        }.getOrDefault(emptyList())
        val micSummary = resolveActiveMicrophone(audioManager, recordings)

        _state.update { current ->
            current.copy(
                audioMode = mode,
                outputDevice = outputSummary,
                microphone = micSummary
            )
        }
    }

    fun mapAudioMode(mode: Int): AudioModeState = when (mode) {
        AudioManager.MODE_IN_COMMUNICATION -> AudioModeState.VOIP_CALL
        AudioManager.MODE_IN_CALL -> AudioModeState.CARRIER_CALL
        AudioManager.MODE_RINGTONE -> AudioModeState.RINGTONE
        AudioManager.MODE_CALL_SCREENING -> AudioModeState.CALL_SCREENING
        else -> AudioModeState.NORMAL
    }

    private fun resolveActiveOutput(audioManager: AudioManager): OutputDeviceSummary {
        val outputDevices = runCatching {
            audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).toList()
        }.getOrDefault(emptyList())

        val commDevice = runCatching { audioManager.communicationDevice }.getOrNull()
        val isInCallOrVoip = audioManager.mode == AudioManager.MODE_IN_COMMUNICATION ||
            audioManager.mode == AudioManager.MODE_IN_CALL

        // If SCO is actively forced by the system during a call, reflect it honestly.
        if (isInCallOrVoip && commDevice?.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO) {
            return OutputDeviceSummary(
                type = OutputDeviceType.BLUETOOTH_SCO,
                deviceName = commDevice.productName?.toString()?.takeIf { it.isNotBlank() }
            )
        }

        // Check connected Bluetooth A2DP stereo device first
        val a2dpDevice = outputDevices.firstOrNull {
            it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP
        }
        if (a2dpDevice != null) {
            return OutputDeviceSummary(
                type = OutputDeviceType.BLUETOOTH_A2DP,
                deviceName = a2dpDevice.productName?.toString()?.takeIf { it.isNotBlank() }
            )
        }

        val bleHeadset = outputDevices.firstOrNull {
            it.type == AudioDeviceInfo.TYPE_BLE_HEADSET || it.type == AudioDeviceInfo.TYPE_BLE_SPEAKER
        }
        if (bleHeadset != null) {
            return OutputDeviceSummary(
                type = OutputDeviceType.BLUETOOTH_LE_AUDIO,
                deviceName = bleHeadset.productName?.toString()?.takeIf { it.isNotBlank() }
            )
        }

        val wired = outputDevices.firstOrNull {
            it.type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
                it.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES
        }
        if (wired != null) {
            return OutputDeviceSummary(type = OutputDeviceType.WIRED_HEADSET)
        }

        val usb = outputDevices.firstOrNull {
            it.type == AudioDeviceInfo.TYPE_USB_HEADSET ||
                it.type == AudioDeviceInfo.TYPE_USB_DEVICE
        }
        if (usb != null) {
            return OutputDeviceSummary(
                type = OutputDeviceType.USB_AUDIO,
                deviceName = usb.productName?.toString()?.takeIf { it.isNotBlank() }
            )
        }

        if (isInCallOrVoip && commDevice?.type == AudioDeviceInfo.TYPE_BUILTIN_EARPIECE) {
            return OutputDeviceSummary(type = OutputDeviceType.EARPIECE)
        }

        if (outputDevices.any { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }) {
            return OutputDeviceSummary(type = OutputDeviceType.SPEAKER)
        }

        return OutputDeviceSummary(type = OutputDeviceType.DEFAULT)
    }

    private fun resolveActiveMicrophone(
        audioManager: AudioManager,
        recordings: List<AudioRecordingConfiguration>
    ): MicrophoneSummary {
        val isRecording = recordings.isNotEmpty()
        val activeRecDevice = recordings.firstOrNull()?.audioDevice
        val commDevice = runCatching { audioManager.communicationDevice }.getOrNull()

        val micType = when {
            activeRecDevice?.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> MicDeviceType.BLUETOOTH_SCO
            activeRecDevice?.type == AudioDeviceInfo.TYPE_WIRED_HEADSET -> MicDeviceType.WIRED
            activeRecDevice?.type == AudioDeviceInfo.TYPE_USB_HEADSET ||
                activeRecDevice?.type == AudioDeviceInfo.TYPE_USB_DEVICE -> MicDeviceType.USB
            activeRecDevice?.type == AudioDeviceInfo.TYPE_BUILTIN_MIC -> MicDeviceType.INTERNAL
            commDevice?.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> MicDeviceType.BLUETOOTH_SCO
            else -> MicDeviceType.INTERNAL
        }

        return MicrophoneSummary(
            type = micType,
            isRecordingActive = isRecording
        )
    }
}
