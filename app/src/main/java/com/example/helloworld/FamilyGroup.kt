package com.example.helloworld

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast

/**
 * Your family group in Arattai, for your live location and your message. Arattai lets no other app
 * share or send them, so Lipin takes you to the group and you do that there.
 */
object FamilyGroup {
    const val COPIED = "Message copied. Paste it in the group and send."

    /**
     * Telling your family again this long after the link was opened is taken to mean it didn't open
     * the group. Sooner is a double tap, and later is other news.
     */
    val SECOND_TRY_MS = 3_000L until 10 * 60 * 1000L

    private val LINK = Regex("""(?<![\w.-])(aratt\.ai|(?:chat|web)\.arattai\.in)(/[^\s"'<>]+)""", RegexOption.IGNORE_CASE)

    /** The Arattai link in what you pasted, which may be a whole invitation, or null without one. */
    fun link(pasted: String): String? = LINK.find(pasted)?.let { found ->
        val (host, path) = found.destructured
        "https://${host.lowercase()}${path.trimEnd('.', ',', ')', '!')}".takeIf { path.trim('/', '.', ',', ')', '!').isNotEmpty() }
    }
}

/** Opens your family group, or Arattai's chats without its link. False if Arattai isn't there. */
fun openFamilyGroup(context: Context): Boolean = openGroupLink(context) || context.packageManager.getLaunchIntentForPackage(ARATTAI_APP)?.let { open(context, it) } == true

/**
 * Takes [text] to your family group. A group's link can't carry a message, so it's copied for you to
 * paste there; without a link you pick the group on Arattai's share page, with the message ready.
 *
 * Lipin can't see what Arattai did with the link: one that was reset or is wrong opens no group, and
 * Arattai still counts as opened. So telling them again within [FamilyGroup.SECOND_TRY_MS] goes to
 * the share page, which needs no link.
 */
fun tellFamilyGroup(context: Context, text: String, now: Long = System.currentTimeMillis()): Boolean {
    val again = now - AppSettings.familyGroupOpenedAt(context) in FamilyGroup.SECOND_TRY_MS
    if (again || !openGroupLink(context)) return openArattai(context, text)
    AppSettings.setFamilyGroupOpenedAt(context, now)
    context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Message for your family", text))
    Toast.makeText(context.applicationContext, FamilyGroup.COPIED, Toast.LENGTH_LONG).show()
    return true
}

/** False without a link, or if Arattai won't open it. */
private fun openGroupLink(context: Context): Boolean {
    val link = FamilyGroup.link(AppSettings.familyGroupLink(context)) ?: return false
    return open(context, Intent(Intent.ACTION_VIEW, Uri.parse(link)).setPackage(ARATTAI_APP).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}

private fun open(context: Context, page: Intent): Boolean = try {
    context.startActivity(page)
    true
} catch (e: ActivityNotFoundException) {
    false
}
