package com.example.helloworld

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import androidx.compose.runtime.MutableState
import androidx.compose.ui.graphics.Color
import kotlinx.coroutines.Job
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/** Made-up data for [ScreensTest]. Nothing here comes from the real sheets. */
object SampleData {
    /**
     * The moment the screens are drawn at. It's fixed, so they come out the same whatever day the
     * tests run on; -Dlipin.testNow=2027-01-04T10:00 tries another day.
     */
    private val now: LocalDateTime = (System.getProperty("lipin.testNow")?.let(LocalDateTime::parse) ?: LocalDateTime.of(2026, 12, 31, 10, 0))
        .also { moment ->
            SheetConfig.clock = { moment }
            // The sample year is open, so its days can be edited; the tests of the lock set their own.
            YearLock.lockedThrough = moment.year - 1
        }

    val today: LocalDate = SheetConfig.logicalToday()

    private val shirts = listOf("Sky blue", "White linen", "Olive check", "Maroon", "Navy dots")
    private val pants = listOf("Black formal", "Khaki", "Grey slim", "Blue jeans")
    private val tShirts = listOf("Grey polo", "Black round neck", "Mustard", "Teal")
    private val shorts = listOf("Navy shorts", "Grey shorts", "Black shorts")

    val options: Map<RoutineField, List<String>> = mapOf(
        RoutineField.TRANSPORT_TO_OFFICE to listOf("Bike", "Cab", "Bus", "Walk"),
        RoutineField.TRANSPORT_HOME to listOf("Bike", "Cab", "Bus", "Walk"),
        RoutineField.GAME to listOf("Table tennis", "Carrom - Lunch", "Video games - Break", "Chess", "Badminton"),
        RoutineField.SHIRT to shirts,
        RoutineField.PANT to pants,
        RoutineField.T_SHIRT to tShirts,
        RoutineField.SHORTS to shorts,
    )

    /** A weekday, filled in up to the afternoon. */
    val workday: DayEntry = DayEntry()
        .withTime(RoutineField.WAKE_UP, LocalTime.of(7, 10))
        .withCheck(RoutineField.CYCLING, true)
        .withTime(RoutineField.OFFICE_IN, LocalTime.of(9, 42))
        .withText(RoutineField.TRANSPORT_TO_OFFICE, "Bike")
        .withTime(RoutineField.LUNCH_FROM, LocalTime.of(13, 5))
        .withTime(RoutineField.LUNCH_TO, LocalTime.of(13, 50))
        .withText(RoutineField.GAME, "Table tennis, Chess")
        .withTime(RoutineField.SNACKS_FROM, LocalTime.of(16, 30))
        .withText(RoutineField.SHIRT, "Olive check")
        .withText(RoutineField.PANT, "Khaki")

    val holiday: DayEntry = DayEntry()
        .withTime(RoutineField.WAKE_UP, LocalTime.of(8, 30))
        .withText(RoutineField.GAME, "Festival")
        .withText(RoutineField.T_SHIRT, "Mustard")

    /** This week and the last two, with one more app than fits in a week's list. */
    val screenTime: ScreenTimeState.Ready = run {
        val names = listOf("Microsoft Outlook", "Free Fire", "Chrome", "WhatsApp", "YouTube", "Maps")
        val days = (0L..15L).associate { ago ->
            today.minusDays(ago) to names.withIndex().associate { (i, name) -> name to (72 - i * 13 + (ago * 7 % 5).toInt() * (i - 2)) * 60 }
        }
        ScreenTimeState.Ready(ScreenTimeRecord(days, names.associateWith { it }), today, savedUntil = today.minusDays(1))
    }

    /** The last 7 days and today, three of them with something missing. */
    val recentDays: List<DayProgress> = (7L downTo 0L).map { ago ->
        val date = today.minusDays(ago)
        val total = DayEntry.progressFields(date).size
        val missing = when (ago) { 6L -> 5; 4L -> 1; 1L -> 1; 0L -> 4; else -> 0 }
        DayProgress(date, (total - missing).coerceAtLeast(1), total)
    }

    /** This year so far: each year has its own tabs. */
    private val days = generateSequence(LocalDate.of(today.year, 1, 1)) { it.plusDays(1) }.takeWhile { !it.isAfter(today) }.toList()

