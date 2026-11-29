package com.pritagoras.volvio.ui

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AlarmOff
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material.icons.filled.WifiOff
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pritagoras.volvio.R
import com.pritagoras.volvio.data.AudioSource
import com.pritagoras.volvio.service.WatchPhase
import com.pritagoras.volvio.service.networkSettingsIntent
import com.pritagoras.volvio.ui.theme.LocalVolvioColors

@Composable
fun MainScreen(
    viewModel: MainViewModel,
    modifier: Modifier = Modifier
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val recoveryState by viewModel.recoveryState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    val extColors = LocalVolvioColors.current

    var hasNotificationPermission by remember {
        mutableStateOf(
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.POST_NOTIFICATIONS
                ) == PackageManager.PERMISSION_GRANTED
            } else {
                true
            }
        )
    }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        viewModel.refreshSystemStatus()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            hasNotificationPermission = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        }
    }

    // Set when the permission dialog was opened by the power button.
    var armAfterPermission by rememberSaveable { mutableStateOf(false) }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasNotificationPermission = granted
        if (armAfterPermission) {
            armAfterPermission = false
            viewModel.togglePower()
        }
    }

    // Recovery turns on even if denied: only its notifications are lost.
    val recoveryPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasNotificationPermission = granted
        viewModel.setRecoveryEnabled(true)
    }
    val onRecoveryToggle: (Boolean) -> Unit = { enabled ->
        if (enabled && !hasNotificationPermission &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
        ) {
            recoveryPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            viewModel.setRecoveryEnabled(enabled)
        }
    }
    val openNetworkSettings: () -> Unit = {
        runCatching { context.startActivity(networkSettingsIntent()) }
    }

    val audioPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            viewModel.onAudioFilePicked(uri)
        }
    }

    val ringtonePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            @Suppress("DEPRECATION")
            val pickedUri: Uri? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                result.data?.getParcelableExtra(
                    RingtoneManager.EXTRA_RINGTONE_PICKED_URI,
                    Uri::class.java
                )
            } else {
                result.data?.getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI)
            }
            viewModel.onRingtonePicked(pickedUri)
        }
    }

    LaunchedEffect(uiState.snackbarMessage) {
        val message = uiState.snackbarMessage
        if (message != null) {
            snackbarHostState.showSnackbar(message)
            viewModel.clearSnackbar()
        }
    }

    val backgroundBrush = Brush.verticalGradient(
        colors = listOf(extColors.canvasTop, extColors.canvasBottom)
    )

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .background(backgroundBrush),
        containerColor = Color.Transparent,
        contentWindowInsets = WindowInsets.safeDrawing,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) }
    ) { innerPadding ->
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            val isWideScreen = maxWidth >= 640.dp

            if (isWideScreen) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 24.dp, vertical = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(24.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .widthIn(max = 460.dp)
                            .verticalScroll(rememberScrollState()),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        HeaderBar(isWifiConnected = uiState.isWifiConnected)
                        Spacer(modifier = Modifier.height(20.dp))
                        PowerControlHero(
                            phase = uiState.phase,
                            onToggle = {
                                if (!hasNotificationPermission &&
                                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                                    uiState.phase == WatchPhase.IDLE
                                ) {
                                    armAfterPermission = true
                                    notificationPermissionLauncher.launch(
                                        Manifest.permission.POST_NOTIFICATIONS
                                    )
                                } else {
                                    viewModel.togglePower()
                                }
                            }
                        )
                    }

                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .widthIn(max = 460.dp)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        NightHorizonBanner(phase = uiState.phase)
                        TriggerSourcesCard(
                            useWifi = uiState.useWifi,
                            useCharger = uiState.useCharger,
                            enabled = uiState.phase == WatchPhase.IDLE,
                            onChange = viewModel::setSources
                        )
                        InternetRecoveryCard(
                            state = recoveryState,
                            onToggle = onRecoveryToggle,
                            onIntervalsChange = viewModel::setRecoveryIntervals,
                            onOpenNetworkSettings = openNetworkSettings
                        )
                        SongSelectorCard(
                            selectedTitle = uiState.selectedAudioTitle,
                            audioSource = uiState.audioSource,
                            isPreviewPlaying = uiState.isPreviewPlaying,
                            onPickSong = { audioPickerLauncher.launch(arrayOf("audio/*")) },
                            onPickRingtone = {
                                val intent = Intent(RingtoneManager.ACTION_RINGTONE_PICKER).apply {
                                    putExtra(
                                        RingtoneManager.EXTRA_RINGTONE_TYPE,
                                        RingtoneManager.TYPE_ALARM
                                    )
                                    putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false)
                                    putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true)
                                }
                                ringtonePickerLauncher.launch(intent)
                            },
                            onTogglePreview = viewModel::togglePreview
                        )
                        GuardrailBanners(
                            showNotificationPrompt = !hasNotificationPermission &&
                                Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU,
                            showLowVolumeWarning = uiState.isAlarmVolumeLow,
                            onRequestNotifications = {
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                    notificationPermissionLauncher.launch(
                                        Manifest.permission.POST_NOTIFICATIONS
                                    )
                                }
                            },
                            onAdjustVolume = viewModel::openAlarmVolumeControls
                        )
                    }
                }
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 20.dp, vertical = 16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = 520.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(20.dp)
                    ) {
                        HeaderBar(isWifiConnected = uiState.isWifiConnected)

                        NightHorizonBanner(phase = uiState.phase)

                        PowerControlHero(
                            phase = uiState.phase,
                            onToggle = {
                                if (!hasNotificationPermission &&
                                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                                    uiState.phase == WatchPhase.IDLE
                                ) {
                                    armAfterPermission = true
                                    notificationPermissionLauncher.launch(
                                        Manifest.permission.POST_NOTIFICATIONS
                                    )
                                } else {
                                    viewModel.togglePower()
                                }
                            }
                        )

                        TriggerSourcesCard(
                            useWifi = uiState.useWifi,
                            useCharger = uiState.useCharger,
                            enabled = uiState.phase == WatchPhase.IDLE,
                            onChange = viewModel::setSources
                        )

                        InternetRecoveryCard(
                            state = recoveryState,
                            onToggle = onRecoveryToggle,
                            onIntervalsChange = viewModel::setRecoveryIntervals,
                            onOpenNetworkSettings = openNetworkSettings
                        )

                        SongSelectorCard(
                            selectedTitle = uiState.selectedAudioTitle,
                            audioSource = uiState.audioSource,
                            isPreviewPlaying = uiState.isPreviewPlaying,
                            onPickSong = { audioPickerLauncher.launch(arrayOf("audio/*")) },
                            onPickRingtone = {
                                val intent = Intent(RingtoneManager.ACTION_RINGTONE_PICKER).apply {
                                    putExtra(
                                        RingtoneManager.EXTRA_RINGTONE_TYPE,
                                        RingtoneManager.TYPE_ALARM
                                    )
                                    putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false)
                                    putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true)
                                }
                                ringtonePickerLauncher.launch(intent)
                            },
                            onTogglePreview = viewModel::togglePreview
                        )

                        GuardrailBanners(
                            showNotificationPrompt = !hasNotificationPermission &&
                                Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU,
                            showLowVolumeWarning = uiState.isAlarmVolumeLow,
                            onRequestNotifications = {
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                    notificationPermissionLauncher.launch(
                                        Manifest.permission.POST_NOTIFICATIONS
                                    )
                                }
                            },
                            onAdjustVolume = viewModel::openAlarmVolumeControls
                        )

                        Spacer(modifier = Modifier.height(8.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun HeaderBar(isWifiConnected: Boolean) {
    val extColors = LocalVolvioColors.current
    val badgeColor by animateColorAsState(
        targetValue = if (isWifiConnected) {
            extColors.wifiConnected.copy(alpha = 0.14f)
        } else {
            MaterialTheme.colorScheme.surfaceVariant
        },
        animationSpec = tween(250),
        label = "wifi_badge_bg"
    )
    val contentColor by animateColorAsState(
        targetValue = if (isWifiConnected) {
            extColors.wifiConnected
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        },
        animationSpec = tween(250),
        label = "wifi_badge_fg"
    )

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column {
            Text(
                text = stringResource(R.string.app_name),
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onBackground
            )
            Text(
                text = stringResource(R.string.app_subtitle),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        Surface(
            color = badgeColor,
            shape = RoundedCornerShape(50),
            border = BorderStroke(
                width = 1.dp,
                color = if (isWifiConnected) {
                    extColors.wifiConnected.copy(alpha = 0.35f)
                } else {
                    extColors.cardBorder
                }
            ),
            modifier = Modifier.testTag("wifi_status_badge")
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = if (isWifiConnected) Icons.Filled.Wifi else Icons.Filled.WifiOff,
                    contentDescription = stringResource(R.string.cd_wifi_badge),
                    tint = contentColor,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = if (isWifiConnected) {
                        stringResource(R.string.wifi_connected)
                    } else {
                        stringResource(R.string.wifi_disconnected)
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = contentColor
                )
            }
        }
    }
}

@Composable
private fun NightHorizonBanner(phase: WatchPhase) {
    val extColors = LocalVolvioColors.current
    val borderColor by animateColorAsState(
        targetValue = when (phase) {
            WatchPhase.RINGING -> extColors.alarmGlow.copy(alpha = 0.7f)
            WatchPhase.WATCHING_OFFLINE, WatchPhase.WATCHING_ONLINE_WAIT_DROP ->
                extColors.activePulse.copy(alpha = 0.45f)
            WatchPhase.IDLE -> extColors.cardBorder
        },
        animationSpec = tween(300),
        label = "banner_border"
    )

    Card(
        shape = RoundedCornerShape(20.dp),
        border = BorderStroke(1.dp, borderColor),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier
            .fillMaxWidth()
            .height(116.dp)
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            Image(
                painter = painterResource(id = R.drawable.img_night_horizon_1795851771307),
                contentDescription = stringResource(R.string.cd_hero_illustration),
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.horizontalGradient(
                            colors = listOf(
                                extColors.canvasTop.copy(alpha = 0.86f),
                                extColors.canvasTop.copy(alpha = 0.35f),
                                extColors.canvasTop.copy(alpha = 0.72f)
                            )
                        )
                    )
            )
        }
    }
}

