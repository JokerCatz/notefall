package pro.ox1ab.notefall.ui

import android.content.Context
import android.util.Log
import android.widget.Toast
import androidx.annotation.StringRes
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import pro.ox1ab.notefall.R
import pro.ox1ab.notefall.play.Role
import pro.ox1ab.notefall.play.Roles
import pro.ox1ab.notefall.record.Take
import pro.ox1ab.notefall.record.Takes
import pro.ox1ab.notefall.song.Arrangement
import pro.ox1ab.notefall.song.Song
import pro.ox1ab.notefall.song.inferHands

/** A take as the play screen shows it: the piano plays it all back. */
fun openedTake(song: Song, name: String) =
    OpenSong(Arrangement(song, inferHands(song)), name, Roles(Role.PIANO, Role.PIANO, Role.PIANO))

internal fun toast(context: Context, @StringRes text: Int, vararg args: Any) =
    Toast.makeText(context, AppLanguage.localized(context).getString(text, *args), Toast.LENGTH_LONG).show()

/** Runs a change to the takes' files; null, after saying [failure], when it did not work. */
internal fun <T> tryTakes(context: Context, @StringRes failure: Int, change: () -> T): T? = try {
    change()
} catch (e: Exception) {
    // Only the kind: the message can carry the take's name.
    Log.w("Takes", "a take operation failed: ${e.javaClass.simpleName}")
    toast(context, failure)
    null
}

/** Asks for a new name for [take]; [onDone] gets the take as renamed. */
@Composable
fun RenameTakeDialog(take: Take, onDone: (Take) -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current.applicationContext
    var name by remember(take) { mutableStateOf(take.name) }
    var bad by remember(take) { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.rename)) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = {
                    name = it
                    bad = false
                },
                singleLine = true,
                isError = bad,
                supportingText = if (bad) {
                    { Text(stringResource(if (Takes.isTooLong(name)) R.string.name_too_long else R.string.name_invalid)) }
                } else {
                    null
                },
            )
        },
        confirmButton = {
            TextButton(
                onClick = {
                    if (Takes.isValidName(name)) {
                        tryTakes(context, R.string.rename_failed) { App.takes.rename(take, name) }?.let(onDone)
                    } else {
                        bad = true
                    }
                },
            ) { Text(stringResource(R.string.ok)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
fun DeleteTakeDialog(take: Take, onDone: () -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current.applicationContext
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.delete_take_title)) },
        text = { Text(take.name) },
        confirmButton = {
            TextButton(
                onClick = { tryTakes(context, R.string.delete_failed) { App.takes.delete(take) }?.let { onDone() } },
            ) { Text(stringResource(R.string.delete)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
