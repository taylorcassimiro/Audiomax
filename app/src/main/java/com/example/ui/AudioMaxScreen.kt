package com.example.ui

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BluetoothAudio
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.PhoneInTalk
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Speaker
import androidx.compose.material.icons.rounded.Usb
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.audio.AudioGuardState
import com.example.audio.AudioModeState
import com.example.audio.CodecInfo
import com.example.audio.MicDeviceType
import com.example.audio.OutputDeviceType
import com.example.audio.PermissionSnapshot
import com.example.audio.ShizukuStatus
import com.example.ui.theme.AudioMaxMonoStyle
import com.example.ui.theme.HiFiCyan
import com.example.ui.theme.HiFiCyanContainer
import com.example.ui.theme.HiFiEmerald
import com.example.ui.theme.HiFiEmeraldContainer
import com.example.ui.theme.InkMuted
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.ObsidianOutline
import com.example.ui.theme.ObsidianOutlineSubtle
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.ObsidianSurfaceElevated
import com.example.ui.theme.ScoAlertCoral
import com.example.ui.theme.VoipAmber

@Composable
fun AudioMaxScreen(
    viewModel: AudioMaxViewModel
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val lifecycleOwner = LocalLifecycleOwner.current

    val permissionsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) {
        viewModel.onPermissionsResult()
    }

    // Refresh permissions and live audio status whenever returning to the app
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.refreshAll()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val isProtected = uiState.guard.isProtectionActive
    val ambientGlowColor by animateColorAsState(
        targetValue = if (isProtected) HiFiEmerald.copy(alpha = 0.14f) else HiFiCyan.copy(alpha = 0.06f),
        animationSpec = tween(durationMillis = 500),
        label = "ambientGlow"
    )

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = ObsidianBg,
        contentWindowInsets = WindowInsets.safeDrawing
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .drawBehind {
                    drawRect(color = ObsidianBg)
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(ambientGlowColor, Color.Transparent),
                            center = Offset(size.width * 0.5f, size.height * 0.24f),
                            radius = size.width * 0.85f
                        ),
                        radius = size.width * 0.85f,
                        center = Offset(size.width * 0.5f, size.height * 0.24f)
                    )
                }
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 600.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp)
            ) {
                TopHeader(
                    isProtected = isProtected,
                    shizukuStatus = uiState.guard.shizukuStatus
                )

                HeroProtectionControl(
                    isProtected = isProtected,
                    onToggle = { target ->
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        if (target && !uiState.permissions.hasCoreAudioPermissions) {
                            permissionsLauncher.launch(viewModel.requiredRuntimePermissions())
                        }
                        viewModel.toggleProtection(target)
                    }
                )

                RealtimeStatusCard(
                    state = uiState.guard,
                    onAuthorizeShizuku = { viewModel.requestShizukuAuthorization() },
                    onForceCodec = {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        viewModel.forceMaxCodecNow()
                    }
                )

                PermissionsCard(
                    permissions = uiState.permissions,
                    onRequestPermissions = {
                        permissionsLauncher.launch(viewModel.requiredRuntimePermissions())
                    },
                    onOpenSettings = {
                        val intent = Intent(
                            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            Uri.fromParts("package", context.packageName, null)
                        )
                        context.startActivity(intent)
                    }
                )

                Spacer(modifier = Modifier.height(8.dp))
            }
        }
    }
}