    val records: List<DayRecord> = days.map { date ->
        val n = date.dayOfYear
        val off = DayEntry.isWeekend(date)
        fun at(hour: Int, minute: Int, spread: Int) = LocalTime.of(hour, minute).plusMinutes(((n * 37) % spread).toLong())
        DayRecord(
            date = date,
            wakeUp = at(6, 40, 70),
            sleep = at(23, 5, 95),
            officeIn = if (off) null else at(9, 20, 50),
            officeOut = if (off) null else at(18, 30, 80),
            lunchFrom = if (off) null else at(13, 0, 20),
            lunchTo = if (off) null else at(13, 40, 25),
            snacksFrom = if (off) null else at(16, 30, 15),
            snacksTo = if (off) null else at(16, 50, 15),
            cycling = n % 3 == 0,
            book = n % 4 == 0,
            lns = n % 6 == 0,
        )
    }

    private val modes = listOf("UPI", "Cash", "Credit card", "Debit card")
    private val categories = listOf(
        "Food/Groceries", "Transport", "Entertainment", "Things", "Saloon", "To friends", "Celebrations",
        "Mobile recharge", "Clothings", "Rewards/Interests/Investments", "Salary", "Medical", "Services",
    )
    private val spends = listOf(
        "Tea and snacks" to 0, "Petrol" to 1, "Movie night" to 2, "Desk lamp" to 3, "Haircut" to 4,
        "Dinner with friends" to 0, "Vegetables" to 0, "Birthday cake" to 6, "Phone recharge" to 7, "Cotton shirt" to 8,
        "Medicines" to 11, "Bike service" to 12,
    )

    val expenses: ExpenseData = run {
        var row = 2
        val list = days.flatMap { date ->
            val n = date.dayOfYear
            buildList {
                if (date.dayOfMonth == 1) {
                    add(transaction(row++, date, LocalTime.of(9, 0), 3, 85_000.0, "Salary", "Salary", income = true))
                }
                repeat(1 + n % 2) { i ->
                    val (what, category) = spends[(n * 5 + i * 3) % spends.size]
                    val amount = 40.0 + (n * 131 + i * 977) % 2300
                    add(
                        transaction(
                            row++, date, LocalTime.of(10 + (n + i * 5) % 11, (n * 7) % 60), (n + i) % modes.size, amount,
                            categories[category], what, family = n % 9 == 0, associate = if (n % 13 == 0) "Arun" else "",
                        )
                    )
                }
            }
        }
        ExpenseData(list, modes, categories)
    }

    private fun transaction(
        row: Int, date: LocalDate, time: LocalTime, mode: Int, amount: Double, category: String, remarks: String,
        income: Boolean = false, family: Boolean = false, associate: String = "",
    ) = Transaction(row, date, time, modes[mode], income, amount, category, family, remarks, associate, if (associate.isEmpty()) null else amount / 2)

    val tasks: TaskData = run {
        val names = listOf(
            "Search service" to TASK_COLORS[5], "Release testing" to TASK_COLORS[3], "API review" to TASK_COLORS[2],
            "Onboarding" to TASK_COLORS[7], "Performance fixes" to TASK_COLORS[0],
        )
        val lastFilled = days.size - 1 // today is still empty
        val rows = (days.indices).map { i ->
            TaskRow(i + 2, days[i], if (i < lastFilled) "Worked through the open items and wrote notes" else "", if (i < lastFilled) i % 23 + 1 else null)
        }
        val blocks = buildList {
            var start = 0
            var n = 0
            while (start < lastFilled) {
                val end = minOf(start + 9 + (n * 7) % 15, lastFilled - 1)
                val (name, color) = names[(n * 3) % names.size]
                add(TaskBlock(start + 2, end + 2, name, color))
                start = end + 1
                n++
            }
        }
        TaskData(0, rows, blocks, emptyMap())
    }

    val history: Map<LocalDate, Worn> = days.dropLast(1).associateWith { date ->
        val n = date.dayOfYear
        Worn(
            GarmentKind.SHIRT to shirts[n % shirts.size],
            GarmentKind.PANT to pants[n % pants.size],
            GarmentKind.T_SHIRT to tShirts[n % tShirts.size],
            GarmentKind.SHORTS to shorts[n % shorts.size],
        )
    }

