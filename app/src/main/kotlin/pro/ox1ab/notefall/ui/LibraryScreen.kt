package pro.ox1ab.notefall.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import pro.ox1ab.notefall.BuildConfig
import pro.ox1ab.notefall.R
import pro.ox1ab.notefall.library.Entry
import pro.ox1ab.notefall.library.Length
import pro.ox1ab.notefall.library.Pack
import pro.ox1ab.notefall.library.Sort
import pro.ox1ab.notefall.library.filtered
import pro.ox1ab.notefall.library.matching
import pro.ox1ab.notefall.library.resolve

private const val RECENT_TAB = "recent"
private const val FAVOURITE_TAB = "favourites"
private const val TAKES_TAB = "takes"
private const val PACK_TAB = "pack:"
private const val TYPING_PAUSE_MS = 150L

private val CATEGORY_NAMES = mapOf(
    "classical" to R.string.category_classical,
    "baroque" to R.string.category_baroque,
    "romantic" to R.string.category_romantic,
    "modern" to R.string.category_modern,
    "etude" to R.string.category_etude,
    "game" to R.string.category_game,
    "anime" to R.string.category_anime,
    "ghibli" to R.string.category_ghibli,
    "pop" to R.string.category_pop,
    "cpop" to R.string.category_cpop,
    "film" to R.string.category_film,
    "folk" to R.string.category_folk,
    "jazz" to R.string.category_jazz,
    "children" to R.string.category_children,
    "christmas" to R.string.category_christmas,
    "other" to R.string.category_other,
)

private val LENGTH_NAMES = listOf(
    Length.ANY to R.string.length_any,
    Length.SHORT to R.string.length_short,
    Length.MEDIUM to R.string.length_medium,
    Length.LONG to R.string.length_long,
)

private val SORT_NAMES = listOf(
    null to R.string.sort_default,
    Sort.TITLE to R.string.sort_title,
    Sort.DIFFICULTY to R.string.sort_difficulty,
    Sort.DURATION to R.string.sort_duration,
)

/** What the rows shown were made from. */
private data class Wanted(
    val tab: String,
    val query: String,
    val category: String?,
    val length: Length,
    val sort: Sort?,
)

private class Shown(val wanted: Wanted, val rows: List<Entry>, val categories: List<Pair<String, Int>>, val total: Int)

/** What the library screen remembers until the app is closed. */
private object Browsing {
    var tab by mutableStateOf<String?>(null)
    var query by mutableStateOf("")
    var category by mutableStateOf<String?>(null)
    var length by mutableStateOf(Length.ANY)

    /** Null keeps the list's own order: the manifest's, or newest first under Recent. */
    var sort by mutableStateOf<Sort?>(null)

    var packs by mutableStateOf<List<Pack>?>(null)
    var shown by mutableStateOf<Shown?>(null)
    var favourites by mutableStateOf(emptySet<String>())
    val list = LazyListState()

    private val manifests = ConcurrentHashMap<String, List<Entry>>()

    /** Forgets what was read, for a library that may have been pushed again. */
    fun forget() = manifests.clear()

    /** Call off the main thread. */
    fun entries(pack: Pack): List<Entry> = manifests[pack.id]
        // Nothing read is not kept: the next look may find the file whole.
        ?: App.library.entries(pack).also { if (it.isNotEmpty()) manifests[pack.id] = it }
}

