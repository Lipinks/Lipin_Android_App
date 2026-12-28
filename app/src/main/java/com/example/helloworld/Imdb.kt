package com.example.helloworld

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

const val IMDB_APP = "com.imdb.mobile"

/** Opens a title ("tt0120689") in the IMDb app, or in the browser when the app isn't installed. */
fun openImdb(context: Context, id: String) {
    val page = Intent(Intent.ACTION_VIEW, Uri.parse("https://www.imdb.com/title/$id/")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    try {
        context.startActivity(Intent(page).setPackage(IMDB_APP))
    } catch (e: ActivityNotFoundException) {
        try {
            context.startActivity(page)
        } catch (e: ActivityNotFoundException) {
            // No IMDb app and no browser: there's nothing to open it with.
        }
    }
}

/** IMDb's yellow badge; tapping it opens the title there. Shows nothing without an [id]. */
@Composable
fun ImdbButton(id: String?, title: String, modifier: Modifier = Modifier) {
    if (id == null) return
    val context = LocalContext.current
    Box(
        modifier = modifier
            .size(48.dp)
            .clip(TILE_SHAPE)
            .clickable(role = Role.Button) { openImdb(context, id) }
            .semantics { contentDescription = "Open $title on IMDb" },
        contentAlignment = Alignment.Center,
    ) {
        // The same size whatever the phone's text size is, like a picture.
        val size = with(LocalDensity.current) { 12.dp.toSp() }
        Text(
            text = "IMDb",
            fontSize = size,
            lineHeight = size,
            fontWeight = FontWeight.Black,
            color = Color.Black,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier
                .clearAndSetSemantics {}
                .background(Color(0xFFF5C518), RoundedCornerShape(4.dp))
                .padding(horizontal = 5.dp, vertical = 4.dp),
        )
    }
}
