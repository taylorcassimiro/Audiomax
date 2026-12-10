package com.example.audio

import android.Manifest
import android.bluetooth.BluetoothA2dp
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothCodecConfig
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.content.ContextCompat
import rikka.shizuku.Shizuku

/**
 * Optional Shizuku integration that inspects and requests the highest-quality
 * Bluetooth A2DP codec (LDAC / aptX HD / aptX / AAC, Stereo, max sample rate)
 * via safe reflection on [BluetoothA2dp].
 *
 * When Shizuku is not installed or unavailable, this manager safely reports
 * [ShizukuStatus.NATIVE_MODE] so AudioMax continues operating via native AudioManager APIs.
 */
class ShizukuCodecManager(private val context: Context) {

    companion object {
        private const val TAG = "ShizukuCodecManager"
        private const val SHIZUKU_MANAGER_PKG = "moe.shizuku.manager"
        const val REQUEST_CODE_SHIZUKU = 9401

        // AOSP BluetoothCodecConfig constants (stable across Android 12–16)
        private const val CODEC_SBC = 0
        private const val CODEC_AAC = 1
        private const val CODEC_APTX = 2
        private const val CODEC_APTX_HD = 3
        private const val CODEC_LDAC = 4
        private const val CODEC_OPUS = 6

        private const val CODEC_PRIORITY_HIGHEST = 1000000

        private const val SAMPLE_RATE_NONE = 0
        private const val SAMPLE_RATE_44100 = 0x1 shl 0
        private const val SAMPLE_RATE_48000 = 0x1 shl 1
        private const val SAMPLE_RATE_88200 = 0x1 shl 2
        private const val SAMPLE_RATE_96000 = 0x1 shl 3
        private const val SAMPLE_RATE_176400 = 0x1 shl 4
        private const val SAMPLE_RATE_192000 = 0x1 shl 5

        private const val BITS_PER_SAMPLE_NONE = 0
        private const val BITS_PER_SAMPLE_16 = 0x1 shl 0
        private const val BITS_PER_SAMPLE_24 = 0x1 shl 1
        private const val BITS_PER_SAMPLE_32 = 0x1 shl 2

        private const val CHANNEL_MODE_NONE = 0
        private const val CHANNEL_MODE_STEREO = 0x1 shl 1

        private val CODEC_PRIORITY = listOf(
            CODEC_LDAC,
            CODEC_APTX_HD,
            CODEC_OPUS,
            CODEC_APTX,
            CODEC_AAC,
            CODEC_SBC
        )

        private val SAMPLE_RATE_PRIORITY = listOf(
            SAMPLE_RATE_192000,
            SAMPLE_RATE_176400,
            SAMPLE_RATE_96000,
            SAMPLE_RATE_88200,
            SAMPLE_RATE_48000,
            SAMPLE_RATE_44100
        )

        private val BITS_PRIORITY = listOf(
            BITS_PER_SAMPLE_32,
            BITS_PER_SAMPLE_24,
            BITS_PER_SAMPLE_16
        )
    }

    private data class ReflectedCodecConfig(
        val codecType: Int,
        val sampleRate: Int,
        val bitsPerSample: Int,
        val channelMode: Int
    )

    private var a2dpProxy: BluetoothA2dp? = null
    private var isRegistered = false

    private val binderReceivedListener = Shizuku.OnBinderReceivedListener {
        refreshShizukuStatus()
        enforceMaxCodecIfAuthorized()
    }

    private val binderDeadListener = Shizuku.OnBinderDeadListener {
        refreshShizukuStatus()
    }

    private val permissionResultListener =
        Shizuku.OnRequestPermissionResultListener { requestCode, grantResult ->
            if (requestCode == REQUEST_CODE_SHIZUKU) {
                refreshShizukuStatus()
                if (grantResult == PackageManager.PERMISSION_GRANTED) {
                    enforceMaxCodecIfAuthorized()
                }
            }
        }

    private val profileListener = object : BluetoothProfile.ServiceListener {
        override fun onServiceConnected(profile: Int, proxy: BluetoothProfile?) {
            if (profile == BluetoothProfile.A2DP && proxy is BluetoothA2dp) {
                a2dpProxy = proxy
                enforceMaxCodecIfAuthorized()
            }
        }

        override fun onServiceDisconnected(profile: Int) {
            if (profile == BluetoothProfile.A2DP) {
                a2dpProxy = null
            }
        }
    }