/** The songs pushed to the device, and the recordings. */
@Composable
fun LibraryScreen() {
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    var reloads by remember { mutableIntStateOf(0) }
    var present by remember { mutableStateOf<Boolean?>(null) }
    var opening by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<Problem?>(null) }

    LaunchedEffect(reloads) {
        Browsing.favourites = App.shelf.favourites
        val recent = App.shelf.recent
        val (there, packs, haveRecent) = withContext(Dispatchers.IO) {
            val found = App.library.packs()
            // A changed index means a new push: the manifests are read again.
            if (found != Browsing.packs) Browsing.forget()
            Triple(App.library.present, found, resolve(recent, found, Browsing::entries).isNotEmpty())
        }
        present = there
        Browsing.packs = packs
        val tab = Browsing.tab
        if (there && (tab == null || (tab.startsWith(PACK_TAB) && packs.none { PACK_TAB + it.id == tab }))) {
            Browsing.tab = when {
                haveRecent -> RECENT_TAB
                packs.isNotEmpty() -> PACK_TAB + packs.first().id
                else -> RECENT_TAB
            }
        }
    }

    val packs = Browsing.packs
    val tab = Browsing.tab
    val wanted = tab?.let { Wanted(it, Browsing.query, Browsing.category, Browsing.length, Browsing.sort) }
    // Only the lists of favourites change with a star.
    val starred = if (tab == FAVOURITE_TAB) Browsing.favourites else null

    LaunchedEffect(wanted, packs, starred, reloads) {
        if (wanted == null || packs == null || wanted.tab == TAKES_TAB) return@LaunchedEffect
        val before = Browsing.shown?.wanted
        if (before != null && before.query != wanted.query) delay(TYPING_PAUSE_MS)
        val recent = App.shelf.recent
        val favourites = App.shelf.favourites
        val result = withContext(Dispatchers.IO) {
            val source = when (wanted.tab) {
                RECENT_TAB -> resolve(recent, packs, Browsing::entries)
                FAVOURITE_TAB -> resolve(favourites, packs, Browsing::entries)
                else -> packs.firstOrNull { PACK_TAB + it.id == wanted.tab }?.let(Browsing::entries).orEmpty()
            }
            val categories = source.filter { it.category.isNotEmpty() }
                .groupingBy { it.category }.eachCount()
                .toList().sortedByDescending { it.second }
            // A category this list does not have counts as All.
            val category = wanted.category?.takeIf { chosen -> categories.any { it.first == chosen } }
            val rows = wanted.sort?.let { source.filtered(wanted.query, category, it, wanted.length) }
                ?: source.matching(wanted.query, category, wanted.length)
            Shown(wanted, rows, categories, source.size)
        }
        // Opening a song reorders Recent: the list would follow its old first row and hide the newest.
        val reordered = wanted.tab == RECENT_TAB && Browsing.shown?.rows != result.rows
        Browsing.shown = result
        if (before != wanted || reordered) Browsing.list.requestScrollToItem(0)
    }

    fun open(entry: Entry) {
        if (opening) return
        opening = true
        focus.clearFocus()
        scope.launch {
            when (val loaded = withContext(Dispatchers.IO) { loadEntry(App.library, entry) }) {
                is Loaded.Ok -> {
                    App.shelf.opened(entry.key)
                    App.play(loaded.song)
                }
                is Loaded.Failed -> problem = loaded.problem
            }
            opening = false
        }
    }

    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (present == true && tab != TAKES_TAB) {
                OutlinedTextField(
                    value = Browsing.query,
                    onValueChange = { Browsing.query = it },
                    modifier = Modifier.weight(1f),
                    placeholder = { Text(stringResource(R.string.search_hint)) },
                    singleLine = true,
                    trailingIcon = if (Browsing.query.isEmpty()) {
                        null
                    } else {
                        { TextButton(onClick = { Browsing.query = "" }) { Text(stringResource(R.string.clear)) } }
                    },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
                )
                SortMenu()
            } else {
                Box(Modifier.weight(1f))
            }
            OpenFileButton()
            if (BuildConfig.DEBUG) {
                DemoSongButton()
                StaffDemoButton()
            }
        }

        if (present == false) {
            Missing {
                Browsing.forget()
                reloads++
            }
            TakesList(Modifier.weight(1f).align(Alignment.CenterHorizontally)) { App.play(it) }
        } else if (tab != null && packs != null) {
            Tabs(packs, tab)
            if (tab == TAKES_TAB) {
                TakesList(Modifier.weight(1f).align(Alignment.CenterHorizontally).padding(top = 8.dp)) { App.play(it) }
            } else {
                // Rows made for another tab are not shown while this one's are being read.
                val shown = Browsing.shown?.takeIf { it.wanted.tab == tab }
                if (shown == null || opening) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (shown != null) {
                    Filters(shown)
                    if (shown.rows.isEmpty()) {
                        val nothing = when {
                            shown.total > 0 -> R.string.no_match
                            packs.isEmpty() -> R.string.library_unreadable
                            tab == RECENT_TAB -> R.string.no_recent
                            tab == FAVOURITE_TAB -> R.string.no_favourites
                            else -> R.string.pack_unreadable
                        }
                        Text(
                            stringResource(nothing),
                            Modifier.fillMaxWidth().padding(24.dp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                        // The index or this pack could not be read.
                        if (shown.total == 0 && (packs.isEmpty() || tab.startsWith(PACK_TAB))) {
                            Button(
                                onClick = {
                                    Browsing.forget()
                                    reloads++
                                },
                                Modifier.height(48.dp).align(Alignment.CenterHorizontally),
                            ) { Text(stringResource(R.string.reload)) }
                        }
                    }
                    LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = Browsing.list) {
                        items(shown.rows, key = { it.key }) { entry -> SongRow(entry) { open(entry) } }
                    }
                }
            }
        }
    }

    problem?.let { ProblemDialog(it) { problem = null } }
}

