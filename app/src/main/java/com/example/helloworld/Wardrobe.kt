package com.example.helloworld

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** What a photo shows, matching its column in the sheet: Shirt (W), Pant (X), T-Shirt (AD) or Shorts (AE). */
enum class GarmentKind(val field: RoutineField, val label: String, val plural: String, val emoji: String) {
    SHIRT(RoutineField.SHIRT, "Shirt", "Shirts", "👔"),
    PANT(RoutineField.PANT, "Pant", "Pants", "👖"),
    T_SHIRT(RoutineField.T_SHIRT, "T-Shirt", "T-Shirts", "👕"),
    SHORTS(RoutineField.SHORTS, "Shorts", "Shorts", "🩳"),
}

/**
 * One piece of clothing: a shirt, pant, T-shirt or shorts, named like its choice in your Daily
 * Routines dropdown. Wearing it means that day's cell for its kind holds [name].
 */
data class Garment(
    val id: String,
    /** The photo's file name in the app's wardrobe folder, or "" without a photo. */
    val photo: String,
    /** What it is, or null until you say. */
    val kind: GarmentKind? = null,
    /** Its dropdown choice in the sheet, or "" until you pick it. */
    val name: String = "",
    /** The photo's Google Drive file, or null until it's backed up. */
    val driveId: String? = null,
    /** The photo's file name on Drive, to rename it when its name changes. */
    val driveName: String? = null,
    /** When it was added. Ones never worn keep this order at the front of their queue. */
    val addedAt: Long = 0,
    /** Brand, colour, size …: its own columns in the Outfit Tracker tab. One that's empty is left out. */
    val details: Map<Detail, String> = emptyMap(),
) {
    /** Has a photo that isn't on Drive yet. */
    val needsBackup: Boolean get() = photo.isNotEmpty() && driveId == null

    /** Has a kind and a name, so it can be picked and tracked. */
    val isLinked: Boolean get() = kind != null && name.isNotBlank()

    fun wornIn(worn: Worn): Boolean = isLinked && kind != null && worn[kind].equals(name.trim(), ignoreCase = true)
}

/** What a day's row says you wore, by kind: Shirt (W), Pant (X), T-Shirt (AD) and Shorts (AE). */
data class Worn(private val names: Map<GarmentKind, String>) {
    constructor(vararg names: Pair<GarmentKind, String>) : this(names.toMap())

    /** The name in [kind]'s column, trimmed, or "". */
    operator fun get(kind: GarmentKind): String = names[kind].orEmpty().trim()

    /** Nothing in any of the clothes columns. */
    val isEmpty: Boolean get() = GarmentKind.entries.all { get(it).isEmpty() }

    companion object {
        /** The clothes in a day's form or saved row. */
        fun of(entry: DayEntry) = Worn(GarmentKind.entries.associateWith { entry.text(it.field) })
    }
}

/** A garment's place in its queue, with when it was last worn and how often this year. */
data class QueuedGarment(val garment: Garment, val lastWorn: LocalDate?, val timesWorn: Int)

/** Like your Canva board: worn longest ago first, today's at the end. One queue per kind (shirts, pants, …). */
object WardrobeQueue {

    /**
     * The linked garments of [kind] in queue order: never worn first (in the order you added
     * them), then by the day they were last worn, oldest first.
     */
    fun order(garments: List<Garment>, history: Map<LocalDate, Worn>, kind: GarmentKind): List<QueuedGarment> {
        val days = history.entries.sortedBy { it.key }
        return garments
            .withIndex()
            .filter { (_, g) -> g.kind == kind && g.isLinked }
            .map { (index, g) ->
                val worn = days.filter { g.wornIn(it.value) }
                Triple(index, QueuedGarment(g, worn.lastOrNull()?.key, worn.size), g.addedAt)
            }
            .sortedWith(compareBy<Triple<Int, QueuedGarment, Long>> { it.second.lastWorn }.thenBy { it.third }.thenBy { it.first })
            .map { it.second }
    }

    /** "Today", "Yesterday", "12 days ago", or "Never". */
    fun lastWornLabel(lastWorn: LocalDate?, today: LocalDate): String {
        if (lastWorn == null) return "Never"
        return when (val days = ChronoUnit.DAYS.between(lastWorn, today)) {
            0L -> "Today"
            1L -> "Yesterday"
            else -> if (days < 0) lastWorn.toString() else "$days days ago"
        }
    }
}

/** The phone's copy of the garment list, as JSON (the shared list is the Outfit Tracker tab). */
object WardrobeJson {