@Composable
private fun TopHeader(
    isProtected: Boolean,
    shizukuStatus: ShizukuStatus
) {
    val infiniteTransition = rememberInfiniteTransition(label = "statusPulse")
    val dotAlpha by infiniteTransition.animateFloat(
        initialValue = 0.4f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(900, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulseAlpha"
    )

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.GraphicEq,
                    contentDescription = null,
                    tint = if (isProtected) HiFiEmerald else HiFiCyan,
                    modifier = Modifier.size(24.dp)
                )
                Text(
                    text = stringResource(R.string.app_name),
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onBackground
                )
            }
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = stringResource(R.string.app_tagline),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        val badgeColor = if (isProtected) HiFiEmerald else InkMuted
        val badgeBg = if (isProtected) HiFiEmeraldContainer else ObsidianSurfaceElevated
        Surface(
            shape = CircleShape,
            color = badgeBg,
            border = BorderStroke(
                width = 1.dp,
                color = if (isProtected) HiFiEmerald.copy(alpha = 0.45f) else ObsidianOutline
            )
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(
                            if (isProtected) HiFiEmerald.copy(alpha = dotAlpha) else InkMuted
                        )
                )
                Text(
                    text = if (isProtected) {
                        stringResource(R.string.status_active)
                    } else {
                        stringResource(R.string.status_standby)
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = badgeColor
                )
                if (shizukuStatus == ShizukuStatus.ACTIVE) {
                    Icon(
                        imageVector = Icons.Rounded.Bolt,
                        contentDescription = null,
                        tint = HiFiCyan,
                        modifier = Modifier.size(13.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun HeroProtectionControl(
    isProtected: Boolean,
    onToggle: (Boolean) -> Unit
) {
    val toggleContentDesc = stringResource(R.string.cd_toggle_protection)

    val borderColor by animateColorAsState(
        targetValue = if (isProtected) HiFiEmerald.copy(alpha = 0.6f) else ObsidianOutline,
        animationSpec = tween(300),
        label = "heroBorder"
    )

    val ringScale by animateFloatAsState(
        targetValue = if (isProtected) 1f else 0.94f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMediumLow
        ),
        label = "heroScale"
    )

    val infiniteTransition = rememberInfiniteTransition(label = "wavePulse")
    val waveProgress by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(2200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "waveProgress"
    )

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("toggle_protection_button")
            .semantics { contentDescription = toggleContentDesc }
            .clip(MaterialTheme.shapes.extraLarge)
            .clickable(
                role = Role.Switch,
                onClick = { onToggle(!isProtected) }
            ),
        shape = MaterialTheme.shapes.extraLarge,
        color = ObsidianSurface,
        border = BorderStroke(1.2.dp, borderColor),
        tonalElevation = 2.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    brush = Brush.verticalGradient(
                        colors = if (isProtected) {
                            listOf(
                                HiFiEmerald.copy(alpha = 0.12f),
                                ObsidianSurface
                            )
                        } else {
                            listOf(
                                ObsidianSurfaceElevated.copy(alpha = 0.6f),
                                ObsidianSurface
                            )
                        }
                    )
                )
                .padding(horizontal = 24.dp, vertical = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Tactile Circular Acoustic Power Core
            Box(
                modifier = Modifier.size(132.dp),
                contentAlignment = Alignment.Center
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val center = Offset(size.width / 2f, size.height / 2f)
                    val maxRadius = size.minDimension / 2f

                    if (isProtected) {
                        val pulseRadius = maxRadius * (0.64f + 0.36f * waveProgress)
                        val pulseAlpha = (1f - waveProgress) * 0.45f
                        drawCircle(
                            color = HiFiEmerald.copy(alpha = pulseAlpha),
                            radius = pulseRadius,
                            center = center,
                            style = Stroke(width = 2.dp.toPx())
                        )
                    }

                    // Outer precision ring
                    drawCircle(
                        color = if (isProtected) {
                            HiFiEmerald.copy(alpha = 0.25f)
                        } else {
                            ObsidianOutline
                        },
                        radius = maxRadius * 0.84f * ringScale,
                        center = center,
                        style = Stroke(width = 1.5.dp.toPx())
                    )
                }

                Box(
                    modifier = Modifier
                        .size(88.dp)
                        .clip(CircleShape)
                        .background(
                            brush = if (isProtected) {
                                Brush.linearGradient(
                                    colors = listOf(HiFiEmerald, HiFiCyan)
                                )
                            } else {
                                Brush.linearGradient(
                                    colors = listOf(ObsidianSurfaceElevated, ObsidianOutlineSubtle)
                                )
                            }
                        )
                        .border(
                            width = 1.5.dp,
                            color = if (isProtected) {
                                Color.White.copy(alpha = 0.28f)
                            } else {
                                ObsidianOutline
                            },
                            shape = CircleShape
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (isProtected) Icons.Rounded.Shield else Icons.Rounded.PowerSettingsNew,
                        contentDescription = null,
                        tint = if (isProtected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(40.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(20.dp))

            Text(
                text = if (isProtected) {
                    stringResource(R.string.action_protection_active)
                } else {
                    stringResource(R.string.action_enable_protection)
                },
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onSurface,
                fontWeight = FontWeight.Bold
            )

            Spacer(modifier = Modifier.height(6.dp))

            Text(
                text = if (isProtected) {
                    stringResource(R.string.action_protection_hint_on)
                } else {
                    stringResource(R.string.action_protection_hint_off)
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(modifier = Modifier.height(18.dp))

            // Material 3 Switch synchronized with the hero toggle
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = if (isProtected) "A2DP ESTÉREO TRAVADO" else "DESATIVADO",
                    style = AudioMaxMonoStyle,
                    color = if (isProtected) HiFiEmerald else InkMuted
                )
                Switch(
                    checked = isProtected,
                    onCheckedChange = onToggle,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("protection_switch"),
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                        checkedTrackColor = HiFiEmerald,
                        checkedBorderColor = HiFiEmerald,
                        uncheckedThumbColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        uncheckedTrackColor = ObsidianSurfaceElevated,
                        uncheckedBorderColor = ObsidianOutline
                    )
                )
            }
        }
    }
}

@Composable
private fun RealtimeStatusCard(
    state: AudioGuardState,
    onAuthorizeShizuku: () -> Unit,
    onForceCodec: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("realtime_status_card"),
        shape = MaterialTheme.shapes.large,
        color = ObsidianSurface,
        border = BorderStroke(1.dp, ObsidianOutlineSubtle)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.card_status_title),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )

                if (state.scoBlockedCount > 0) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = HiFiEmeraldContainer
                    ) {
                        Text(
                            text = "${stringResource(R.string.label_sco_blocked)}: ${state.scoBlockedCount}",
                            style = AudioMaxMonoStyle,
                            color = HiFiEmerald,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }
            }

            HorizontalDivider(color = ObsidianOutlineSubtle)

            // 1. Modo atual
            val (modeLabel, modeAccent, modeIcon) = when (state.audioMode) {
                AudioModeState.NORMAL -> Triple(
                    stringResource(R.string.mode_normal),
                    HiFiEmerald,
                    Icons.Rounded.GraphicEq
                )

                AudioModeState.VOIP_CALL -> Triple(
                    stringResource(R.string.mode_voip),
                    VoipAmber,
                    Icons.Rounded.PhoneInTalk
                )

                AudioModeState.CARRIER_CALL -> Triple(
                    stringResource(R.string.mode_carrier),
                    HiFiCyan,
                    Icons.Rounded.Call
                )

                AudioModeState.RINGTONE -> Triple(
                    stringResource(R.string.mode_ringtone),
                    VoipAmber,
                    Icons.Rounded.NotificationsActive
                )

                AudioModeState.CALL_SCREENING -> Triple(
                    stringResource(R.string.mode_screening),
                    HiFiCyan,
                    Icons.Rounded.Security
                )
            }

            TelemetryRow(
                icon = modeIcon,
                iconTint = modeAccent,
                iconDescription = stringResource(R.string.cd_mode_icon),
                label = stringResource(R.string.label_current_mode),
                value = modeLabel,
                valueColor = if (state.audioMode == AudioModeState.VOIP_CALL) VoipAmber else MaterialTheme.colorScheme.onSurface
            )

            HorizontalDivider(color = ObsidianOutlineSubtle)

            // 2. Dispositivo de saída ativo
            val outputLabel = when (state.outputDevice.type) {
                OutputDeviceType.BLUETOOTH_A2DP -> {
                    val name = state.outputDevice.deviceName
                    if (name != null) {
                        stringResource(R.string.device_bt_a2dp_named, name)
                    } else {
                        stringResource(R.string.device_bt_a2dp_stereo)
                    }
                }

                OutputDeviceType.BLUETOOTH_LE_AUDIO -> stringResource(R.string.device_bt_le_audio)
                OutputDeviceType.BLUETOOTH_SCO -> stringResource(R.string.device_bt_sco)
                OutputDeviceType.WIRED_HEADSET -> stringResource(R.string.device_wired_headset)
                OutputDeviceType.USB_AUDIO -> stringResource(R.string.device_usb_audio)
                OutputDeviceType.SPEAKER -> stringResource(R.string.device_speaker)
                OutputDeviceType.EARPIECE -> stringResource(R.string.device_earpiece)
                OutputDeviceType.DEFAULT -> stringResource(R.string.device_default_output)
            }

            val (outputIcon, outputTint) = when (state.outputDevice.type) {
                OutputDeviceType.BLUETOOTH_A2DP,
                OutputDeviceType.BLUETOOTH_LE_AUDIO -> Icons.Rounded.BluetoothAudio to HiFiEmerald
                OutputDeviceType.BLUETOOTH_SCO -> Icons.Rounded.WarningAmber to ScoAlertCoral
                OutputDeviceType.WIRED_HEADSET -> Icons.Rounded.Headphones to HiFiCyan
                OutputDeviceType.USB_AUDIO -> Icons.Rounded.Usb to HiFiCyan
                else -> Icons.Rounded.Speaker to MaterialTheme.colorScheme.onSurfaceVariant
            }

            TelemetryRow(
                icon = outputIcon,
                iconTint = outputTint,
                iconDescription = stringResource(R.string.cd_output_icon),
                label = stringResource(R.string.label_active_output),
                value = outputLabel,
                valueColor = if (state.outputDevice.type == OutputDeviceType.BLUETOOTH_SCO) {
                    ScoAlertCoral
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
                supportingBadge = formatCodecBadge(state.codecInfo)
            )

            HorizontalDivider(color = ObsidianOutlineSubtle)

            // 3. Microfone ativo
            val micLabel = when (state.microphone.type) {
                MicDeviceType.INTERNAL -> if (state.microphone.isRecordingActive) {
                    stringResource(R.string.mic_internal_recording)
                } else {
                    stringResource(R.string.mic_internal)
                }

                MicDeviceType.BLUETOOTH_SCO -> stringResource(R.string.mic_bt_sco)
                MicDeviceType.WIRED -> stringResource(R.string.mic_wired)
                MicDeviceType.USB -> stringResource(R.string.mic_usb)
            }

            val micTint = when {
                state.microphone.type == MicDeviceType.BLUETOOTH_SCO -> ScoAlertCoral
                state.microphone.isRecordingActive -> HiFiEmerald
                else -> HiFiCyan
            }

            TelemetryRow(
                icon = Icons.Rounded.Mic,
                iconTint = micTint,
                iconDescription = stringResource(R.string.cd_mic_icon),
                label = stringResource(R.string.label_active_mic),
                value = micLabel,
                valueColor = if (state.microphone.type == MicDeviceType.BLUETOOTH_SCO) {
                    ScoAlertCoral
                } else {
                    MaterialTheme.colorScheme.onSurface
                }
            )

            HorizontalDivider(color = ObsidianOutlineSubtle)

            // 4. Status do Shizuku
            val (shizukuLabel, shizukuTint) = when (state.shizukuStatus) {
                ShizukuStatus.ACTIVE -> stringResource(R.string.shizuku_active) to HiFiCyan
                ShizukuStatus.UNAUTHORIZED -> stringResource(R.string.shizuku_unauthorized) to VoipAmber
                ShizukuStatus.NOT_RUNNING -> stringResource(R.string.shizuku_not_running) to MaterialTheme.colorScheme.onSurfaceVariant
                ShizukuStatus.NATIVE_MODE -> stringResource(R.string.shizuku_native) to MaterialTheme.colorScheme.onSurfaceVariant
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Box(modifier = Modifier.weight(1f)) {
                    TelemetryRow(
                        icon = if (state.shizukuStatus == ShizukuStatus.ACTIVE) {
                            Icons.Rounded.Lock
                        } else {
                            Icons.Rounded.Bolt
                        },
                        iconTint = shizukuTint,
                        iconDescription = stringResource(R.string.cd_shizuku_icon),
                        label = stringResource(R.string.label_shizuku_status),
                        value = shizukuLabel,
                        valueColor = if (state.shizukuStatus == ShizukuStatus.ACTIVE) {
                            HiFiCyan
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        }
                    )
                }

                when (state.shizukuStatus) {
                    ShizukuStatus.UNAUTHORIZED -> {
                        OutlinedButton(
                            onClick = onAuthorizeShizuku,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("authorize_shizuku_button"),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            border = BorderStroke(1.dp, VoipAmber.copy(alpha = 0.6f))
                        ) {
                            Text(
                                text = stringResource(R.string.action_authorize_shizuku),
                                style = MaterialTheme.typography.labelLarge,
                                color = VoipAmber
                            )
                        }
                    }

                    ShizukuStatus.ACTIVE -> {
                        TextButton(
                            onClick = onForceCodec,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("force_max_codec_button"),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.action_force_max_codec),
                                style = MaterialTheme.typography.labelLarge,
                                color = HiFiCyan
                            )
                        }
                    }

                    else -> Unit
                }
            }
        }
    }
}

