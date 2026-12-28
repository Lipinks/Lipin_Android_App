package com.example.helloworld

import android.content.Context
import androidx.compose.runtime.staticCompositionLocalOf

/** Settings kept on this phone. */
object AppSettings {
    private const val FILE = "lipin_settings"
    private const val FINGERPRINT_UNLOCK = "fingerprint_unlock"
    private const val SIGNED_IN = "signed_in"
    private const val NO_WORK_LEFT = "no_work_left_until"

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

    private fun prefs(context: Context) = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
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
