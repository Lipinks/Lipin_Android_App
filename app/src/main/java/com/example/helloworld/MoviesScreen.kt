package com.example.helloworld

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

private val WATCHED_ON = DateTimeFormatter.ofPattern("EEE d MMM", Locale.ENGLISH)
private val FULL_DAY = DateTimeFormatter.ofPattern("EEEE, d MMMM", Locale.ENGLISH)
private val POSTER_SHAPE = RoundedCornerShape(6.dp)

/** A movie poster's shape: two wide, three high. */
private const val POSTER_RATIO = 2f / 3f

/** A calendar of what you watched, each day with its poster. Never changes the sheet. */
@Composable
fun MoviesScreen(movies: MoviesViewModel, onClose: () -> Unit) {
    val state = movies.state
    val month = movies.month
    var openDay by remember { mutableStateOf<LocalDate?>(null) }
    PageFrame(
        header = {
            val year = (state as? MoviesState.Ready)?.year
            PageHeader(
                title = "Movies",
                leading = { HeaderButton(Icons.AutoMirrored.Filled.ArrowBack, "Back", onClose) },
                subtitle = year?.let { "${count(it.titlesIn(month), "title")} · ${count(it.daysIn(month), "day")} in ${monthName(month)}" },
                actions = { RefreshButton(movies.refreshing && state is MoviesState.Ready, movies::reload) },
            ) {
                MonthStrip(month, onSelect = { if (it != null) movies.selectMonth(it) })
            }
        },
    ) {
        when (state) {
            MoviesState.Loading -> LoadingCards(heights = listOf(430.dp, 90.dp, 90.dp))
            is MoviesState.Failed -> MessageCard(
                emoji = "⚠️",
                title = "Couldn't load your movies",
                body = state.message,
                actionLabel = "Try again",
                onAction = movies::reload,
            )
            is MoviesState.Ready -> {
                val watched = remember(state.year, month) { state.year.inMonth(month) }
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = SCREEN_SIDE, top = 4.dp, end = SCREEN_SIDE, bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    movies.error?.let { item(key = "error") { ErrorBanner(it) } }
                    movies.posterProblem?.let { item(key = "posters") { PosterNotice(it) } }
                    item(key = "calendar") { MovieCalendar(month, state.year, movies, onOpen = { openDay = it }) }
                    if (watched.isEmpty()) {
                        item(key = "none") { Note("Nothing in Movies\\Series for ${monthName(month)}.", Modifier.padding(horizontal = 4.dp)) }
                    } else {
                        item(key = "list") {
                            Section("🍿", "In the order you watched") {
                                watched.forEachIndexed { i, group ->
                                    if (i > 0) RowDivider()
                                    WatchedLine(group, movies, onOpen = { openDay = group.dates.first { YearMonth.from(it) == month } })
                                }
                            }
                        }
                    }
                }
                openDay?.let { date ->
                    DaySheet(date, state.year, movies, onDismiss = { openDay = null })
                }
            }
        }
    }
}

private fun monthName(month: YearMonth) = month.month.getDisplayName(TextStyle.FULL, Locale.ENGLISH)
private fun count(n: Int, what: String) = "$n $what${if (n == 1) "" else "s"}"

/** "Mon 30 Nov – Tue 1 Dec · 2 days" */
private fun whenWatched(dates: List<LocalDate>): String =
    if (dates.size == 1) dates.single().format(WATCHED_ON)
    else "${dates.first().format(WATCHED_ON)} – ${dates.last().format(WATCHED_ON)} · ${dates.size} days"

