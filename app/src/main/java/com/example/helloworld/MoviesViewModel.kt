package com.example.helloworld

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.io.File
import java.time.YearMonth

sealed interface MoviesState {
    data object Loading : MoviesState
    data class Failed(val message: String) : MoviesState
    data class Ready(val year: MovieYear) : MoviesState
}

/** The page where you search TMDB, and then say which season and episodes. */
data class MoviePicker(
    val title: String,
    val query: String = "",
    /** Null until the first search. */
    val results: List<MovieInfo>? = null,
    val searching: Boolean = false,
    val problem: String? = null,
    /** The result being opened. */
    val opening: MovieInfo? = null,
    /** The show whose season is being picked. */
    val show: Watched? = null,
    val showInfo: MovieInfo? = null,
    /** Whether a name can be used without TMDB, and shows ask for their season. */
    val forDay: Boolean = true,
    /** Editing a show that's already in the day, so there's no search to go back to. */
    val editing: Boolean = false,
    val onDone: (List<Watched>, MovieInfo?) -> Unit,
)

/**
 * What you watched in a year for the Movies page, and TMDB's titles and posters for it and for
 * Daily entry. TMDB is only asked about titles it hasn't been asked about before.
 */
class MoviesViewModel(application: Application) : AndroidViewModel(application) {

    var state by mutableStateOf<MoviesState>(MoviesState.Loading)
        private set
    var month by mutableStateOf(YearMonth.from(SheetConfig.logicalToday()))
        private set
    var refreshing by mutableStateOf(false)
        private set
    /** A failed refresh while older data is still on screen. */
    var error by mutableStateOf<String?>(null)
        private set
    /** Why some posters are missing, or null. */
    var posterProblem by mutableStateOf<String?>(null)
        private set
    var picker by mutableStateOf<MoviePicker?>(null)
        private set

    /** Answers from TMDB; null without a key. Tests put their own here. */
    internal var tmdb: Tmdb? = BuildConfig.TMDB_KEY.takeIf { it.isNotEmpty() }?.let { Tmdb(it) }
    internal var fetchPicture: suspend (String) -> ByteArray = { download(it) }

    private val googleAuth = GoogleAuth(application)
    private val store = MovieStore(application)
    private var job: Job? = null
    private var searchJob: Job? = null

    /** What TMDB said, by page ("tt0780504"), by name, or by the title whose poster you picked. */
    private val found = mutableStateMapOf<String, MovieInfo>()
    /** The pictures that are on this phone, by file name. */
    private val pictures = mutableStateMapOf<String, Boolean>()
    /** Titles and pictures being fetched, or that TMDB doesn't have. */
    private val asked = mutableSetOf<String>()
    private val fewAtATime = Semaphore(4)
    private val restored = viewModelScope.launch { found.putAll(store.load()) }

    private val year: MovieYear get() = (state as? MoviesState.Ready)?.year ?: MovieYear(emptyMap())

    /** Another year's month reads that year's tab. */
    fun selectMonth(newMonth: YearMonth) {
        val otherYear = newMonth.year != month.year
        month = newMonth
        if (otherYear) {
            job?.cancel()
            state = MoviesState.Loading
            reload()
        }
    }

    /** Reads the year from the sheet, then looks up any new titles. */
    fun reload() {
        if (job?.isActive == true) return
        refreshing = true
        job = viewModelScope.launch {
            try {
                val token = googleAuth.accessToken() ?: throw SignInNeededException()
                show(MovieYear(RoutineRepository(SheetsApi(token)).loadMovies(month.year)))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val message = friendlyMessage(e, getApplication<Application>().packageName, tabName = SheetConfig.tabName(month.year))
                if (state is MoviesState.Ready) error = message else state = MoviesState.Failed(message)
            } finally {
                refreshing = false
            }
        }
    }

    internal fun show(year: MovieYear) {
        state = MoviesState.Ready(year)
        error = null
        // A title TMDB couldn't be reached for gets another try.
        if (posterProblem != null) asked.clear()
        lookUp(year.everything(month))
    }

    // ------------------------------------------------------------ titles and posters

    private fun keyOf(watched: Watched): String =
        PageId.of(year.linkOf(watched))?.key ?: (MovieJson.NAMED + watched.key)

    /** What TMDB says about [watched], or null while (or if) it's not known. */
    fun info(watched: Watched): MovieInfo? = found[MovieJson.PICKED + watched.key] ?: found[keyOf(watched)]

    /** The title's ID on IMDb: the one its poster is from, or else the link in the sheet. */
    fun imdbId(watched: Watched): String? = info(watched)?.imdbId ?: (PageId.of(year.linkOf(watched)) as? PageId.Imdb)?.id

    /** Finds each title on TMDB and gets its poster, a few at a time and in this order. */
    fun lookUp(titles: List<Watched>) {
        if (titles.isEmpty()) return
        val service = tmdb
        if (service == null) {
            posterProblem = NO_KEY
            return
        }
        viewModelScope.launch {
            restored.join()
            posterProblem = null
            for (watched in titles) {
                if (info(watched) != null) {
                    info(watched)?.posterFor(watched.season)?.let { fetch(it, Tmdb.POSTER) }
                    continue
                }
                val key = keyOf(watched)
                if (!asked.add(key)) continue
                launch {
                    val answer = asking(key) {
                        when (val page = PageId.of(year.linkOf(watched))) {
                            null -> service.best(watched.title, if (year.isShow(watched)) true else null)
                                ?.let { service.details(it.id, it.isShow) } // with its IMDb ID, and a show's seasons
                            else -> service.page(page)
                        }
                    } ?: return@launch
                    remember(key, answer)
                    // Other seasons of the same show have their own posters.
                    titles.filter { keyOf(it) == key }.mapNotNull { answer.posterFor(it.season) }.distinct().forEach { fetch(it, Tmdb.POSTER) }
                }
            }
        }
    }

