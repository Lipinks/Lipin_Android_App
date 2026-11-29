package com.example.helloworld

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/**
 * One outfit photo, linked to a Shirt and a Pant from your Daily Routines dropdowns. Wearing it
 * means that day's Shirt (column W) and Pant (column X) hold those two values.
 */
data class Outfit(
    val id: String,
    /** The photo's file name in the app's wardrobe folder (and on Google Drive). */
    val photo: String,
    val shirt: String = "",
    val pant: String = "",
    /** The photo's Google Drive file, or null until it's backed up. */
    val driveId: String? = null,
    /** The photo's file name on Drive, to rename it when its Shirt or Pant changes. */
    val driveName: String? = null,
    /** When it was added. Outfits never worn keep this order at the front of the queue. */
    val addedAt: Long = 0,
) {
    /** Has both a Shirt and a Pant, so it can be picked and tracked. */
    val isLinked: Boolean get() = shirt.isNotBlank() && pant.isNotBlank()

    fun matches(worn: Worn): Boolean = isLinked && same(shirt, worn.shirt) && same(pant, worn.pant)

    private fun same(a: String, b: String) = a.trim().equals(b.trim(), ignoreCase = true)
}

/** What a day's row says you wore: Shirt (W) and Pant (X). */
data class Worn(val shirt: String, val pant: String)

/** An outfit's place in the queue, with when it was last worn and how often this year. */
data class QueuedOutfit(val outfit: Outfit, val lastWorn: LocalDate?, val timesWorn: Int)

/** Like your Canva board: the outfit worn longest ago first, today's at the end. */
object WardrobeQueue {

    /**
     * The linked outfits in queue order: never worn first (in the order you added them), then by
     * the day they were last worn, oldest first.
     */
    fun order(outfits: List<Outfit>, history: Map<LocalDate, Worn>): List<QueuedOutfit> {
        val days = history.entries.sortedBy { it.key }
        return outfits
            .filter { it.isLinked }
            .mapIndexed { index, outfit ->
                val worn = days.filter { outfit.matches(it.value) }
                Triple(index, outfit, worn)
            }
            .sortedWith(
                compareBy<Triple<Int, Outfit, List<Map.Entry<LocalDate, Worn>>>> { it.third.lastOrNull()?.key }
                    .thenBy { it.second.addedAt }
                    .thenBy { it.first }
            )
            .map { (_, outfit, worn) -> QueuedOutfit(outfit, worn.lastOrNull()?.key, worn.size) }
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

/** The outfit list as JSON: kept on the phone, and as outfits.json in the Drive backup. */
object WardrobeJson {

    /** [pendingDeletes] are Drive photos still to delete after outfits were removed offline. */
    fun encode(outfits: List<Outfit>, pendingDeletes: List<String> = emptyList()): String {
        val list = JSONArray()
        outfits.forEach { o ->
            list.put(
                JSONObject()
                    .put("id", o.id)
                    .put("photo", o.photo)
                    .put("shirt", o.shirt)
                    .put("pant", o.pant)
                    .put("driveId", o.driveId ?: JSONObject.NULL)
                    .put("driveName", o.driveName ?: JSONObject.NULL)
                    .put("addedAt", o.addedAt)
            )
        }
        val root = JSONObject().put("version", 1).put("outfits", list)
        if (pendingDeletes.isNotEmpty()) root.put("pendingDeletes", JSONArray(pendingDeletes))
        return root.toString()
    }

    data class Saved(val outfits: List<Outfit>, val pendingDeletes: List<String>)

    fun decode(text: String): Saved = try {
        val root = JSONObject(text)
        val list = root.optJSONArray("outfits") ?: JSONArray()
        val outfits = (0 until list.length()).mapNotNull { i ->
            val o = list.optJSONObject(i) ?: return@mapNotNull null
            val id = o.optString("id").takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val photo = o.optString("photo").takeIf { it.isNotBlank() } ?: return@mapNotNull null
            Outfit(
                id = id,
                photo = photo,
                shirt = o.optString("shirt"),
                pant = o.optString("pant"),
                driveId = if (o.isNull("driveId")) null else o.optString("driveId").takeIf { it.isNotBlank() },
                driveName = if (o.isNull("driveName")) null else o.optString("driveName").takeIf { it.isNotBlank() },
                addedAt = o.optLong("addedAt"),
            )
        }
        val deletes = root.optJSONArray("pendingDeletes")
        Saved(outfits, (0 until (deletes?.length() ?: 0)).mapNotNull { deletes?.optString(it)?.takeIf(String::isNotBlank) })
    } catch (e: JSONException) {
        Saved(emptyList(), emptyList())
    }
}
