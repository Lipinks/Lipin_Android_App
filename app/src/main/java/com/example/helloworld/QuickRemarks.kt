package com.example.helloworld

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONException
import java.io.IOException

/**
 * Quick actions under the expense form's Remarks: tap one to fill Remarks with its text. The list
 * is yours to change; these are just the starting three.
 */
object QuickRemarks {
    val DEFAULTS = listOf("Bike stand", "Mobile recharge", "Petrol")

    /** [text] tidied up for a chip (trimmed, single spaces), or null if nothing is left. */
    fun clean(text: String): String? = text.trim().replace(WHITESPACE, " ").takeIf { it.isNotEmpty() }

    /** Why [text] can't be saved (as a new one, or in place of [replacing]), or null when it can. */
    fun problem(items: List<String>, text: String, replacing: String? = null): String? {
        val cleaned = clean(text) ?: return "Type the text first."
        val taken = items.any { it.equals(cleaned, ignoreCase = true) && !it.equals(replacing, ignoreCase = true) }
        return if (taken) "“$cleaned” is already a quick action." else null
    }

    /** Adds [text] at the end, unless it's blank or already there. */
    fun add(items: List<String>, text: String): List<String> {
        val cleaned = clean(text) ?: return items
        return if (problem(items, cleaned) == null) items + cleaned else items
    }

    /** Changes [old] to [text] in the same place, unless that would be blank or a duplicate. */
    fun edit(items: List<String>, old: String, text: String): List<String> {
        val cleaned = clean(text) ?: return items
        if (old !in items || problem(items, cleaned, replacing = old) != null) return items
        return items.map { if (it == old) cleaned else it }
    }

    fun delete(items: List<String>, item: String): List<String> = items - item

    /** Puts a deleted [item] back where it was (Undo). */
    fun restore(items: List<String>, item: String, index: Int): List<String> {
        if (items.any { it.equals(item, ignoreCase = true) }) return items
        return items.toMutableList().apply { add(index.coerceIn(0, size), item) }
    }

    fun encode(items: List<String>): String = JSONArray(items).toString()

    /** The saved list; the starting three if nothing was ever saved (or it can't be read). */
    fun decode(saved: String?): List<String> {
        if (saved == null) return DEFAULTS
        return try {
            val array = JSONArray(saved)
            (0 until array.length()).mapNotNull { clean(array.optString(it)) }.distinct()
        } catch (e: JSONException) {
            DEFAULTS
        }
    }

    private val WHITESPACE = Regex("\\s+")
}

private val Context.quickRemarksDataStore by preferencesDataStore(name = "quick_remarks")
private val QUICK_REMARKS = stringPreferencesKey("items")

/** Keeps the quick actions on this phone, so they survive restarts. Never touches your sheets. */
class QuickRemarksStore(private val context: Context) {

    val items: Flow<List<String>> = context.quickRemarksDataStore.data
        .catch { e -> if (e is IOException) emit(emptyPreferences()) else throw e }
        .map { prefs -> QuickRemarks.decode(prefs[QUICK_REMARKS]) }

    suspend fun update(change: (List<String>) -> List<String>) {
        context.quickRemarksDataStore.edit { prefs ->
            prefs[QUICK_REMARKS] = QuickRemarks.encode(change(QuickRemarks.decode(prefs[QUICK_REMARKS])))
        }
    }
}