@Composable
private fun PowerControlHero(
    phase: WatchPhase,
    onToggle: () -> Unit
) {
    val extColors = LocalVolvioColors.current
    val isArmed = phase != WatchPhase.IDLE
    val isRinging = phase == WatchPhase.RINGING

    val infiniteTransition = rememberInfiniteTransition(label = "radar_pulse")
    val pulseProgress by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = if (isRinging) 1300 else 2400, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "pulse_progress"
    )

    val ringColor by animateColorAsState(
        targetValue = when (phase) {
            WatchPhase.RINGING -> extColors.alarmGlow
            WatchPhase.WATCHING_OFFLINE, WatchPhase.WATCHING_ONLINE_WAIT_DROP -> extColors.activePulse
            WatchPhase.IDLE -> extColors.cardBorder
        },
        animationSpec = tween(300),
        label = "ring_color"
    )

    val buttonContainerColor by animateColorAsState(
        targetValue = when (phase) {
            WatchPhase.RINGING -> extColors.alarmGlow
            WatchPhase.WATCHING_OFFLINE, WatchPhase.WATCHING_ONLINE_WAIT_DROP ->
                extColors.activeBeacon.copy(alpha = 0.28f)
            WatchPhase.IDLE -> MaterialTheme.colorScheme.surfaceVariant
        },
        animationSpec = tween(300),
        label = "button_bg"
    )

    val buttonBorderColor by animateColorAsState(
        targetValue = when (phase) {
            WatchPhase.RINGING -> extColors.alarmWarm
            WatchPhase.WATCHING_OFFLINE, WatchPhase.WATCHING_ONLINE_WAIT_DROP ->
                extColors.activePulse
            WatchPhase.IDLE -> extColors.cardBorder
        },
        animationSpec = tween(300),
        label = "button_border"
    )

    val buttonContentColor by animateColorAsState(
        targetValue = when (phase) {
            WatchPhase.RINGING -> extColors.canvasTop
            WatchPhase.WATCHING_OFFLINE, WatchPhase.WATCHING_ONLINE_WAIT_DROP ->
                MaterialTheme.colorScheme.onBackground
            WatchPhase.IDLE -> MaterialTheme.colorScheme.onSurfaceVariant
        },
        animationSpec = tween(300),
        label = "button_fg"
    )

    val buttonScale by animateFloatAsState(
        targetValue = if (isRinging) 1.04f else 1f,
        animationSpec = spring(dampingRatio = 0.55f, stiffness = 350f),
        label = "button_scale"
    )

    val powerCd = stringResource(R.string.cd_power_button)

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.size(236.dp)
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val maxRadius = size.minDimension / 2f
                val baseRadius = maxRadius * 0.68f

                if (isArmed) {
                    val ringCount = 2
                    for (i in 0 until ringCount) {
                        val phaseOffset = (pulseProgress + i * 0.5f) % 1f
                        val radius = baseRadius + (maxRadius - baseRadius) * phaseOffset
                        val alpha = (1f - phaseOffset) * if (isRinging) 0.55f else 0.35f
                        drawCircle(
                            color = ringColor.copy(alpha = alpha),
                            radius = radius,
                            style = Stroke(width = if (isRinging) 4.dp.toPx() else 2.5.dp.toPx())
                        )
                    }
                } else {
                    drawCircle(
                        color = ringColor.copy(alpha = 0.35f),
                        radius = maxRadius * 0.84f,
                        style = Stroke(width = 1.5.dp.toPx())
                    )
                }
            }

            Surface(
                shape = CircleShape,
                color = buttonContainerColor,
                border = BorderStroke(2.dp, buttonBorderColor),
                shadowElevation = if (isArmed) 14.dp else 4.dp,
                modifier = Modifier
                    .size(168.dp)
                    .scale(buttonScale)
                    .minimumInteractiveComponentSize()
                    .clip(CircleShape)
                    .clickable(
                        role = Role.Button,
                        onClick = onToggle
                    )
                    .semantics { contentDescription = powerCd }
                    .testTag("power_toggle_button")
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Icon(
                        imageVector = when (phase) {
                            WatchPhase.RINGING -> Icons.Filled.AlarmOff
                            WatchPhase.WATCHING_OFFLINE, WatchPhase.WATCHING_ONLINE_WAIT_DROP ->
                                Icons.Filled.PowerSettingsNew
                            WatchPhase.IDLE -> Icons.Filled.PowerSettingsNew
                        },
                        contentDescription = null,
                        tint = buttonContentColor,
                        modifier = Modifier.size(44.dp)
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = when (phase) {
                            WatchPhase.RINGING -> stringResource(R.string.action_stop_alarm)
                            WatchPhase.WATCHING_OFFLINE, WatchPhase.WATCHING_ONLINE_WAIT_DROP ->
                                stringResource(R.string.action_deactivate)
                            WatchPhase.IDLE -> stringResource(R.string.action_activate)
                        }.uppercase(),
                        style = MaterialTheme.typography.titleMedium,
                        color = buttonContentColor,
                        textAlign = TextAlign.Center
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        val statusTitle = when (phase) {
            WatchPhase.IDLE -> stringResource(R.string.status_idle_title)
            WatchPhase.WATCHING_OFFLINE -> stringResource(R.string.status_watching_offline_title)
            WatchPhase.WATCHING_ONLINE_WAIT_DROP -> stringResource(R.string.status_watching_online_title)
            WatchPhase.RINGING -> stringResource(R.string.status_ringing_title)
        }
        val statusSubtitle = when (phase) {
            WatchPhase.IDLE -> stringResource(R.string.status_idle_subtitle)
            WatchPhase.WATCHING_OFFLINE -> stringResource(R.string.status_watching_offline_subtitle)
            WatchPhase.WATCHING_ONLINE_WAIT_DROP ->
                stringResource(R.string.status_watching_online_subtitle)
            WatchPhase.RINGING -> stringResource(R.string.status_ringing_subtitle)
        }

        Text(
            text = statusTitle,
            style = MaterialTheme.typography.headlineSmall,
            color = when (phase) {
                WatchPhase.RINGING -> extColors.alarmWarm
                WatchPhase.WATCHING_OFFLINE, WatchPhase.WATCHING_ONLINE_WAIT_DROP ->
                    extColors.activePulse
                WatchPhase.IDLE -> MaterialTheme.colorScheme.onBackground
            },
            textAlign = TextAlign.Center,
            modifier = Modifier.testTag("watch_status_title")
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = statusSubtitle,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .padding(horizontal = 12.dp)
                .testTag("watch_status_subtitle")
        )
    }
}

