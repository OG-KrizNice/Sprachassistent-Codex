package de.kriz.sprachassistent

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.Bundle
import android.os.Process
import kotlinx.coroutines.runBlocking

/** Local, signed inter-app entry point. It exposes text inference only. */
class WeltblickSummaryProvider : ContentProvider() {
    override fun onCreate() = true

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle {
        val app = requireNotNull(context).applicationContext as AssistantApplication
        app.enforceCallingPermission(PERMISSION, "Weltblick-Signatur erforderlich")
        if (callingPackage != WELTBLICK_PACKAGE || android.os.Binder.getCallingUid() == Process.myUid()) {
            throw SecurityException("Nur die signierte Weltblick-App ist zugelassen.")
        }
        if (method == "status") {
            return Bundle().apply { putBoolean("ready", ModelDownloader(app).isInstalled) }
        }
        val text = extras?.getString("text").orEmpty().trim()
        require(method in setOf("summarize", "compare", "translate") &&
            text.length in (if (method == "translate") 1..2200 else 20..18000))
        return Bundle().apply {
            try {
                putString("summary", runBlocking { app.analysis.processNews(text, method) })
            } catch (error: Exception) {
                putString("error", error.message ?: "Lokale Auswertung fehlgeschlagen.")
            }
        }
    }

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0

    private companion object {
        const val PERMISSION = "de.kriz.sprachassistent.permission.WELTBLICK_SUMMARY"
        const val WELTBLICK_PACKAGE = "de.kriz.weltblick"
    }
}
