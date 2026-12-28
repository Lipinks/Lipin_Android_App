package com.example.helloworld

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/** What you watched on a day, one under the other, with a + to add the next one. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MoviesField(entry: DayEntry, movies: MoviesViewModel, onChange: ((DayEntry) -> DayEntry) -> Unit) {
    val watched = entry.movies
    LaunchedEffect(watched) { movies.lookUp(watched) }

    // A new title pushes the + down; bring it back up, clear of the save button.
    val addTile = remember { BringIntoViewRequester() }
    val aboveSave = with(LocalDensity.current) { (60.dp + SAVE_BAR_HEIGHT).toPx() }
    var shown by remember { mutableIntStateOf(watched.size) }
    LaunchedEffect(watched.size) {
        if (watched.size > shown) {
            withFrameNanos {} // once the new title has its place
            addTile.bringIntoView(Rect(0f, 0f, 1f, aboveSave))
        }
        shown = watched.size
    }

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Note(RoutineField.MOVIES.label)
        watched.forEachIndexed { i, item ->
            WatchedRow(
                watched = item,
                movies = movies,
                onEdit = if (item.season == null && movies.info(item)?.isShow != true) null else {
                    { movies.startEditing(item) { changed -> onChange { day -> day.withMovies(day.movies.mapIndexed { n, old -> if (n == i) changed else old }) } } }
                },
                onRemove = { onChange { day -> day.withMovies(day.movies.filterIndexed { n, _ -> n != i }) } },
            )
        }
        Surface(
            onClick = { movies.startAdding { added -> onChange { it.withMovies((it.movies + added).distinctBy { w -> w.text }) } } },
            shape = TILE_SHAPE,
            color = MaterialTheme.colorScheme.surfaceVariant,
            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.fillMaxWidth().bringIntoViewRequester(addTile),
        ) {
            Row(Modifier.heightIn(min = 54.dp).padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Add, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(10.dp))
                Text(if (watched.isEmpty()) "Add a movie or show" else "Add another", style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

/** One title of the day with its poster. Tapping a show changes its season and episodes. */
@Composable
private fun WatchedRow(watched: Watched, movies: MoviesViewModel, onEdit: (() -> Unit)?, onRemove: () -> Unit) {
    val info = movies.info(watched)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(TILE_SHAPE)
            .background(MaterialTheme.colorScheme.primaryContainer)
            .then(if (onEdit == null) Modifier else Modifier.clickable(onClickLabel = "Change season and episodes", role = Role.Button, onClick = onEdit))
            .padding(start = 8.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Poster(info?.posterFor(watched.season), watched.title, movies, Modifier.width(38.dp), showTitle = false)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = watched.title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            val about = watched.part ?: info?.about
            if (about != null) Text(about, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onPrimaryContainer)
        }
        ImdbButton(movies.imdbId(watched), watched.title)
        IconButton(onClick = onRemove) {
            Icon(
                Icons.Default.Close,
                contentDescription = "Remove ${watched.title}",
                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

/** Search TMDB as you type, and pick the right one. A show then asks for its season and episodes. */
@Composable
fun MoviePickerScreen(picker: MoviePicker, movies: MoviesViewModel) {
    val searchAgain = picker.show != null && !picker.editing
    BackHandler(enabled = searchAgain, onBack = movies::backToSearch)
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).imePadding()) {
        PageHeader(
            title = picker.show?.title ?: picker.title,
            subtitle = picker.showInfo?.about,
            leading = {
                if (searchAgain) HeaderButton(Icons.AutoMirrored.Filled.ArrowBack, "Back to search", movies::backToSearch)
                else HeaderButton(Icons.Default.Close, "Close", movies::closePicker)
            },
        )
        if (picker.show != null) SeasonPicker(picker, picker.show, movies) else Search(picker, movies)
    }
}

@Composable
private fun Search(picker: MoviePicker, movies: MoviesViewModel) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    AppTextField(
        value = picker.query,
        onValueChange = movies::search,
        placeholder = "Movie or show name",
        singleLine = true,
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Search),
        modifier = Modifier.padding(horizontal = SCREEN_SIDE).focusRequester(focus).semantics { contentDescription = "Movie or show name" },
    )
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = SCREEN_SIDE - 8.dp, top = 8.dp, end = SCREEN_SIDE - 8.dp, bottom = 32.dp),
    ) {
        val results = picker.results.orEmpty()
        items(results, key = { "${it.isShow}${it.id}" }) { result ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(TILE_SHAPE)
                    .clickable(role = Role.Button) { movies.choose(result) }
                    .padding(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Poster(result.poster, result.name, movies, Modifier.width(46.dp), size = Tmdb.THUMB, showTitle = false)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(result.name, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(result.about, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (picker.opening == result) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
            }
        }
        if (picker.searching && results.isEmpty()) {
            item(key = "searching") {
                Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp) }
            }
        }
        if (picker.problem != null) {
            item(key = "problem") { PosterNotice(picker.problem, Modifier.padding(8.dp)) }
        } else if (picker.results != null && results.isEmpty() && !picker.searching) {
            item(key = "nothing") { Note("Nothing found for \"${picker.query.trim()}\". Check the spelling.", Modifier.padding(12.dp)) }
        }
        // For anything TMDB doesn't have, and for days without internet.
        if (picker.forDay && picker.query.isNotBlank()) {
            item(key = "typed") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(TILE_SHAPE)
                        .clickable(role = Role.Button, onClick = movies::useAsTyped)
                        .heightIn(min = 54.dp)
                        .padding(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.width(46.dp), contentAlignment = Alignment.Center) {
                        Icon(Icons.Default.Add, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    }
                    Spacer(Modifier.width(14.dp))
                    Text("Add \"${picker.query.trim()}\" as typed", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                }
            }
        }
    }
}

/** How many seasons and episodes to offer when TMDB hasn't said. */
private const val SEASONS = 12
private const val EPISODES = 24

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SeasonPicker(picker: MoviePicker, show: Watched, movies: MoviesViewModel) {
    val info = picker.showInfo ?: movies.info(show)
    val seasons = info?.seasons?.map { it.number }?.ifEmpty { null } ?: (1..SEASONS).toList()
    val episodes = info?.seasons?.firstOrNull { it.number == show.season }?.episodes?.takeIf { it > 0 } ?: EPISODES
    Column(Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = SCREEN_SIDE, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                Poster(info?.posterFor(show.season), show.title, movies, Modifier.width(84.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Note("In your sheet")
                    Text(show.text, style = MaterialTheme.typography.titleMedium)
                }
            }
            Section("📺", "Season") {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    seasons.forEach { n ->
                        AppChip("$n", selected = show.season == n, onClick = {
                            movies.changeShow { if (it.season == n) it.copy(season = null, episodes = null) else it.copy(season = n, episodes = null) }
                        }, modifier = Modifier.semantics { contentDescription = "Season $n" })
                    }
                }
            }
            if (show.season != null) {
                Section("🎞️", "Episodes") {
                    Note("Tap one, or the first and the last. Leave empty for just the season.")
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        (1..episodes).forEach { n ->
                            AppChip("$n", selected = show.episodes?.contains(n) == true, onClick = {
                                movies.changeShow { it.copy(episodes = pickEpisode(it.episodes, n)) }
                            }, modifier = Modifier.semantics { contentDescription = "Episode $n" })
                        }
                    }
                }
            }
        }
        SaveButton(
            saving = false,
            text = if (picker.editing) "Done" else "Add to the day",
            onSave = movies::useShow,
            modifier = Modifier.navigationBarsPadding().padding(horizontal = SCREEN_SIDE, vertical = 10.dp),
        )
    }
}
