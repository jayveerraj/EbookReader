package com.jayveerraj.ebookreader

import android.content.Context
import android.net.Uri
import android.util.Xml
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.xmlpull.v1.XmlPullParser
import java.io.File
import java.io.FileNotFoundException
import java.io.InputStream
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipException
import java.util.zip.ZipFile

class BookOpenException(val reason: Reason, cause: Throwable? = null) : Exception(reason.name, cause) {
    enum class Reason { NotFound, Drm, Damaged, Unsupported }
}

/** An open EPUB book. Files are read straight from the zip when the reader needs them; nothing is unpacked to storage. */
class EpubBook private constructor(
    private val zip: ZipFile,
    private val tempCopy: File?,
    private val entries: Map<String, ZipEntry>,
    private val mediaTypes: Map<String, String>,
    val title: String,
    val author: String,
    /** The chapters in reading order, as paths inside the book. */
    val spine: List<String>,
    val toc: List<TocEntry>,
) {
    private val chapters = spine.withIndex().associate { it.value to it.index }
    private val lowerCase = entries.keys.associateBy { it.lowercase() }

    /** The chapter number of the file at [path], or -1 if it isn't a chapter. */
    fun chapterOf(path: String): Int = chapters[path] ?: lowerCase[path.lowercase()]?.let(chapters::get) ?: -1

    /** The table of contents entry that [chapter] belongs to, or -1. */
    fun tocIndexOf(chapter: Int): Int = toc.indexOfLast { chapterOf(it.path) in 0..chapter }

    /** The title of [chapter] from the table of contents, or "" if it has none. */
    fun chapterTitle(chapter: Int): String = toc.getOrNull(tocIndexOf(chapter))?.title.orEmpty()

    fun mediaType(path: String): String =
        mediaTypes[path]?.takeIf { it.isNotEmpty() } ?: MEDIA_TYPES[path.substringAfterLast('.').lowercase()] ?: "application/octet-stream"

    /** The file at [path], never unpacking more than the size limit, or null if the book has no such file. */
    fun open(path: String): InputStream? {
        val entry = entries[path] ?: lowerCase[path.lowercase()]?.let(entries::get) ?: return null
        return LimitedInputStream(zip.getInputStream(entry), ZipGuard.MAX_ENTRY_BYTES)
    }

    fun close() {
        try {
            zip.close()
        } catch (e: Exception) {
            // Already closed.
        }
        tempCopy?.delete()
    }

    companion object {
        private const val TEMP_PREFIX = "opened-"
        private const val MAX_XML_BYTES = 16L * 1024 * 1024
        private val MEDIA_TYPES = mapOf(
            "xhtml" to "application/xhtml+xml", "xht" to "application/xhtml+xml", "html" to "text/html", "htm" to "text/html",
            "css" to "text/css", "svg" to "image/svg+xml", "jpg" to "image/jpeg", "jpeg" to "image/jpeg", "png" to "image/png",
            "gif" to "image/gif", "webp" to "image/webp", "ttf" to "font/ttf", "otf" to "font/otf", "woff" to "font/woff",
            "woff2" to "font/woff2",
        )

        /** Removes copies left behind if the app was stopped while a book was open. */
        fun deleteTempCopies(context: Context) {
            context.cacheDir.listFiles { file -> file.name.startsWith(TEMP_PREFIX) }?.forEach { it.delete() }
        }

        suspend fun open(context: Context, uri: Uri): EpubBook = withContext(Dispatchers.IO) {
            val (zip, copy) = openZip(context, uri)
            try {
                read(zip, copy)
            } catch (e: Exception) {
                zip.close()
                copy?.delete()
                throw e as? BookOpenException ?: BookOpenException(BookOpenException.Reason.Damaged, e)
            }
        }

        private fun openZip(context: Context, uri: Uri): Pair<ZipFile, File?> {
            val descriptor = try {
                context.contentResolver.openFileDescriptor(uri, "r") ?: throw FileNotFoundException(uri.toString())
            } catch (e: FileNotFoundException) {
                throw BookOpenException(BookOpenException.Reason.NotFound, e)
            } catch (e: SecurityException) {
                // Access to a recent book was taken back, for example after the file was moved.
                throw BookOpenException(BookOpenException.Reason.NotFound, e)
            }
            descriptor.use {
                if (it.statSize >= 0) {
                    try {
                        // Reads the shared file directly, without a copy, when it can be opened again by path.
                        return ZipFile(File("/proc/self/fd/${it.fd}")) to null
                    } catch (e: Exception) {
                        // Not allowed or not seekable: fall back to a private copy.
                    }
                }
            }
            // Some apps share a stream that can only be read from start to end, but a zip needs
            // to be read in any order, so the book is read from a private copy instead.
            val copy = copyToCache(context, uri)
            try {
                return ZipFile(copy) to copy
            } catch (e: Exception) {
                val reason = if (e is ZipException && !isZip(copy)) BookOpenException.Reason.Unsupported else BookOpenException.Reason.Damaged
                copy.delete()
                throw BookOpenException(reason, e)
            }
        }

        private fun read(zip: ZipFile, copy: File?): EpubBook {
            if (!ZipGuard.isSafe(zip.entries().asSequence().map { it.name to it.size })) {
                throw BookOpenException(BookOpenException.Reason.Damaged)
            }
            val entries = zip.entries().asSequence()
                .filter { !it.isDirectory }
                .mapNotNull { entry -> BookPaths.normalize(entry.name)?.let { it to entry } }
                .toMap()
            val encryption = entries["META-INF/encryption.xml"]
            if ("META-INF/rights.xml" in entries || (encryption != null && parse(zip, encryption, EpubParser::isDrmProtected))) {
                throw BookOpenException(BookOpenException.Reason.Drm)
            }
            val container = entries["META-INF/container.xml"] ?: throw BookOpenException(BookOpenException.Reason.Unsupported)
            val opfPath = parse(zip, container, EpubParser::rootFile) ?: throw BookOpenException(BookOpenException.Reason.Unsupported)
            val opfEntry = entries[opfPath] ?: throw BookOpenException(BookOpenException.Reason.Damaged)
            val opf = parse(zip, opfEntry) { EpubParser.opf(it, opfPath) }
            val spine = opf.spine.filter { it in entries }
            if (spine.isEmpty()) throw BookOpenException(BookOpenException.Reason.Damaged)

            // A broken table of contents shouldn't stop the book from opening.
            fun tableOfContents(path: String?, read: (XmlPullParser, String) -> List<TocEntry>): List<TocEntry> {
                val entry = path?.let(entries::get) ?: return emptyList()
                return try {
                    parse(zip, entry) { read(it, path) }.filter { it.path in entries }
                } catch (e: Exception) {
                    emptyList()
                }
            }
            val toc = tableOfContents(opf.navPath, EpubParser::nav)
                .ifEmpty { tableOfContents(opf.ncxPath, EpubParser::ncx) }
                .ifEmpty { spine.map { TocEntry("", it, null, 0) } }

            return EpubBook(zip, copy, entries, opf.mediaTypes, opf.title, opf.author, spine, toc)
        }

        private fun <T> parse(zip: ZipFile, entry: ZipEntry, read: (XmlPullParser) -> T): T =
            LimitedInputStream(zip.getInputStream(entry), MAX_XML_BYTES).use { input ->
                read(EpubParser.configure(Xml.newPullParser()).apply { setInput(input, null) })
            }

        private fun copyToCache(context: Context, uri: Uri): File {
            val copy = File(context.cacheDir, TEMP_PREFIX + UUID.randomUUID() + ".epub")
            try {
                val input = context.contentResolver.openInputStream(uri) ?: throw FileNotFoundException(uri.toString())
                LimitedInputStream(input, ZipGuard.MAX_TOTAL_BYTES).use { from -> copy.outputStream().use { to -> from.copyTo(to) } }
            } catch (e: Exception) {
                copy.delete()
                throw BookOpenException(BookOpenException.Reason.Damaged, e)
            }
            return copy
        }

        private fun isZip(file: File): Boolean = try {
            val magic = ByteArray(4)
            file.inputStream().use { it.read(magic) } == 4 && magic.contentEquals(byteArrayOf(0x50, 0x4B, 0x03, 0x04))
        } catch (e: Exception) {
            false
        }
    }
}
