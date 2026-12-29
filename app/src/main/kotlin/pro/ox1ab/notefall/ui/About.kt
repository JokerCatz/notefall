package pro.ox1ab.notefall.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import pro.ox1ab.notefall.BuildConfig
import pro.ox1ab.notefall.R

private const val SOURCE_URL = "https://github.com/JokerCatz/notefall"
private const val APACHE_URL = "https://www.apache.org/licenses/LICENSE-2.0"

/** The version, the licence, where the source is and whom to thank. */
@Composable
fun About() {
    val context = LocalContext.current
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.about), style = MaterialTheme.typography.titleMedium)
        Text(stringResource(R.string.version, BuildConfig.VERSION_NAME))
        Text(stringResource(R.string.licence))
        Link(context, stringResource(R.string.source_code), SOURCE_URL)
        Text(stringResource(R.string.credits_code), style = MaterialTheme.typography.bodySmall)
        Text(stringResource(R.string.credits_other), style = MaterialTheme.typography.bodySmall)
        Link(context, stringResource(R.string.open_source_licences), APACHE_URL, stringResource(R.string.open_source_libraries))
    }
}

/** [title], and under it [note] and the address it opens. */
@Composable
private fun Link(context: Context, title: String, url: String, note: String? = null) {
    Column(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable { browse(context, url) }.padding(vertical = 4.dp)) {
        Text(title, color = MaterialTheme.colorScheme.primary)
        if (note != null) Text(note, style = MaterialTheme.typography.bodySmall)
        Text(url, style = MaterialTheme.typography.bodySmall)
    }
}

private fun browse(context: Context, url: String) {
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
    } catch (e: ActivityNotFoundException) {
        toast(context, R.string.no_browser)
    }
}