@Composable
private fun MovieCalendar(month: YearMonth, year: MovieYear, movies: MoviesViewModel, onOpen: (LocalDate) -> Unit) {
    val blanksBefore = month.atDay(1).dayOfWeek.value - 1 // Monday = 1
    val weeks = (blanksBefore + month.lengthOfMonth() + 6) / 7
    val today = SheetConfig.logicalToday()
    AppCard(padding = PaddingValues(horizontal = 8.dp, vertical = 12.dp), spacing = 6.dp) {
        Row {
            listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun").forEach { day ->
                Text(
                    text = day,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    modifier = Modifier.weight(1f),
                )
            }
        }
        for (week in 0 until weeks) {
            Row {
                for (weekday in 0 until 7) {
                    val number = week * 7 + weekday - blanksBefore + 1
                    Box(Modifier.weight(1f).padding(2.dp).aspectRatio(POSTER_RATIO)) {
                        if (number in 1..month.lengthOfMonth()) {
                            val date = month.atDay(number)
                            val watched = year.days[date].orEmpty()
                            if (watched.isEmpty()) EmptyDay(number, isToday = date == today, isFuture = date.isAfter(today))
                            else WatchedDay(date, watched, movies, isToday = date == today, onOpen = { onOpen(date) })
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EmptyDay(number: Int, isToday: Boolean, isFuture: Boolean) {
    val colors = MaterialTheme.colorScheme
    Box(
        modifier = Modifier.fillMaxSize().then(if (isToday) Modifier.border(2.dp, colors.primary, POSTER_SHAPE) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = "$number",
            style = MaterialTheme.typography.bodySmall,
            color = colors.onSurfaceVariant,
            modifier = Modifier.alpha(if (isFuture) 0.4f else 0.8f),
        )
    }
}

/** A day's poster. With more than one, the next peeks out behind it and a dot says how many. */
@Composable
private fun WatchedDay(date: LocalDate, watched: List<Watched>, movies: MoviesViewModel, isToday: Boolean, onOpen: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Box(
        modifier = Modifier
            .fillMaxSize()
            .clip(POSTER_SHAPE)
            .clickable(role = Role.Button, onClick = onOpen)
            .clearAndSetSemantics { contentDescription = "${date.format(FULL_DAY)}: ${watched.joinToString { it.title }}" },
    ) {
        val several = watched.size > 1
        if (several) {
            val behind = watched[1]
            Poster(
                movies.info(behind)?.posterFor(behind.season), behind.title, movies,
                Modifier.fillMaxSize(0.8f).align(Alignment.TopEnd), showTitle = false,
            )
        }
        val front = watched.first()
        Box(if (several) Modifier.fillMaxSize(0.84f).align(Alignment.BottomStart) else Modifier.fillMaxSize()) {
            Poster(
                movies.info(front)?.posterFor(front.season), front.title, movies,
                if (several) Modifier.fillMaxSize().border(1.dp, colors.surface, POSTER_SHAPE) else Modifier.fillMaxSize(),
                small = true,
            )
            // The date on the poster, readable on any picture.
            Text(
                text = "${date.dayOfMonth}",
                fontSize = fixed(10),
                lineHeight = fixed(12),
                fontWeight = FontWeight.Bold,
                color = Color.White,
                modifier = Modifier
                    .padding(3.dp)
                    .background(Color.Black.copy(alpha = 0.62f), RoundedCornerShape(5.dp))
                    .padding(horizontal = 4.dp, vertical = 1.dp),
            )
        }
        if (several) CountDot(watched.size, Modifier.align(Alignment.BottomEnd))
        if (isToday) Box(Modifier.fillMaxSize().border(2.dp, colors.primary, POSTER_SHAPE))
    }
}

/** Why there are no posters or search results. */
@Composable
fun PosterNotice(message: String, modifier: Modifier = Modifier) {
    AppCard(modifier, color = MaterialTheme.colorScheme.surfaceVariant, padding = PaddingValues(horizontal = 14.dp, vertical = 12.dp)) {
        Text("🎬 $message", style = MaterialTheme.typography.bodySmall)
    }
}

/** Text that fits its poster whatever the phone's text size is. */
@Composable
private fun fixed(size: Int): TextUnit = with(LocalDensity.current) { size.dp.toSp() }

/** A poster, or the title on a plain card until it's here. A [small] one leaves room for the date. */
@Composable
fun Poster(
    path: String?,
    title: String,
    movies: MoviesViewModel,
    modifier: Modifier = Modifier,
    size: String = Tmdb.POSTER,
    showTitle: Boolean = true,
    small: Boolean = false,
) {
    LaunchedEffect(path, size) { if (path != null) movies.fetch(path, size) }
    val file = path?.let { movies.picture(it, size) }
    val image = if (file == null) null else OutfitPhotos.remember(file, if (small) 260 else 520)
    Box(
        modifier = modifier.aspectRatio(POSTER_RATIO).clip(POSTER_SHAPE).background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center,
    ) {
        if (image != null) {
            Image(image, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        } else if (showTitle) {
            Text(
                text = title,
                fontSize = fixed(if (small) 8 else 11),
                lineHeight = fixed(if (small) 10 else 13),
                textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 5,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 3.dp, top = if (small) 17.dp else 3.dp, end = 3.dp, bottom = 3.dp),
            )
        } else {
            Text("🎬", fontSize = 14.sp)
        }
    }
}

/** A title in the month's list: its poster, what it is, and the days you watched it. */
@Composable
private fun WatchedLine(group: WatchedGroup, movies: MoviesViewModel, onOpen: () -> Unit) {
    val info = movies.info(group.watched)
    Row(
        modifier = Modifier.fillMaxWidth().clip(POSTER_SHAPE).clickable(role = Role.Button, onClick = onOpen),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Poster(info?.posterFor(group.watched.season), group.watched.title, movies, Modifier.width(48.dp), showTitle = false)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(group.watched.title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            val about = listOfNotNull(info?.about, group.watched.season?.let { "Season $it" }).joinToString(" · ")
            if (about.isNotEmpty()) Text(about, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(whenWatched(group.dates), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        ImdbButton(movies.imdbId(group.watched), group.watched.title)
    }
}

/** One day's titles with big posters, and a way to correct a poster. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DaySheet(date: LocalDate, year: MovieYear, movies: MoviesViewModel, onDismiss: () -> Unit) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            modifier = Modifier.navigationBarsPadding().verticalScroll(rememberScrollState()).padding(start = 24.dp, end = 24.dp, bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(date.format(FULL_DAY), style = MaterialTheme.typography.titleLarge)
            year.days[date].orEmpty().forEach { watched ->
                val info = movies.info(watched)
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Poster(info?.posterFor(watched.season), watched.title, movies, Modifier.width(124.dp))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(watched.title, style = MaterialTheme.typography.titleMedium)
                        val soft = MaterialTheme.colorScheme.onSurfaceVariant
                        if (info != null) Text(info.about, style = MaterialTheme.typography.bodyMedium, color = soft)
                        watched.part?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = soft) }
                        val dates = year.datesOf(watched)
                        if (dates.size > 1) Text(whenWatched(dates), style = MaterialTheme.typography.bodyMedium, color = soft)
                        Spacer(Modifier.height(2.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            ImdbButton(movies.imdbId(watched), watched.title)
                            TextButton(
                                onClick = {
                                    onDismiss()
                                    movies.startFixing(watched)
                                },
                                contentPadding = PaddingValues(0.dp),
                                modifier = Modifier.semantics { contentDescription = "Choose another poster for ${watched.title}" },
                            ) { Text(if (info?.posterFor(watched.season) == null) "Find its poster" else "Wrong poster?") }
                        }
                    }
                }
            }
        }
    }
}