    /**
     * [Saved.pendingDeletes] are Drive photos still to bin after garments were removed offline;
     * [Saved.synced] and [Saved.syncedDetails] are what the Outfit Tracker tab said for each garment
     * at the last sync; [Saved.toList] are garments whose names still have to go in the sheet's dropdown.
     */
    fun encode(saved: Saved): String {
        val list = JSONArray()
        saved.garments.forEach { g ->
            list.put(
                JSONObject()
                    .put("id", g.id)
                    .put("photo", g.photo)
                    .put("kind", g.kind?.name ?: JSONObject.NULL)
                    .put("name", g.name)
                    .put("driveId", g.driveId ?: JSONObject.NULL)
                    .put("driveName", g.driveName ?: JSONObject.NULL)
                    .put("addedAt", g.addedAt)
                    .put("details", encodeDetails(g.details))
            )
        }
        val root = JSONObject().put("version", 2).put("garments", list)
        if (saved.pendingDeletes.isNotEmpty()) root.put("pendingDeletes", JSONArray(saved.pendingDeletes))
        if (saved.synced.isNotEmpty()) root.put("synced", JSONObject(saved.synced))
        if (saved.syncedDetails.isNotEmpty()) root.put("syncedDetails", JSONObject(saved.syncedDetails.mapValues { encodeDetails(it.value) }))
        if (saved.toList.isNotEmpty()) root.put("toList", JSONArray(saved.toList))
        return root.toString()
    }

    data class Saved(
        val garments: List<Garment> = emptyList(),
        val pendingDeletes: List<String> = emptyList(),
        val synced: Map<String, String> = emptyMap(),
        val syncedDetails: Map<String, Map<Detail, String>> = emptyMap(),
        val toList: List<String> = emptyList(),
    )

    private fun encodeDetails(details: Map<Detail, String>) = JSONObject(details.mapKeys { it.key.name })

    private fun decodeDetails(json: JSONObject?): Map<Detail, String> =
        Detail.entries.filter { json?.has(it.name) == true }.associateWith { json?.optString(it.name).orEmpty() }

    private fun strings(list: JSONArray?): List<String> =
        (0 until (list?.length() ?: 0)).mapNotNull { list?.optString(it)?.takeIf(String::isNotBlank) }

    fun decode(text: String): Saved = try {
        val root = JSONObject(text)
        // Version 1 called them outfits, each with a shirt and a pant.
        val list = root.optJSONArray("garments") ?: root.optJSONArray("outfits") ?: JSONArray()
        val garments = (0 until list.length()).mapNotNull { i ->
            val g = list.optJSONObject(i) ?: return@mapNotNull null
            val id = g.optString("id").takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val (kind, name) = kindAndName(g)
            Garment(
                id = id,
                photo = g.optString("photo"),
                kind = kind,
                name = name,
                driveId = text(g, "driveId"),
                driveName = text(g, "driveName"),
                addedAt = g.optLong("addedAt"),
                details = decodeDetails(g.optJSONObject("details")),
            )
        }
        val synced = root.optJSONObject("synced")
        val syncedDetails = root.optJSONObject("syncedDetails")
        Saved(
            garments = garments,
            pendingDeletes = strings(root.optJSONArray("pendingDeletes")),
            synced = synced?.keys()?.asSequence()?.associateWith { synced.optString(it) }.orEmpty(),
            syncedDetails = syncedDetails?.keys()?.asSequence()?.associateWith { decodeDetails(syncedDetails.optJSONObject(it)) }.orEmpty(),
            toList = strings(root.optJSONArray("toList")),
        )
    } catch (e: JSONException) {
        Saved()
    }

    private fun kindAndName(g: JSONObject): Pair<GarmentKind?, String> {
        if (g.has("kind")) {
            val kind = text(g, "kind")?.let { k -> GarmentKind.entries.firstOrNull { it.name == k } }
            return kind to g.optString("name")
        }
        // Version 1: keep it if only one of shirt and pant was set; otherwise it needs sorting again.
        val shirt = g.optString("shirt").trim()
        val pant = g.optString("pant").trim()
        return when {
            shirt.isNotEmpty() && pant.isEmpty() -> GarmentKind.SHIRT to shirt
            pant.isNotEmpty() && shirt.isEmpty() -> GarmentKind.PANT to pant
            else -> null to ""
        }
    }

    private fun text(g: JSONObject, key: String): String? = if (g.isNull(key)) null else g.optString(key).takeIf { it.isNotBlank() }
}
