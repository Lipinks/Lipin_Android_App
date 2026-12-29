package com.example.helloworld

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri

/**
 * Your family group in Arattai, for sharing your live location. Arattai lets no other app start
 * that, so Lipin takes you to the group and you share it there.
 */
object FamilyGroup {
    private val LINK = Regex("""(?<![\w.-])(aratt\.ai|(?:chat|web)\.arattai\.in)(/[^\s"'<>]+)""", RegexOption.IGNORE_CASE)

    /** The Arattai link in what you pasted, which may be a whole invitation, or null without one. */
    fun link(pasted: String): String? = LINK.find(pasted)?.let { found ->
        val (host, path) = found.destructured
        "https://${host.lowercase()}${path.trimEnd('.', ',', ')', '!')}".takeIf { path.trim('/', '.', ',', ')', '!').isNotEmpty() }
    }
}

/** Opens the group at [link], or Arattai's chats without one. False if Arattai isn't there. */
fun openFamilyGroup(context: Context, link: String?): Boolean {
    val chats = context.packageManager.getLaunchIntentForPackage(ARATTAI_APP)
    val group = link?.let { Intent(Intent.ACTION_VIEW, Uri.parse(it)).setPackage(ARATTAI_APP).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
    return listOfNotNull(group, chats).any { page ->
        try {
            context.startActivity(page)
            true
        } catch (e: ActivityNotFoundException) {
            false
        }
    }
}