    private val garmentColors = listOf(0xFF7DB4E6, 0xFFE8E4DA, 0xFF7A8B4F, 0xFF7B2D3B, 0xFF2C3E63, 0xFFC9A227)

    private val brands = listOf("Lucido", "Campsvink", "Netplay", "Ben Harley")
    private val patterns = listOf("Checked", "Plain", "Printed", "Striped", "Design weaving")

    /** Saves simple drawn "photos" and their list where the app keeps the real ones. */
    fun writeWardrobe(app: Application) {
        val photos = File(app.filesDir, "wardrobe/photos").apply { mkdirs() }
        val names = mapOf(
            GarmentKind.SHIRT to shirts, GarmentKind.PANT to pants, GarmentKind.T_SHIRT to tShirts, GarmentKind.SHORTS to shorts,
        )
        var n = 0
        val garments = names.flatMap { (kind, list) ->
            list.map { name ->
                val file = "g$n.png"
                drawGarment(File(photos, file), garmentColors[n % garmentColors.size].toInt(), kind)
                val details = mapOf(
                    Detail.BRAND to brands[n % brands.size], Detail.COLOR to "Sky Blue", Detail.PATTERN to patterns[n % patterns.size],
                    Detail.MATERIAL to if (n % 4 == 0) "Synthetic" else "Cotton", Detail.SLEEVE to if (n % 3 == 0) "Half" else "Full",
                    Detail.SIZE to "40", Detail.SIZE_LETTER to "Comfort fit / L", Detail.PURCHASED to "2025-09-14",
                    Detail.CONDITION to if (n % 5 == 0) "Fading" else "", Detail.IN_QUEUE to if (n % 5 == 4) Detail.NO else "",
                ).filterValues { it.isNotEmpty() }
                // One without a photo.
                Garment("g$n", if (n == 2) "" else file, kind, name, driveId = if (n == 2) null else "d$n", addedAt = (n++).toLong(), details = details)
            }
        } + Garment("g$n", "g0.png", null, "", driveId = null, addedAt = 99)
        File(app.filesDir, "wardrobe/outfits.json").writeText(WardrobeJson.encode(WardrobeJson.Saved(garments)))
    }

    private fun drawGarment(file: File, color: Int, kind: GarmentKind) {
        val bitmap = Bitmap.createBitmap(300, 400, Bitmap.Config.ARGB_8888)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }
        val path = Path()
        if (kind == GarmentKind.SHIRT || kind == GarmentKind.T_SHIRT) {
            floatArrayOf(110f, 40f, 190f, 40f, 280f, 100f, 250f, 180f, 215f, 160f, 215f, 360f, 85f, 360f, 85f, 160f, 50f, 180f, 20f, 100f)
        } else {
            val low = if (kind == GarmentKind.PANT) 380f else 240f
            floatArrayOf(80f, 30f, 220f, 30f, 240f, low, 165f, low, 150f, 130f, 135f, low, 60f, low)
        }.toList().chunked(2).forEachIndexed { i, (x, y) -> if (i == 0) path.moveTo(x, y) else path.lineTo(x, y) }
        path.close()
        Canvas(bitmap).drawPath(path, paint)
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    // ------------------------------------------------------------ movies

    private val films = listOf(
        Triple("The Untouchables", 1987, 0xFF7B2D3B), Triple("Saving Private Ryan", 1998, 0xFF4A5A3C), Triple("The Green Mile", 1999, 0xFF2F5D50),
        Triple("1917", 2019, 0xFF8A6D3B), Triple("The Good, the Bad and the Ugly", 1966, 0xFFC27C2C), Triple("American Beauty", 1999, 0xFFA8324A),
        Triple("Mulholland Drive", 2001, 0xFF2C3E63),
    )

    /** Titles on TMDB, for [fakeTmdb]. */
    val movieInfos: List<MovieInfo> = films.mapIndexed { i, (name, year, _) -> MovieInfo(100 + i, false, name, year, "/film$i.png", "tt10$i") } +
        MovieInfo(60059, true, "Better Call Saul", 2015, "/saul.png", "tt3032476", (1..6).map { SeasonInfo(it, if (it == 6) 13 else 10, "/saul$it.png") })