    fun start() {
        if (!isRegistered) {
            runCatching {
                Shizuku.addBinderReceivedListenerSticky(binderReceivedListener)
                Shizuku.addBinderDeadListener(binderDeadListener)
                Shizuku.addRequestPermissionResultListener(permissionResultListener)
                isRegistered = true
            }
        }
        refreshShizukuStatus()
        bindA2dpProxyIfPermitted()
    }

    fun stop() {
        if (isRegistered) {
            runCatching {
                Shizuku.removeBinderReceivedListener(binderReceivedListener)
                Shizuku.removeBinderDeadListener(binderDeadListener)
                Shizuku.removeRequestPermissionResultListener(permissionResultListener)
            }
            isRegistered = false
        }
        releaseA2dpProxy()
    }

    fun refreshShizukuStatus(): ShizukuStatus {
        val status = computeShizukuStatus()
        AudioStateRepository.updateShizukuStatus(status)
        return status
    }

    fun requestShizukuPermission(): Boolean {
        return runCatching {
            if (!Shizuku.pingBinder()) return false
            if (Shizuku.isPreV11()) return false
            if (Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED) {
                refreshShizukuStatus()
                enforceMaxCodecIfAuthorized()
                return true
            }
            Shizuku.requestPermission(REQUEST_CODE_SHIZUKU)
            true
        }.getOrDefault(false)
    }

    fun bindA2dpProxyIfPermitted() {
        if (!hasBluetoothConnectPermission()) return
        if (a2dpProxy != null) return
        runCatching {
            val adapter = getBluetoothAdapter() ?: return
            if (adapter.isEnabled) {
                adapter.getProfileProxy(
                    context.applicationContext,
                    profileListener,
                    BluetoothProfile.A2DP
                )
            }
        }
    }

    /**
     * Reads current A2DP codec via safe reflection and, when Shizuku is active and authorized,
     * requests the highest available quality codec (LDAC / aptX HD / AAC, stereo, max sample rate).
     */
    fun enforceMaxCodecIfAuthorized(): CodecInfo {
        val shizukuStatus = refreshShizukuStatus()
        if (!hasBluetoothConnectPermission()) {
            return AudioStateRepository.state.value.codecInfo
        }
        if (a2dpProxy == null) {
            bindA2dpProxyIfPermitted()
            return AudioStateRepository.state.value.codecInfo
        }

        val proxy = a2dpProxy ?: return AudioStateRepository.state.value.codecInfo
        val activeDevice = resolveActiveA2dpDevice(proxy) ?: run {
            val emptyInfo = CodecInfo()
            AudioStateRepository.updateCodecInfo(emptyInfo)
            return emptyInfo
        }

        val currentStatusObj = readCodecStatusReflectively(proxy, activeDevice)
        val currentConfig = currentStatusObj?.let { extractCurrentCodecConfig(it) }
        var locked = false

        if (shizukuStatus == ShizukuStatus.ACTIVE && currentStatusObj != null) {
            val targetConfigObj = selectBestCodecConfigObj(currentStatusObj)
            if (targetConfigObj != null) {
                locked = applyCodecConfigReflectively(proxy, activeDevice, targetConfigObj)
            }
        }

        val updatedConfig = readCodecStatusReflectively(proxy, activeDevice)
            ?.let { extractCurrentCodecConfig(it) }
            ?: currentConfig

        val codecInfo = if (updatedConfig != null) {
            CodecInfo(
                codecName = codecTypeToLabel(updatedConfig.codecType),
                sampleRateLabel = sampleRateToLabel(updatedConfig.sampleRate),
                bitsPerSampleLabel = bitsPerSampleToLabel(updatedConfig.bitsPerSample),
                isStereo = (updatedConfig.channelMode and CHANNEL_MODE_STEREO) != 0,
                isMaxQualityLocked = locked || shizukuStatus == ShizukuStatus.ACTIVE
            )
        } else {
            CodecInfo(isMaxQualityLocked = locked)
        }

        AudioStateRepository.updateCodecInfo(codecInfo)
        return codecInfo
    }

    private fun computeShizukuStatus(): ShizukuStatus {
        val binderAlive = runCatching { Shizuku.pingBinder() }.getOrDefault(false)
        if (binderAlive) {
            val granted = runCatching {
                !Shizuku.isPreV11() &&
                    Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
            }.getOrDefault(false)
            return if (granted) ShizukuStatus.ACTIVE else ShizukuStatus.UNAUTHORIZED
        }

        val isInstalled = isShizukuAppInstalled()
        return if (isInstalled) ShizukuStatus.NOT_RUNNING else ShizukuStatus.NATIVE_MODE
    }

