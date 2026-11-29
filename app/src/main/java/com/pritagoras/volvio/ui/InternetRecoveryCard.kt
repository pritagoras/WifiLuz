package com.pritagoras.volvio.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.pritagoras.volvio.R
import com.pritagoras.volvio.service.InternetRecoveryEngine
import com.pritagoras.volvio.service.InternetStatus
import com.pritagoras.volvio.service.RecoveryPhase
import com.pritagoras.volvio.ui.theme.LocalVolvioColors
import java.text.DateFormat
import java.util.Date

private val CONFIRM_OPTIONS = listOf(15, 30, 60)
private val CHECK_OPTIONS = listOf(0, 5, 15, 30)

@Composable
fun InternetRecoveryCard(
    state: RecoveryUiState,
    onToggle: (Boolean) -> Unit,
    onIntervalsChange: (confirmSeconds: Int, checkMinutes: Int) -> Unit,
    onOpenNetworkSettings: () -> Unit
) {
    val extColors = LocalVolvioColors.current
    val statusColor = when (state.status) {
        InternetStatus.ONLINE -> extColors.wifiConnected
        InternetStatus.NO_INTERNET,
        InternetStatus.UNSTABLE,
        InternetStatus.CAPTIVE_PORTAL -> extColors.alarmWarm
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, extColors.cardBorder),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("internet_recovery_card")
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .toggleable(value = state.enabled, role = Role.Switch, onValueChange = onToggle)
                    .testTag("recovery_switch"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.recovery_title),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = stringResource(R.string.recovery_desc),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(checked = state.enabled, onCheckedChange = null)
            }

            Text(
                text = stringResource(statusText(state.status)),
                style = MaterialTheme.typography.bodyLarge,
                color = statusColor,
                modifier = Modifier.testTag("recovery_status")
            )
            DetailText(
                stringResource(
                    when (state.status) {
                        InternetStatus.ONLINE -> R.string.recovery_internet_yes
                        InternetStatus.UNKNOWN,
                        InternetStatus.CHECKING -> R.string.recovery_internet_unknown
                        // Unstable covers both moments, so follow the running recovery.
                        InternetStatus.UNSTABLE -> if (state.phase == RecoveryPhase.IDLE) {
                            R.string.recovery_internet_yes
                        } else {
                            R.string.recovery_internet_no
                        }
                        else -> R.string.recovery_internet_no
                    }
                )
            )

            if (state.enabled) {
                phaseText(state.phase)?.let { DetailText(stringResource(it)) }
                DetailText(
                    stringResource(
                        R.string.recovery_attempts,
                        state.attempts,
                        InternetRecoveryEngine.MAX_ATTEMPTS
                    )
                )
            }

            DetailText(
                state.lastRecoveryAt?.let {
                    stringResource(
                        R.string.recovery_last,
                        DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT)
                            .format(Date(it))
                    )
                } ?: stringResource(R.string.recovery_last_never)
            )

            if (state.status == InternetStatus.NO_INTERNET ||
                state.status == InternetStatus.UNSTABLE ||
                state.status == InternetStatus.CAPTIVE_PORTAL
            ) {
                OutlinedButton(
                    onClick = onOpenNetworkSettings,
                    border = BorderStroke(1.dp, extColors.cardBorder),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.testTag("network_settings_button")
                ) {
                    Text(stringResource(R.string.action_network_settings))
                }
            }

            if (state.enabled) {
                OptionRow(
                    label = stringResource(R.string.recovery_confirm_label),
                    options = CONFIRM_OPTIONS,
                    selected = state.confirmSeconds,
                    optionText = { stringResource(R.string.recovery_seconds, it) },
                    onSelect = { onIntervalsChange(it, state.checkMinutes) }
                )
                OptionRow(
                    label = stringResource(R.string.recovery_check_label),
                    options = CHECK_OPTIONS,
                    selected = state.checkMinutes,
                    optionText = {
                        if (it == 0) {
                            stringResource(R.string.recovery_events_only)
                        } else {
                            stringResource(R.string.recovery_minutes, it)
                        }
                    },
                    onSelect = { onIntervalsChange(state.confirmSeconds, it) }
                )
            }
        }
    }
}

@Composable
private fun DetailText(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun OptionRow(
    label: String,
    options: List<Int>,
    selected: Int,
    optionText: @Composable (Int) -> String,
    onSelect: (Int) -> Unit
) {
    Column {
        DetailText(label)
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            options.forEach { option ->
                val text = optionText(option)
                FilterChip(
                    selected = option == selected,
                    onClick = { onSelect(option) },
                    label = { Text(text) }
                )
            }
        }
    }
}

private fun statusText(status: InternetStatus): Int = when (status) {
    InternetStatus.UNKNOWN -> R.string.net_status_unknown
    InternetStatus.WIFI_OFF -> R.string.net_status_wifi_off
    InternetStatus.DISCONNECTED -> R.string.net_status_disconnected
    InternetStatus.LOCAL_ONLY -> R.string.net_status_local_only
    InternetStatus.CHECKING -> R.string.net_status_checking
    InternetStatus.NO_INTERNET -> R.string.net_status_no_internet
    InternetStatus.UNSTABLE -> R.string.net_status_unstable
    InternetStatus.CAPTIVE_PORTAL -> R.string.net_status_captive
    InternetStatus.ONLINE -> R.string.net_status_online
}

private fun phaseText(phase: RecoveryPhase): Int? = when (phase) {
    RecoveryPhase.IDLE -> null
    RecoveryPhase.CONFIRMING -> R.string.recovery_phase_confirming
    RecoveryPhase.ATTEMPTING -> R.string.recovery_phase_attempting
    RecoveryPhase.WAITING_RETRY -> R.string.recovery_phase_waiting
    RecoveryPhase.NEEDS_SIGN_IN -> R.string.recovery_phase_sign_in
    RecoveryPhase.EXHAUSTED -> R.string.recovery_phase_exhausted
}