@Composable
private fun TelemetryRow(
    icon: ImageVector,
    iconTint: Color,
    iconDescription: String,
    label: String,
    value: String,
    valueColor: Color,
    supportingBadge: String? = null
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(iconTint.copy(alpha = 0.12f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = iconDescription,
                tint = iconTint,
                modifier = Modifier.size(20.dp)
            )
        }

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium,
                color = valueColor,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            if (supportingBadge != null) {
                Spacer(modifier = Modifier.height(3.dp))
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = HiFiCyanContainer
                ) {
                    Text(
                        text = supportingBadge,
                        style = AudioMaxMonoStyle,
                        color = HiFiCyan,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun PermissionsCard(
    permissions: PermissionSnapshot,
    onRequestPermissions: () -> Unit,
    onOpenSettings: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("permissions_card"),
        shape = MaterialTheme.shapes.large,
        color = ObsidianSurface,
        border = BorderStroke(
            width = 1.dp,
            color = if (permissions.allGranted) {
                HiFiEmerald.copy(alpha = 0.25f)
            } else {
                VoipAmber.copy(alpha = 0.35f)
            }
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (permissions.allGranted) {
                        stringResource(R.string.permissions_all_granted)
                    } else {
                        stringResource(R.string.permissions_title)
                    },
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )

                Icon(
                    imageVector = if (permissions.allGranted) {
                        Icons.Rounded.CheckCircle
                    } else {
                        Icons.Rounded.WarningAmber
                    },
                    contentDescription = stringResource(R.string.cd_permission_status),
                    tint = if (permissions.allGranted) HiFiEmerald else VoipAmber,
                    modifier = Modifier.size(20.dp)
                )
            }

            // Status chips for BLUETOOTH_CONNECT, RECORD_AUDIO, POST_NOTIFICATIONS
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                PermissionChip(
                    label = stringResource(R.string.perm_bluetooth),
                    granted = permissions.hasBluetoothConnect,
                    modifier = Modifier.weight(1f)
                )
                PermissionChip(
                    label = stringResource(R.string.perm_microphone),
                    granted = permissions.hasRecordAudio,
                    modifier = Modifier.weight(1f)
                )
                PermissionChip(
                    label = stringResource(R.string.perm_notifications),
                    granted = permissions.hasPostNotifications,
                    modifier = Modifier.weight(1f)
                )
            }

            AnimatedVisibility(visible = !permissions.allGranted) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        text = stringResource(R.string.permissions_missing_desc),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Button(
                            onClick = onRequestPermissions,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("grant_permissions_button"),
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = HiFiEmerald,
                                contentColor = MaterialTheme.colorScheme.onPrimary
                            )
                        ) {
                            Text(
                                text = stringResource(R.string.action_grant_permissions),
                                style = MaterialTheme.typography.labelLarge
                            )
                        }

                        OutlinedButton(
                            onClick = onOpenSettings,
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("open_settings_button"),
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, ObsidianOutline)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Settings,
                                contentDescription = stringResource(R.string.action_open_settings),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PermissionChip(
    label: String,
    granted: Boolean,
    modifier: Modifier = Modifier
) {
    val accent = if (granted) HiFiEmerald else VoipAmber
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(10.dp),
        color = accent.copy(alpha = 0.1f),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.25f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(accent)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

private fun formatCodecBadge(codecInfo: CodecInfo): String? {
    val name = codecInfo.codecName ?: return null
    val parts = buildList {
        add(name)
        codecInfo.sampleRateLabel?.let { add(it) }
        codecInfo.bitsPerSampleLabel?.let { add(it) }
        if (codecInfo.isStereo) add("Estéreo")
    }
    return parts.joinToString(" • ")
}