    /** This month: a few movies, two in one day, and a show over several days. The last one isn't on TMDB. */
    val movieYear: MovieYear = run {
        val first = today.withDayOfMonth(1)
        fun film(i: Int) = Watched(films[i].first)
        MovieYear(
            mapOf(
                first.minusDays(1) to listOf(Watched("Better Call Saul", 4, 1..2, "https://www.imdb.com/title/tt3032476/")),
                first to listOf(Watched("Better Call Saul", 4, 3..5)),
                first.plusDays(1) to listOf(Watched("Better Call Saul", 4, 6..6), film(0)),
                first.plusDays(4) to listOf(film(1), film(2)),
                first.plusDays(5) to listOf(film(3)),
                first.plusDays(11) to listOf(film(4)),
                first.plusDays(12) to listOf(Watched("Better Call Saul", 5, 1..3)),
                first.plusDays(18) to listOf(film(5), film(6), Watched("Better Call Saul", 5, 4..4)),
                first.plusDays(19) to listOf(Watched("A home video of the trip")),
            ),
        )
    }

    /** Answers like TMDB does, from [movieInfos]. */
    val fakeTmdb = Tmdb("key") { path, query ->
        fun json(info: MovieInfo) = JSONObject().put("id", info.id).put("media_type", if (info.isShow) "tv" else "movie")
            .put(if (info.isShow) "name" else "title", info.name).put(if (info.isShow) "first_air_date" else "release_date", "${info.year}-01-01")
            .put("poster_path", info.poster).put("imdb_id", info.imdbId)
            .put("seasons", JSONArray(info.seasons.map { JSONObject().put("season_number", it.number).put("episode_count", it.episodes).put("poster_path", it.poster) }))
        val name = query.firstOrNull { it.first == "query" }?.second
        when {
            name != null -> JSONObject().put("results", JSONArray(movieInfos.filter { it.name.contains(name, ignoreCase = true) }.map(::json)))
            path.startsWith("find/") -> {
                val hits = movieInfos.filter { it.imdbId == path.removePrefix("find/") }
                JSONObject().put("movie_results", JSONArray(hits.filter { !it.isShow }.map(::json))).put("tv_results", JSONArray(hits.filter { it.isShow }.map(::json)))
            }
            else -> json(movieInfos.first { it.id == path.substringAfter('/').toInt() })
        }
    }

    /** A made-up poster: a colour of its own, a big circle and the name. */
    fun drawPoster(url: String): ByteArray {
        val file = url.substringAfterLast('/')
        val film = Regex("film(\\d)").find(file)?.groupValues?.get(1)?.toInt()
        val season = Regex("saul(\\d)").find(file)?.groupValues?.get(1)?.toInt() ?: 0
        val bitmap = Bitmap.createBitmap(342, 513, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor((if (film != null) films[film].third else 0xFFB8860B + season * 0x1800).toInt())
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x44FFFFFF }
        canvas.drawCircle(171f, 200f, 120f, paint)
        paint.apply { color = 0xFFFFFFFF.toInt(); textSize = 44f; textAlign = Paint.Align.CENTER; isFakeBoldText = true }
        (film?.let { films[it].first } ?: "Better Call Saul").split(' ').chunked(2).forEachIndexed { i, words -> canvas.drawText(words.joinToString(" "), 171f, 380f + i * 50f, paint) }
        return ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
    }

    /** Sets a `var x by mutableStateOf(…)` that only its view model may change. */
    fun Any.put(property: String, value: Any?) {
        val field = javaClass.getDeclaredField("$property\$delegate").apply { isAccessible = true }
        @Suppress("UNCHECKED_CAST")
        (field.get(this) as MutableState<Any?>).value = value
    }

    /** Leaves a never-ending load running, so the view model doesn't try to reach Google. */
    fun Any.holdLoading(job: String) {
        javaClass.getDeclaredField(job).apply { isAccessible = true }.set(this, Job())
    }

    fun Any.set(name: String, value: Any?) {
        javaClass.getDeclaredField(name).apply { isAccessible = true }.set(this, value)
    }

    val newTaskColor: Color = TASK_COLORS[4]
}
