package com.jayveerraj.ebookreader

import android.app.Application
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class OpenBook(
    val uri: Uri,
    val book: EpubBook,
    val title: String,
    val startChapter: Int,
    val startFraction: Float,
    /** Opened from another app ("Open with" or share), so going back returns to that app. */
    val external: Boolean,
    /** The app may keep reading this book later, so it is listed under Recent. */
    val remembered: Boolean,
)

class ReaderViewModel(application: Application) : AndroidViewModel(application) {
    private val app get() = getApplication<Application>()
    private val prefs = application.getSharedPreferences("reader", Context.MODE_PRIVATE)

    var recents by mutableStateOf(RecentBooks.decode(prefs.getString(KEY_RECENTS, null)))
        private set
    var document by mutableStateOf<OpenBook?>(null)
        private set
    var loading by mutableStateOf(false)
        private set
    var error by mutableStateOf<Int?>(null)
        private set
    var settings by mutableStateOf(loadSettings())
        private set

    /** Where the reader is, kept up to date by the viewer. */
    var currentChapter = 0
    var currentFraction = 0f

    /** Removes copies left from last time; finished before a new copy can be made. */
    private val cleanup = viewModelScope.launch(Dispatchers.IO) { EpubBook.deleteTempCopies(app) }

    fun open(uri: Uri, external: Boolean) {
        if (loading) return
        closeDocument()
        loading = true
        error = null
        viewModelScope.launch {
            val remembered = keepAccess(uri)
            try {
                cleanup.join()
                val book = EpubBook.open(app, uri)
                val title = book.title.ifBlank { displayName(uri) }
                val saved = recents.firstOrNull { it.uri == uri.toString() }?.takeIf { it.chapter in book.spine.indices }
                currentChapter = saved?.chapter ?: 0
                currentFraction = saved?.fraction ?: 0f
                document = OpenBook(uri, book, title, currentChapter, currentFraction, external, remembered)
                savePosition()
            } catch (e: BookOpenException) {
                error = when (e.reason) {
                    BookOpenException.Reason.NotFound -> R.string.error_not_found
                    BookOpenException.Reason.Drm -> R.string.error_drm
                    BookOpenException.Reason.Damaged -> R.string.error_damaged
                    BookOpenException.Reason.Unsupported -> R.string.error_unsupported
                }
                if (e.reason == BookOpenException.Reason.NotFound) {
                    recents.firstOrNull { it.uri == uri.toString() }?.let(::remove)
                }
                if (remembered && recents.none { it.uri == uri.toString() }) releaseAccess(uri)
            } finally {
                loading = false
            }
        }
    }

    /** Remembers where the reader is, so the book opens there next time. */
    fun savePosition() {
        val doc = document ?: return
        if (!doc.remembered) return
        val book = doc.book
        val entry = RecentBook(
            uri = doc.uri.toString(),
            title = doc.title,
            author = book.author,
            chapter = currentChapter,
            fraction = currentFraction,
            chapterTitle = book.chapterTitle(currentChapter),
        )
        updateRecents(RecentBooks.add(recents, entry))
    }

    fun closeDocument() {
        val doc = document ?: return
        savePosition()
        document = null
        doc.book.close()
    }

    fun remove(book: RecentBook) {
        updateRecents(recents.filter { it.uri != book.uri })
    }

    fun clearRecents() {
        updateRecents(emptyList())
    }

    fun clearError() {
        error = null
    }

    fun updateSettings(new: ReaderSettings) {
        settings = new
        prefs.edit {
            putInt(KEY_TEXT_ZOOM, new.textZoom)
            putString(KEY_THEME, new.theme.name)
            putString(KEY_LINE_SPACING, new.lineSpacing.name)
        }
    }

    override fun onCleared() {
        closeDocument()
    }

    private fun loadSettings() = ReaderSettings(
        textZoom = prefs.getInt(KEY_TEXT_ZOOM, 100).coerceIn(ReaderSettings.MIN_ZOOM, ReaderSettings.MAX_ZOOM),
        theme = ReaderTheme.entries.firstOrNull { it.name == prefs.getString(KEY_THEME, null) } ?: ReaderTheme.Light,
        lineSpacing = LineSpacing.entries.firstOrNull { it.name == prefs.getString(KEY_LINE_SPACING, null) } ?: LineSpacing.Normal,
    )

    private fun updateRecents(books: List<RecentBook>) {
        val kept = books.map { it.uri }.toSet()
        // Books that drop off the list are no longer readable by the app.
        recents.filter { it.uri !in kept && it.uri != document?.uri?.toString() }.forEach { releaseAccess(Uri.parse(it.uri)) }
        recents = books
        prefs.edit { putString(KEY_RECENTS, RecentBooks.encode(books)) }
    }

    /** Asks to keep read access after the app closes; only possible for books picked in the system file picker (and some apps). */
    private fun keepAccess(uri: Uri): Boolean {
        val resolver = app.contentResolver
        try {
            resolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (e: SecurityException) {
            // Not offered by the app that shared the book.
        }
        return resolver.persistedUriPermissions.any { it.uri == uri && it.isReadPermission }
    }

    private fun releaseAccess(uri: Uri) {
        try {
            app.contentResolver.releasePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (e: SecurityException) {
            // Already gone.
        }
    }

    private suspend fun displayName(uri: Uri): String = withContext(Dispatchers.IO) {
        val fromProvider = try {
            app.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
        } catch (e: Exception) {
            null
        }
        (fromProvider?.takeIf { it.isNotBlank() } ?: uri.lastPathSegment?.substringAfterLast('/') ?: "eBook").removeSuffix(".epub")
    }

    private companion object {
        const val KEY_RECENTS = "recent_books"
        const val KEY_TEXT_ZOOM = "text_zoom"
        const val KEY_THEME = "theme"
        const val KEY_LINE_SPACING = "line_spacing"
    }
}
