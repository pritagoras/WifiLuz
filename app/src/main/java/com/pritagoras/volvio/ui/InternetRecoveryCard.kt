package com.pritagoras.volvio.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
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
import com.pritagoras.volvio.service.InternetStatus
import com.pritagoras.volvio.ui.theme.LocalVolvioColors
import java.text.DateFormat
import java.util.Date

@Composable
fun InternetRecoveryCard(
    state: RecoveryUiState,
    onToggle: (Boolean) -> Unit
) {
    val extColors = LocalVolvioColors.current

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
                text = stringResource(
                    when (state.status) {
                        InternetStatus.DISCONNECTED -> R.string.net_status_disconnected
                        InternetStatus.NO_INTERNET -> R.string.net_status_no_internet
                        InternetStatus.ONLINE -> R.string.net_status_online
                    }
                ),
                style = MaterialTheme.typography.bodyLarge,
                color = when (state.status) {
                    InternetStatus.ONLINE -> extColors.wifiConnected
                    InternetStatus.NO_INTERNET -> extColors.alarmWarm
                    InternetStatus.DISCONNECTED -> MaterialTheme.colorScheme.onSurfaceVariant
                },
                modifier = Modifier.testTag("recovery_status")
            )

            Text(
                text = state.lastRecoveryAt?.let {
                    stringResource(
                        R.string.recovery_last,
                        DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT)
                            .format(Date(it))
                    )
                } ?: stringResource(R.string.recovery_last_never),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