@Composable
private fun SongSelectorCard(
    selectedTitle: String?,
    audioSource: AudioSource,
    isPreviewPlaying: Boolean,
    onPickSong: () -> Unit,
    onPickRingtone: () -> Unit,
    onTogglePreview: () -> Unit
) {
    val extColors = LocalVolvioColors.current
    val resolvedTitle = selectedTitle ?: stringResource(R.string.song_default_title)
    val sourceLabel = when (audioSource) {
        AudioSource.FILE -> stringResource(R.string.song_source_file)
        AudioSource.RINGTONE -> stringResource(R.string.song_source_ringtone)
        AudioSource.DEFAULT -> stringResource(R.string.song_source_default)
    }

    Card(
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, extColors.cardBorder),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("song_selector_card")
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = extColors.activePulse.copy(alpha = 0.14f),
                    modifier = Modifier.size(48.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Filled.MusicNote,
                            contentDescription = stringResource(R.string.cd_song_icon),
                            tint = extColors.activePulse,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                }

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.song_section_title),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = resolvedTitle,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = sourceLabel,
                        style = MaterialTheme.typography.labelMedium,
                        color = extColors.activePulse
                    )
                }

                FilledTonalButton(
                    onClick = onTogglePreview,
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = if (isPreviewPlaying) {
                            extColors.alarmGlow.copy(alpha = 0.22f)
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant
                        },
                        contentColor = if (isPreviewPlaying) {
                            extColors.alarmWarm
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        }
                    ),
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("test_sound_button")
                ) {
                    Icon(
                        imageVector = if (isPreviewPlaying) Icons.Filled.Stop else Icons.Filled.PlayArrow,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = if (isPreviewPlaying) {
                            stringResource(R.string.action_stop_test)
                        } else {
                            stringResource(R.string.action_test_sound)
                        },
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = onPickSong,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    ),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .weight(1f)
                        .minimumInteractiveComponentSize()
                        .testTag("pick_song_button")
                ) {
                    Icon(
                        imageVector = Icons.Filled.LibraryMusic,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.action_choose_song),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                OutlinedButton(
                    onClick = onPickRingtone,
                    border = BorderStroke(1.dp, extColors.cardBorder),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("pick_ringtone_button")
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Notifications,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.action_choose_ringtone),
                        maxLines = 1
                    )
                }
            }
        }
    }
}