@Composable
private fun Missing(onReload: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(stringResource(R.string.no_library), style = MaterialTheme.typography.titleMedium)
        Text(stringResource(R.string.library_folder, App.library.path), textAlign = TextAlign.Center)
        Text(stringResource(R.string.push_hint), textAlign = TextAlign.Center)
        Button(onClick = onReload, Modifier.height(48.dp)) { Text(stringResource(R.string.reload)) }
    }
}

@Composable
private fun Tabs(packs: List<Pack>, selected: String) {
    val tabs = listOf(
        RECENT_TAB to stringResource(R.string.tab_recent),
        FAVOURITE_TAB to stringResource(R.string.tab_favourites),
    ) + packs.map { PACK_TAB + it.id to it.title } + (TAKES_TAB to stringResource(R.string.my_recordings))
    PrimaryScrollableTabRow(
        selectedTabIndex = tabs.indexOfFirst { it.first == selected }.coerceAtLeast(0),
        edgePadding = 0.dp,
    ) {
        for ((id, title) in tabs) {
            Tab(selected = id == selected, onClick = { Browsing.tab = id }, text = { Text(title, maxLines = 1) })
        }
    }
}

/** The length bands, and beside them the categories of the list, which scroll. */
@Composable
private fun Filters(shown: Shown) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        for ((length, name) in LENGTH_NAMES) {
            FilterChip(selected = Browsing.length == length, onClick = { Browsing.length = length }, label = { Text(stringResource(name)) })
        }
        if (shown.categories.isEmpty()) return@Row
        VerticalDivider(Modifier.height(32.dp))
        val chosen = Browsing.category?.takeIf { category -> shown.categories.any { it.first == category } }
        Row(
            Modifier.weight(1f).horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FilterChip(
                selected = chosen == null,
                onClick = { Browsing.category = null },
                label = { Text(stringResource(R.string.all_count, shown.total)) },
            )
            for ((category, count) in shown.categories) {
                FilterChip(
                    selected = chosen == category,
                    onClick = { Browsing.category = category },
                    label = {
                        // A category the app does not know goes by its own name.
                        val name = CATEGORY_NAMES[category]?.let { stringResource(it) } ?: category
                        Text(stringResource(R.string.category_count, name, count))
                    },
                )
            }
        }
    }
}

@Composable
private fun SortMenu() {
    var open by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick = { open = true }, Modifier.height(48.dp)) {
            Text(stringResource(R.string.sort_by, stringResource(SORT_NAMES.first { it.first == Browsing.sort }.second)))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            for ((sort, name) in SORT_NAMES) {
                DropdownMenuItem(
                    text = { Text(stringResource(name)) },
                    onClick = {
                        Browsing.sort = sort
                        open = false
                    },
                )
            }
        }
    }
}

@Composable
private fun SongRow(entry: Entry, onOpen: () -> Unit) {
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    val favourite = entry.key in Browsing.favourites
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().height(64.dp).clickable(onClick = onOpen).padding(start = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(entry.title.ifEmpty { entry.id }, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val by = entry.series.ifEmpty { entry.composer }
                if (by.isNotEmpty()) {
                    Text(
                        by,
                        style = MaterialTheme.typography.bodySmall,
                        color = quiet,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Text(stringResource(R.string.difficulty, entry.difficulty), color = quiet)
            Text(clock(entry.durationSec * 1_000_000L), color = quiet)
            val star = stringResource(if (favourite) R.string.favourite_remove else R.string.favourite_add)
            TextButton(
                onClick = {
                    App.shelf.toggleFavourite(entry.key)
                    Browsing.favourites = App.shelf.favourites
                },
                Modifier.size(56.dp).semantics { contentDescription = star },
            ) {
                Text(if (favourite) "★" else "☆", fontSize = 24.sp)
            }
        }
        HorizontalDivider()
    }
}
