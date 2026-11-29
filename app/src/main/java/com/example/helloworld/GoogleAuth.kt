package com.example.helloworld

import android.content.Context
import com.google.android.gms.auth.api.identity.AuthorizationClient
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
import kotlinx.coroutines.tasks.await

/** Asks Google Play services for permission to use your Google Sheets, and for access tokens. */
class GoogleAuth(context: Context) {

    val client: AuthorizationClient = Identity.getAuthorizationClient(context)

    // Read and write access to your Google Sheets.
    val request: AuthorizationRequest = AuthorizationRequest.builder()
        .setRequestedScopes(listOf(Scope("https://www.googleapis.com/auth/spreadsheets")))
        .build()

    /**
     * Calendar access, asked for separately and only when first needed (saving a happy day):
     * the names of your calendars, and events on calendars you own.
     */
    val calendarRequest: AuthorizationRequest = AuthorizationRequest.builder()
        .setRequestedScopes(
            listOf(
                Scope("https://www.googleapis.com/auth/calendar.calendarlist.readonly"),
                Scope("https://www.googleapis.com/auth/calendar.events.owned"),
            )
        )
        .build()

    /**
     * Google Drive access for the outfit photo backup, asked for when first needed. It's full
     * Drive access, so the app can find your own "Outfits" folder; the app only ever touches that
     * folder and the photos it puts there.
     */
    val driveRequest: AuthorizationRequest = AuthorizationRequest.builder()
        .setRequestedScopes(listOf(Scope("https://www.googleapis.com/auth/drive")))
        .build()

    /** Returns a fresh access token, or null if Google needs you to sign in again. */
    suspend fun accessToken(): String? {
        val result = client.authorize(request).await()
        return if (result.hasResolution()) null else result.accessToken
    }
}
