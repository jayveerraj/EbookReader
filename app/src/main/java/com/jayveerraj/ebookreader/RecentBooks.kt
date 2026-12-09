package com.jayveerraj.ebookreader

/** A book the user opened before. [chapter] is zero-based; [fraction] is how far down that chapter (0 to 1). */
data class RecentBook(
    val uri: String,
    val title: String,
    val author: String,
    val chapter: Int,
    val fraction: Float,
    val chapterTitle: String,
)

object RecentBooks {
    const val MAX = 20

    /** One book per line: `chapter<TAB>fraction<TAB>uri<TAB>title<TAB>author<TAB>chapterTitle`. */
    fun encode(books: List<RecentBook>): String =
        books.joinToString("\n") {
            listOf(it.chapter, it.fraction, it.uri, clean(it.title), clean(it.author), clean(it.chapterTitle)).joinToString("\t")
        }

    fun decode(text: String?): List<RecentBook> =
        text.orEmpty().lineSequence().mapNotNull { line ->
            val parts = line.split('\t', limit = 6)
            if (parts.size != 6 || parts[2].isBlank()) return@mapNotNull null
            RecentBook(
                uri = parts[2],
                title = parts[3],
                author = parts[4],
                chapter = parts[0].toIntOrNull()?.coerceAtLeast(0) ?: 0,
                fraction = parts[1].toFloatOrNull()?.takeIf { !it.isNaN() }?.coerceIn(0f, 1f) ?: 0f,
                chapterTitle = parts[5],
            )
        }.toList()

    /** Puts [book] at the top, replacing an older entry for the same book, and keeps at most [MAX]. */
    fun add(books: List<RecentBook>, book: RecentBook): List<RecentBook> =
        (listOf(book) + books.filter { it.uri != book.uri }).take(MAX)

    private fun clean(text: String) = text.replace('\t', ' ').replace('\n', ' ').replace('\r', ' ')
}