    private suspend fun remember(key: String, info: MovieInfo) {
        found[key] = info
        store.save(found.toMap())
    }

    /** Runs one request. If TMDB can't be reached, says so and lets [key] be asked for again. */
    private suspend fun <T> asking(key: String, request: suspend () -> T?): T? = try {
        fewAtATime.withPermit { request() }
    } catch (e: TmdbException) {
        asked -= key
        posterProblem = e.message
        null
    }

    /** The picture [path] if it's on this phone. If not, it's fetched and shows up when it's here. */
    fun picture(path: String, size: String): File? {
        val file = store.file(path, size)
        return if (pictures[file.name + size] == true) file else null
    }

    fun fetch(path: String, size: String) {
        val file = store.file(path, size)
        val key = file.name + size
        if (pictures[key] == true || !asked.add(key)) return
        viewModelScope.launch {
            if (!file.exists()) {
                val bytes = asking(key) { fetchPicture(Tmdb.imageUrl(path, size)) } ?: return@launch
                store.writePicture(file, bytes)
            }
            pictures[key] = true
        }
    }

    // ------------------------------------------------------------ search

    /** Opens the search for one more movie or show in a day. [onAdd] gets what you pick. */
    fun startAdding(onAdd: (List<Watched>) -> Unit) {
        // The year tells which season you're on.
        if (state !is MoviesState.Ready) reload()
        picker = MoviePicker(title = "Add a movie or show", problem = if (tmdb == null) NO_KEY else null) { watched, _ -> onAdd(watched) }
    }

    /** Opens the season and episodes of a show that's already in the day. */
    fun startEditing(watched: Watched, onChange: (Watched) -> Unit) {
        picker = MoviePicker(title = "Season and episodes", show = watched, showInfo = info(watched), editing = true) { list, _ -> list.firstOrNull()?.let(onChange) }
        lookUp(listOf(watched))
    }

    /** Opens the search for a title that got the wrong poster, or none. */
    fun startFixing(watched: Watched) {
        picker = MoviePicker(title = "Find the right poster", forDay = false, problem = if (tmdb == null) NO_KEY else null) { _, info ->
            if (info != null) viewModelScope.launch {
                remember(MovieJson.PICKED + watched.key, info)
                info.posterFor(watched.season)?.let { fetch(it, Tmdb.POSTER) }
                year.everything(month).filter { it.key == watched.key }.mapNotNull { info.posterFor(it.season) }.forEach { fetch(it, Tmdb.POSTER) }
            }
        }
        search(watched.title)
    }

    fun closePicker() {
        searchJob?.cancel()
        picker = null
    }

    /** Searches as you type, once you pause for a moment. */
    fun search(text: String) {
        val open = picker ?: return
        picker = open.copy(query = text, problem = if (tmdb == null) NO_KEY else null)
        searchJob?.cancel()
        val service = tmdb ?: return
        if (text.isBlank()) {
            picker = picker?.copy(results = null, searching = false)
            return
        }
        picker = picker?.copy(searching = true)
        searchJob = viewModelScope.launch {
            delay(TYPING_PAUSE)
            try {
                val results = service.search(text)
                picker = picker?.copy(results = results, searching = false)
                results.forEach { info -> info.poster?.let { fetch(it, Tmdb.THUMB) } }
            } catch (e: TmdbException) {
                picker = picker?.copy(results = null, searching = false, problem = e.message)
            }
        }
    }

    /** A result was tapped: a movie is done, a show asks for its season first. */
    fun choose(result: MovieInfo) {
        val open = picker ?: return
        if (open.opening != null) return
        val service = tmdb ?: return
        searchJob?.cancel()
        picker = open.copy(opening = result, searching = false, problem = null)
        searchJob = viewModelScope.launch {
            // Its IMDb page and seasons. Without them the title can still be used.
            val info = try {
                service.details(result.id, result.isShow)
            } catch (e: TmdbException) {
                result
            }
            PageId.of(info.link)?.let { remember(it.key, info) }
            val watched = Watched(year.titleOf(info) ?: MovieCell.cleanTitle(info.name), link = info.link)
            if (info.isShow && open.forDay) {
                picker = picker?.copy(opening = null, show = watched.copy(season = year.lastSeason(watched.key)), showInfo = info)
            } else {
                finish(listOf(watched), info)
            }
        }
    }

    /** What you typed, without a match from TMDB. */
    fun useAsTyped() {
        val typed = MovieCell.parse(picker?.query.orEmpty()).map { it.copy(title = MovieCell.cleanTitle(it.title)) }
        if (typed.isNotEmpty()) finish(typed, null)
    }

    fun changeShow(change: (Watched) -> Watched) {
        picker = picker?.let { open -> open.copy(show = open.show?.let(change)) }
    }

    /** Back from the season to the search results. */
    fun backToSearch() {
        picker = picker?.copy(show = null, showInfo = null)
    }

    fun useShow() {
        val open = picker ?: return
        finish(listOf(open.show ?: return), open.showInfo)
    }

    private fun finish(watched: List<Watched>, info: MovieInfo?) {
        val open = picker ?: return
        picker = null
        open.onDone(watched, info)
    }

    companion object {
        private const val TYPING_PAUSE = 350L
        const val NO_KEY = "Posters and search need a free TMDB key: add TMDB_KEY to local.properties and build the app again."
    }
}
