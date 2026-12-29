package pro.ox1ab.notefall.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import pro.ox1ab.notefall.R
import pro.ox1ab.notefall.update.UpdateStatus

/** Looking for a newer version, and installing it. */
@Composable
fun UpdateSettings() {
    val updates = App.updates
    val status = updates.status
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.updates), style = MaterialTheme.typography.titleMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton(
                onClick = { updates.check() },
                modifier = Modifier.height(48.dp),
                enabled = status != UpdateStatus.Checking && status !is UpdateStatus.Downloading,
            ) { Text(stringResource(R.string.update_check)) }
            when (status) {
                UpdateStatus.Idle -> Unit
                UpdateStatus.Checking -> Text(stringResource(R.string.update_checking))
                UpdateStatus.Current -> Text(stringResource(R.string.update_current))
                UpdateStatus.CheckFailed -> Text(stringResource(R.string.update_failed))
                is UpdateStatus.Downloading -> Text(stringResource(R.string.update_downloading, status.percent))
                is UpdateStatus.Available -> {
                    Text(stringResource(R.string.update_available, status.release.version.toString()))
                    // The installer must not come up over a song begun during the download.
                    Button(
                        onClick = { updates.install(status.release) { App.screen == Screen.SETTINGS } },
                        modifier = Modifier.height(48.dp),
                    ) { Text(stringResource(R.string.update_now)) }
                }
            }
        }
        when ((status as? UpdateStatus.Available)?.problem) {
            UpdateStatus.Problem.CHECK_FAILED -> Text(stringResource(R.string.update_failed))
            UpdateStatus.Problem.UPDATE_FAILED -> Text(stringResource(R.string.update_not_done))
            UpdateStatus.Problem.NOT_ALLOWED -> Text(stringResource(R.string.update_allow))
            null -> Unit
        }
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.update_auto))
            Switch(checked = updates.auto, onCheckedChange = { updates.auto = it })
        }
        Text(stringResource(R.string.update_auto_hint), style = MaterialTheme.typography.bodyMedium)
    }
}
