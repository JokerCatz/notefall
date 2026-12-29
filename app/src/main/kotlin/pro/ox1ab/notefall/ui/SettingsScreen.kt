package pro.ox1ab.notefall.ui

import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import pro.ox1ab.notefall.BuildConfig
import pro.ox1ab.notefall.R

@Composable
fun SettingsScreen() {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        // The demo link stands in for the piano on an emulator.
        if (BuildConfig.DEBUG) {
            Text(stringResource(R.string.connection_kind), style = MaterialTheme.typography.titleMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for ((demo, label) in listOf(false to R.string.connection_bluetooth, true to R.string.connection_demo)) {
                    FilterChip(
                        selected = App.demo == demo,
                        onClick = { App.chooseDemo(demo) },
                        label = { Text(stringResource(label)) },
                        modifier = Modifier.height(48.dp),
                    )
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.usual_device), style = MaterialTheme.typography.titleMedium)
            val usual = App.usualDevice
            if (usual == null) {
                Text(stringResource(R.string.usual_none))
            } else {
                Text(usual.label)
                OutlinedButton(onClick = App::forgetUsualDevice, Modifier.height(48.dp)) { Text(stringResource(R.string.forget)) }
            }
        }
        Text(stringResource(R.string.usual_hint), style = MaterialTheme.typography.bodyMedium)
        Text(stringResource(R.string.scroll_speed, (App.scrollSpeed * 100).roundToInt()), style = MaterialTheme.typography.titleMedium)
        Text(stringResource(R.string.scroll_speed_hint), style = MaterialTheme.typography.bodyMedium)
        Slider(
            value = App.scrollSpeed,
            onValueChange = { App.scrollSpeed = it },
            valueRange = App.SCROLL_SPEEDS,
            modifier = Modifier.width(400.dp),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.count_in), style = MaterialTheme.typography.titleMedium)
            Switch(checked = App.countIn, onCheckedChange = { App.countIn = it })
        }
        Text(stringResource(R.string.count_in_hint), style = MaterialTheme.typography.bodyMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.keyboard_height), style = MaterialTheme.typography.titleMedium)
            for (size in KeyboardSize.entries) {
                FilterChip(
                    selected = App.keyboardSize == size,
                    onClick = { App.keyboardSize = size },
                    label = { Text(stringResource(size.label)) },
                    modifier = Modifier.height(48.dp),
                )
            }
        }
        Text(stringResource(R.string.keyboard_height_hint), style = MaterialTheme.typography.bodyMedium)
        LanguageChoice()
        UpdateSettings()
        About()
    }
}

private val LANGUAGE_NAMES = mapOf(
    Language.SYSTEM to R.string.language_system,
    Language.ENGLISH to R.string.language_english,
    Language.TRADITIONAL to R.string.language_traditional,
    Language.SIMPLIFIED to R.string.language_simplified,
)

@Composable
private fun LanguageChoice() {
    val activity = LocalActivity.current ?: return
    val current = AppLanguage.current(activity)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.language), style = MaterialTheme.typography.titleMedium)
        for ((language, name) in LANGUAGE_NAMES) {
            FilterChip(
                selected = current == language,
                onClick = { AppLanguage.choose(activity, language) },
                label = { Text(stringResource(name)) },
                modifier = Modifier.height(48.dp),
            )
        }
    }
}
