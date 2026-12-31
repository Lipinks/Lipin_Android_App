package com.example.helloworld

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.staticCompositionLocalOf
import java.time.LocalDate

/** Settings kept on this phone. */
object AppSettings {
    private const val FILE = "lipin_settings"

    /** Left out of Android's backups and of the move to a new phone, by backup_rules.xml and data_extraction_rules.xml in res/xml. */
    internal const val PRIVATE_FILE = "lipin_private"
    private const val FINGERPRINT_UNLOCK = "fingerprint_unlock"
    private const val SIGNED_IN = "signed_in"
    private const val NO_WORK_LEFT = "no_work_left_until"

    /** Has the list's length in it, so a longer list goes to the sheet again for the days already there. */
    private const val FAMILY_MESSAGE = "family_message"
    private const val FAMILY_GROUP_LINK = "family_group_link"
    private const val FAMILY_GROUP_OPENED_AT = "family_group_opened_at"
    private const val ASKED_NOTIFICATIONS = "asked_notifications"
    private const val SCREEN_TIME_SAVED = "screen_time_top_${ScreenTime.TOP}_saved_until"
    private const val SCREEN_TIME_PROBLEM = "screen_time_problem"

    /** On unless you've turned it off in Others. */
    fun isLockEnabled(context: Context): Boolean = prefs(context).getBoolean(FINGERPRINT_UNLOCK, true)

    fun setLockEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(FINGERPRINT_UNLOCK, enabled).apply()
    }

    /** Whether the last start got into your sheet, so the next one can open the day without waiting. */
    fun wasSignedIn(context: Context): Boolean = prefs(context).getBoolean(SIGNED_IN, false)

    fun setSignedIn(context: Context, signedIn: Boolean) {
        if (wasSignedIn(context) != signedIn) prefs(context).edit().putBoolean(SIGNED_IN, signedIn).apply()
    }

    /** The last day (as an epoch day) whose "No work" remarks you chose to leave under another task. */
    fun noWorkLeftUntil(context: Context): Long = prefs(context).getLong(NO_WORK_LEFT, Long.MIN_VALUE)

    fun setNoWorkLeftUntil(context: Context, epochDay: Long) {
        prefs(context).edit().putLong(NO_WORK_LEFT, epochDay).apply()
    }

    /** The last day whose top apps went to the sheet, or null if none has yet. */
    fun screenTimeSavedUntil(context: Context): LocalDate? =
        prefs(context).getLong(SCREEN_TIME_SAVED, Long.MIN_VALUE).takeIf { it != Long.MIN_VALUE }?.let(LocalDate::ofEpochDay)

    fun setScreenTimeSaved(context: Context, until: LocalDate) {
        prefs(context).edit().putLong(SCREEN_TIME_SAVED, until.toEpochDay()).remove(SCREEN_TIME_PROBLEM).apply()
    }

    /** Why the last try to save top apps failed, or null if it didn't. */
    fun screenTimeProblem(context: Context): String? = prefs(context).getString(SCREEN_TIME_PROBLEM, null)

    fun setScreenTimeProblem(context: Context, problem: String) {
        prefs(context).edit().putString(SCREEN_TIME_PROBLEM, problem).apply()
    }

    /** What to tell your family when you reach the office, or empty not to be asked. */
    fun familyMessage(context: Context): String = prefs(context).getString(FAMILY_MESSAGE, null) ?: FamilyMessage.DEFAULT

    fun setFamilyMessage(context: Context, message: String) {
        prefs(context).edit().putString(FAMILY_MESSAGE, message).apply()
    }

    /** The family group's invite link as you pasted it, or empty. Kept only on this phone and out of its backups: anyone with it can join. */
    fun familyGroupLink(context: Context): String = privatePrefs(context).getString(FAMILY_GROUP_LINK, null).orEmpty()

    fun setFamilyGroupLink(context: Context, link: String) {
        privatePrefs(context).edit().putString(FAMILY_GROUP_LINK, link).apply()
        // Another link gets its own first try.
        prefs(context).edit().remove(FAMILY_GROUP_OPENED_AT).apply()
    }

    /** When Tell family last opened the group by its link, in epoch milliseconds, or 0 if it hasn't. */
    fun familyGroupOpenedAt(context: Context): Long = prefs(context).getLong(FAMILY_GROUP_OPENED_AT, 0)

    fun setFamilyGroupOpenedAt(context: Context, at: Long) {
        prefs(context).edit().putLong(FAMILY_GROUP_OPENED_AT, at).apply()
    }

    /** Whether Android's "allow notifications?" has been shown. It's only asked once by itself. */
    fun askedNotifications(context: Context): Boolean = prefs(context).getBoolean(ASKED_NOTIFICATIONS, false)

    fun setAskedNotifications(context: Context) {
        prefs(context).edit().putBoolean(ASKED_NOTIFICATIONS, true).apply()
    }

    /**
     * The settings Android may back up. The invite link was among them at first, so whatever is read
     * first after that update moves it out, before a backup can take it.
     */
    private fun prefs(context: Context): SharedPreferences {
        val settings = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        val link = settings.getString(FAMILY_GROUP_LINK, null) ?: return settings
        val private = context.getSharedPreferences(PRIVATE_FILE, Context.MODE_PRIVATE)
        // Stored there before it's removed here, so being stopped in between can't lose it.
        if (private.contains(FAMILY_GROUP_LINK) || private.edit().putString(FAMILY_GROUP_LINK, link).commit()) {
            settings.edit().remove(FAMILY_GROUP_LINK).commit()
        }
        return settings
    }

    private fun privatePrefs(context: Context): SharedPreferences {
        prefs(context) // moves the link over first, if it's still there
        return context.getSharedPreferences(PRIVATE_FILE, Context.MODE_PRIVATE)
    }
}

/** Lets the Others screen turn the fingerprint lock on and off. [MainActivity] provides it. */
interface AppLockSettings {
    /** Whether Lipin asks for your fingerprint when it opens. */
    val enabled: Boolean

    /**
     * Turns the lock on, or off once you've confirmed with your fingerprint (or phone PIN).
     * [onDone] gets a message to show, or null when you cancelled.
     */
    fun change(enabled: Boolean, onDone: (String?) -> Unit)
}

val LocalAppLock = staticCompositionLocalOf<AppLockSettings?> { null }