    private fun isShizukuAppInstalled(): Boolean {
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.packageManager.getPackageInfo(
                    SHIZUKU_MANAGER_PKG,
                    PackageManager.PackageInfoFlags.of(0)
                )
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.getPackageInfo(SHIZUKU_MANAGER_PKG, 0)
            }
            true
        }.getOrDefault(false)
    }

    private fun hasBluetoothConnectPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.BLUETOOTH_CONNECT
        ) == PackageManager.PERMISSION_GRANTED
    }

    private fun getBluetoothAdapter(): BluetoothAdapter? {
        return context.getSystemService(BluetoothManager::class.java)?.adapter
    }

    private fun releaseA2dpProxy() {
        val proxy = a2dpProxy ?: return
        runCatching {
            getBluetoothAdapter()?.closeProfileProxy(BluetoothProfile.A2DP, proxy)
        }
        a2dpProxy = null
    }

    @Suppress("MissingPermission")
    private fun resolveActiveA2dpDevice(proxy: BluetoothA2dp): BluetoothDevice? {
        val activeViaReflection = runCatching {
            val method = BluetoothA2dp::class.java.getMethod("getActiveDevice")
            method.invoke(proxy) as? BluetoothDevice
        }.getOrNull()

        if (activeViaReflection != null) return activeViaReflection

        return runCatching {
            proxy.connectedDevices.firstOrNull()
        }.getOrNull()
    }

    private fun readCodecStatusReflectively(
        proxy: BluetoothA2dp,
        device: BluetoothDevice
    ): Any? {
        return runCatching {
            val method = BluetoothA2dp::class.java.getMethod(
                "getCodecStatus",
                BluetoothDevice::class.java
            )
            method.invoke(proxy, device)
        }.onFailure {
            Log.d(TAG, "getCodecStatus unavailable: ${it.message}")
        }.getOrNull()
    }

    private fun extractCurrentCodecConfig(codecStatusObj: Any): ReflectedCodecConfig? {
        return runCatching {
            val configObj = codecStatusObj.javaClass
                .getMethod("getCodecConfig")
                .invoke(codecStatusObj) ?: return null
            parseCodecConfigObj(configObj)
        }.getOrNull()
    }

    private fun extractSelectableConfigs(codecStatusObj: Any): List<ReflectedCodecConfig> {
        return runCatching {
            val raw = codecStatusObj.javaClass
                .getMethod("getCodecsSelectableCapabilities")
                .invoke(codecStatusObj) ?: return emptyList()

            val items: List<Any> = when (raw) {
                is List<*> -> raw.filterNotNull()
                is Array<*> -> raw.filterNotNull()
                else -> emptyList()
            }
            items.mapNotNull { parseCodecConfigObj(it) }
        }.getOrDefault(emptyList())
    }

    private fun parseCodecConfigObj(configObj: Any): ReflectedCodecConfig? {
        return runCatching {
            val cls = configObj.javaClass
            val codecType = cls.getMethod("getCodecType").invoke(configObj) as Int
            val sampleRate = cls.getMethod("getSampleRate").invoke(configObj) as Int
            val bitsPerSample = cls.getMethod("getBitsPerSample").invoke(configObj) as Int
            val channelMode = cls.getMethod("getChannelMode").invoke(configObj) as Int
            ReflectedCodecConfig(
                codecType = codecType,
                sampleRate = sampleRate,
                bitsPerSample = bitsPerSample,
                channelMode = channelMode
            )
        }.getOrNull()
    }

    private fun selectBestCodecConfigObj(codecStatusObj: Any): Any? {
        val selectable = extractSelectableConfigs(codecStatusObj)
        if (selectable.isEmpty()) return null

        val bestCapability = CODEC_PRIORITY.firstNotNullOfOrNull { desiredCodec ->
            selectable.firstOrNull { it.codecType == desiredCodec }
        } ?: selectable.first()

        val bestSampleRate = SAMPLE_RATE_PRIORITY.firstOrNull { rate ->
            (bestCapability.sampleRate and rate) != 0
        } ?: SAMPLE_RATE_NONE

        val bestBits = BITS_PRIORITY.firstOrNull { bits ->
            (bestCapability.bitsPerSample and bits) != 0
        } ?: BITS_PER_SAMPLE_NONE

        val bestChannelMode =
            if ((bestCapability.channelMode and CHANNEL_MODE_STEREO) != 0) {
                CHANNEL_MODE_STEREO
            } else {
                CHANNEL_MODE_NONE
            }

        // LDAC codecSpecific1 = 1000 requests Highest Audio Quality (990/909 kbps)
        val codecSpecific1 = if (bestCapability.codecType == CODEC_LDAC) 1000L else 0L

        return buildCodecConfigReflectively(
            codecType = bestCapability.codecType,
            codecPriority = CODEC_PRIORITY_HIGHEST,
            sampleRate = bestSampleRate,
            bitsPerSample = bestBits,
            channelMode = bestChannelMode,
            codecSpecific1 = codecSpecific1
        )
    }

    private fun buildCodecConfigReflectively(
        codecType: Int,
        codecPriority: Int,
        sampleRate: Int,
        bitsPerSample: Int,
        channelMode: Int,
        codecSpecific1: Long
    ): Any? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val built = runCatching {
                BluetoothCodecConfig.Builder()
                    .setCodecType(codecType)
                    .setCodecPriority(codecPriority)
                    .setSampleRate(sampleRate)
                    .setBitsPerSample(bitsPerSample)
                    .setChannelMode(channelMode)
                    .setCodecSpecific1(codecSpecific1)
                    .build()
            }.getOrNull()
            if (built != null) return built
        }

        // Android 12 (API 31–32) reflective constructor fallback
        return runCatching {
            val codecClass = Class.forName("android.bluetooth.BluetoothCodecConfig")
            val ctor = codecClass.getDeclaredConstructor(
                Int::class.javaPrimitiveType,
                Int::class.javaPrimitiveType,
                Int::class.javaPrimitiveType,
                Int::class.javaPrimitiveType,
                Int::class.javaPrimitiveType,
                Long::class.javaPrimitiveType,
                Long::class.javaPrimitiveType,
                Long::class.javaPrimitiveType,
                Long::class.javaPrimitiveType
            )
            ctor.isAccessible = true
            ctor.newInstance(
                codecType,
                codecPriority,
                sampleRate,
                bitsPerSample,
                channelMode,
                codecSpecific1,
                0L,
                0L,
                0L
            )
        }.onFailure {
            Log.d(TAG, "BluetoothCodecConfig reflection constructor failed: ${it.message}")
        }.getOrNull()
    }

    private fun applyCodecConfigReflectively(
        proxy: BluetoothA2dp,
        device: BluetoothDevice,
        configObj: Any
    ): Boolean {
        return runCatching {
            val codecClass = Class.forName("android.bluetooth.BluetoothCodecConfig")
            val method = BluetoothA2dp::class.java.getMethod(
                "setCodecConfigPreference",
                BluetoothDevice::class.java,
                codecClass
            )
            method.invoke(proxy, device, configObj)
            true
        }.onFailure {
            Log.d(TAG, "setCodecConfigPreference failed: ${it.message}")
        }.getOrDefault(false)
    }

    private fun codecTypeToLabel(codecType: Int): String = when (codecType) {
        CODEC_LDAC -> "LDAC"
        CODEC_APTX_HD -> "aptX HD"
        CODEC_APTX -> "aptX"
        CODEC_AAC -> "AAC"
        CODEC_OPUS -> "Opus"
        CODEC_SBC -> "SBC"
        else -> "A2DP"
    }

    private fun sampleRateToLabel(sampleRate: Int): String? = when {
        (sampleRate and SAMPLE_RATE_192000) != 0 -> "192 kHz"
        (sampleRate and SAMPLE_RATE_176400) != 0 -> "176.4 kHz"
        (sampleRate and SAMPLE_RATE_96000) != 0 -> "96 kHz"
        (sampleRate and SAMPLE_RATE_88200) != 0 -> "88.2 kHz"
        (sampleRate and SAMPLE_RATE_48000) != 0 -> "48 kHz"
        (sampleRate and SAMPLE_RATE_44100) != 0 -> "44.1 kHz"
        else -> null
    }

    private fun bitsPerSampleToLabel(bits: Int): String? = when {
        (bits and BITS_PER_SAMPLE_32) != 0 -> "32-bit"
        (bits and BITS_PER_SAMPLE_24) != 0 -> "24-bit"
        (bits and BITS_PER_SAMPLE_16) != 0 -> "16-bit"
        else -> null
    }
}
