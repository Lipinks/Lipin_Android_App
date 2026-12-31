package com.example.helloworld

import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.CommonStatusCodes
import java.io.IOException

/**
 * Turns an error into a sentence that says what to check. [tabName] and [idSetting] name
 * the tab and the setting involved, which differ between the routine and expenses sheets.
 */
fun friendlyMessage(
    e: Exception,
    packageName: String,
    tabName: String = SheetConfig.tabName(SheetConfig.thisYear),
    idSetting: String = "SPREADSHEET_ID in SheetConfig",
): String {
    val message = e.message.orEmpty()
    return when {
        e is ApiException && e.statusCode == CommonStatusCodes.DEVELOPER_ERROR ->
            "Google doesn't recognise this app. In Google Cloud, check that the Android OAuth " +
                "client has package name $packageName and the SHA-1 fingerprint of the computer " +
                "that built it."
        e is ApiException && e.statusCode == CommonStatusCodes.NETWORK_ERROR ->
            "No internet connection."
        e is ApiException ->
            "Google sign-in failed (code ${e.statusCode})."
        e is SheetsApiException && e.isMissingTab ->
            // Google names the tab it looked for, which is the surest one to show.
            "Your sheet has no tab named '${MISSING_TAB.find(message)?.groupValues?.get(1)?.replace("''", "'") ?: tabName}'. " +
                "Add it, laid out like last year's tab."
        e is SheetsApiException && e.httpCode == 400 && "not supported for this document" in message ->
            "This file is stored in Drive as Excel (.xlsx), which the Sheets API can't use. Open it " +
                "in Google Sheets, choose File → Save as Google Sheets, and put the new file's ID " +
                "in SheetConfig.kt ($idSetting)."
        e is SheetsApiException && e.httpCode == 401 ->
            "Your Google sign-in expired. Tap refresh."
        e is SheetsApiException && e.httpCode == 404 ->
            "Sheet not found. Check $idSetting (SheetConfig.kt)."
        e is SheetsApiException ->
            "Google Sheets error ${e.httpCode}: $message"
        e is SheetLayoutException || e is RowMissingException || e is SignInNeededException ||
            e is EntryChangedException || e is ReadOnlyException ->
            message
        e is IOException ->
            "Couldn't reach Google. Check your internet connection."
        else ->
            "Something went wrong: ${e.message ?: e.javaClass.simpleName}"
    }
}

private val MISSING_TAB = Regex("""Unable to parse range: '?(.+?)'?!""")

/** Said when a change reached the sheet but reading it back failed. What went wrong follows it. */
const val SAVED_NOT_REFRESHED = "It's saved in your sheet, but this page couldn't be refreshed. Tap refresh."

/** Google wants you to sign in again before the app can use the sheet. */
class SignInNeededException : Exception("Google needs you to sign in again. Open the Daily entry tab.")
