package com.example.audio

enum class AudioModeState {
    NORMAL,
    VOIP_CALL,
    CARRIER_CALL,
    RINGTONE,
    CALL_SCREENING
}

enum class ShizukuStatus {
    ACTIVE,
    UNAUTHORIZED,
    NOT_RUNNING,
    NATIVE_MODE
}

enum class OutputDeviceType {
    BLUETOOTH_A2DP,
    BLUETOOTH_LE_AUDIO,
    BLUETOOTH_SCO,
    WIRED_HEADSET,
    USB_AUDIO,
    SPEAKER,
    EARPIECE,
    DEFAULT
}

enum class MicDeviceType {
    INTERNAL,
    BLUETOOTH_SCO,
    WIRED,
    USB
}

data class OutputDeviceSummary(
    val type: OutputDeviceType = OutputDeviceType.DEFAULT,
    val deviceName: String? = null
)

data class MicrophoneSummary(
    val type: MicDeviceType = MicDeviceType.INTERNAL,
    val isRecordingActive: Boolean = false
)

data class CodecInfo(
    val codecName: String? = null,
    val sampleRateLabel: String? = null,
    val bitsPerSampleLabel: String? = null,
    val isStereo: Boolean = true,
    val isMaxQualityLocked: Boolean = false
)

data class AudioGuardState(
    val isProtectionActive: Boolean = false,
    val audioMode: AudioModeState = AudioModeState.NORMAL,
    val outputDevice: OutputDeviceSummary = OutputDeviceSummary(),
    val microphone: MicrophoneSummary = MicrophoneSummary(),
    val shizukuStatus: ShizukuStatus = ShizukuStatus.NATIVE_MODE,
    val codecInfo: CodecInfo = CodecInfo(),
    val scoBlockedCount: Int = 0
)

data class PermissionSnapshot(
    val hasBluetoothConnect: Boolean = false,
    val hasRecordAudio: Boolean = false,
    val hasPostNotifications: Boolean = true
) {
    val allGranted: Boolean
        get() = hasBluetoothConnect && hasRecordAudio && hasPostNotifications

    val hasCoreAudioPermissions: Boolean
        get() = hasBluetoothConnect || hasRecordAudio
}