@Composable
private fun GuardrailBanners(
    showNotificationPrompt: Boolean,
    showLowVolumeWarning: Boolean,
    onRequestNotifications: () -> Unit,
    onAdjustVolume: () -> Unit
) {
    val extColors = LocalVolvioColors.current

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        AnimatedVisibility(visible = showNotificationPrompt) {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(
                    containerColor = extColors.activePulse.copy(alpha = 0.1f)
                ),
                border = BorderStroke(1.dp, extColors.activePulse.copy(alpha = 0.35f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.NotificationsActive,
                        contentDescription = null,
                        tint = extColors.activePulse,
                        modifier = Modifier.size(22.dp)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.permission_notifications_title),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = stringResource(R.string.permission_notifications_desc),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    FilledTonalButton(
                        onClick = onRequestNotifications,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("grant_notifications_button")
                    ) {
                        Text(stringResource(R.string.permission_notifications_button))
                    }
                }
            }
        }

        AnimatedVisibility(visible = showLowVolumeWarning) {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(
                    containerColor = extColors.alarmGlow.copy(alpha = 0.12f)
                ),
                border = BorderStroke(1.dp, extColors.alarmGlow.copy(alpha = 0.4f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.VolumeUp,
                        contentDescription = null,
                        tint = extColors.alarmWarm,
                        modifier = Modifier.size(22.dp)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.alarm_volume_low_title),
                            style = MaterialTheme.typography.titleMedium,
                            color = extColors.alarmWarm
                        )
                        Text(
                            text = stringResource(R.string.alarm_volume_low_desc),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    FilledTonalButton(
                        onClick = onAdjustVolume,
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = extColors.alarmGlow.copy(alpha = 0.25f),
                            contentColor = extColors.alarmWarm
                        ),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("adjust_volume_button")
                    ) {
                        Text(stringResource(R.string.alarm_volume_adjust_button))
                    }
                }
            }
        }
    }
}

@Composable
private fun TriggerSourcesCard(
    useWifi: Boolean,
    useCharger: Boolean,
    enabled: Boolean,
    onChange: (useWifi: Boolean, useCharger: Boolean) -> Unit
) {
    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = stringResource(R.string.sources_title),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            // At least one source stays on.
            SourceRow(
                title = stringResource(R.string.source_wifi),
                description = stringResource(R.string.source_wifi_desc),
                checked = useWifi,
                enabled = enabled && (!useWifi || useCharger),
                onCheckedChange = { onChange(it, useCharger) }
            )
            SourceRow(
                title = stringResource(R.string.source_charger),
                description = stringResource(R.string.source_charger_desc),
                checked = useCharger,
                enabled = enabled && (!useCharger || useWifi),
                onCheckedChange = { onChange(useWifi, it) }
            )
        }
    }
}

@Composable
private fun SourceRow(
    title: String,
    description: String,
    checked: Boolean,
    enabled: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .toggleable(
                value = checked,
                enabled = enabled,
                role = Role.Switch,
                onValueChange = onCheckedChange
            )
            .padding(top = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = description,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(checked = checked, onCheckedChange = null, enabled = enabled)
    }
}
