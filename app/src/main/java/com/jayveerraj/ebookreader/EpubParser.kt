package com.jayveerraj.ebookreader

import org.xmlpull.v1.XmlPullParser

/** An entry in the table of contents. [depth] is 0 for top-level entries. */
data class TocEntry(val title: String, val path: String, val fragment: String?, val depth: Int)

/** What the book's package file (OPF) says about it. */
data class Opf(
    val title: String,
    val author: String,
    /** The chapters in reading order, as paths inside the book. */
    val spine: List<String>,
    /** The media type of each file listed in the book, by path. */
    val mediaTypes: Map<String, String>,
    /** The EPUB 3 table of contents (nav.xhtml). */
    val navPath: String?,
    /** The EPUB 2 table of contents (toc.ncx). */
    val ncxPath: String?,
)

/**
 * Reads the XML files of an EPUB with a pull parser. A pull parser never loads external
 * files or entity definitions, so a book can't use XML tricks (XXE) to read other data.
 */
object EpubParser {
    private const val OPS_NS = "http://www.idpf.org/2007/ops"
    private const val FEATURE_RELAXED = "http://xmlpull.org/v1/doc/features.html#relaxed"
    private val FONT_OBFUSCATION = setOf("http://www.idpf.org/2008/embedding", "http://ns.adobe.com/pdf/enc#RC")
    private val spaces = Regex("\\s+")

    fun configure(parser: XmlPullParser): XmlPullParser = parser.apply {
        setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
        // Skips the DOCTYPE instead of reading entity definitions from it, and tolerates HTML
        // entities like &nbsp; that are common in books but not defined in plain XML.
        for (feature in listOf(XmlPullParser.FEATURE_PROCESS_DOCDECL to false, FEATURE_RELAXED to true)) {
            try {
                setFeature(feature.first, feature.second)
            } catch (e: Exception) {
                // Not supported by this parser, which then already behaves this way or is strict.
            }
        }
    }

    /** The package file named in META-INF/container.xml. */
    fun rootFile(parser: XmlPullParser): String? {
        var result: String? = null
        parser.forEachStartTag {
            if (result == null && name == "rootfile") {
                val type = getAttributeValue(null, "media-type")
                if (type == null || type == "application/oebps-package+xml") {
                    result = getAttributeValue(null, "full-path")?.let { BookPaths.resolve("", it)?.path }
                }
            }
        }
        return result
    }

    fun opf(parser: XmlPullParser, opfPath: String): Opf {
        var title: String? = null
        val authors = mutableListOf<String>()
        val paths = HashMap<String, String>()
        val mediaTypes = HashMap<String, String>()
        val spineIds = mutableListOf<String>()
        var navPath: String? = null
        var ncxPath: String? = null
        var tocId: String? = null
        var inMetadata = false
        parser.forEachEvent { event ->
            if (event == XmlPullParser.END_TAG && name == "metadata") inMetadata = false
            if (event != XmlPullParser.START_TAG) return@forEachEvent
            when (name) {
                "metadata" -> inMetadata = true
                "title" -> if (inMetadata && title == null) title = readText().ifEmpty { null }
                "creator" -> if (inMetadata) readText().takeIf { it.isNotEmpty() }?.let(authors::add)
                "item" -> {
                    val id = getAttributeValue(null, "id")
                    val path = getAttributeValue(null, "href")?.let { BookPaths.resolve(opfPath, it)?.path }
                    val type = getAttributeValue(null, "media-type").orEmpty()
                    if (id != null && path != null) {
                        paths[id] = path
                        mediaTypes[path] = type
                        if ("nav" in getAttributeValue(null, "properties").orEmpty().split(spaces)) navPath = path
                        if (type == "application/x-dtbncx+xml" && ncxPath == null) ncxPath = path
                    }
                }
                "spine" -> tocId = getAttributeValue(null, "toc")
                "itemref" -> getAttributeValue(null, "idref")?.let(spineIds::add)
            }
        }
        tocId?.let(paths::get)?.let { ncxPath = it }
        return Opf(
            title = title.orEmpty(),
            author = authors.joinToString(", "),
            spine = spineIds.mapNotNull(paths::get).distinct(),
            mediaTypes = mediaTypes,
            navPath = navPath,
            ncxPath = ncxPath,
        )
    }

    /** The EPUB 3 table of contents: the links in `<nav epub:type="toc">`. */
    fun nav(parser: XmlPullParser, navPath: String): List<TocEntry> {
        var toc: List<TocEntry>? = null
        var firstNav: List<TocEntry>? = null
        var current: MutableList<TocEntry>? = null
        var isToc = false
        var navDepth = -1
        var listDepth = 0
        parser.forEachEvent { event ->
            when (event) {
                XmlPullParser.START_TAG -> when {
                    name == "nav" && current == null -> {
                        val type = getAttributeValue(OPS_NS, "type") ?: getAttributeValue(null, "epub:type")
                        isToc = "toc" in type.orEmpty().split(spaces)
                        current = mutableListOf()
                        navDepth = depth
                        listDepth = 0
                    }
                    current == null -> {}
                    name == "ol" -> listDepth++
                    name == "a" -> {
                        val link = getAttributeValue(null, "href")?.let { BookPaths.resolve(navPath, it) }
                        val title = readText()
                        if (link != null) current?.add(TocEntry(title, link.path, link.fragment, (listDepth - 1).coerceAtLeast(0)))
                    }
                }
                XmlPullParser.END_TAG -> when {
                    current == null -> {}
                    name == "ol" -> listDepth--
                    name == "nav" && depth == navDepth -> {
                        if (isToc && toc == null) toc = current
                        if (firstNav == null) firstNav = current
                        current = null
                    }
                }
            }
        }
        return toc ?: firstNav.orEmpty()
    }

    /** The EPUB 2 table of contents: the `navPoint`s in toc.ncx. */
    fun ncx(parser: XmlPullParser, ncxPath: String): List<TocEntry> {
        val entries = mutableListOf<TocEntry>()
        var pointDepth = 0
        var label: String? = null
        parser.forEachEvent { event ->
            when (event) {
                XmlPullParser.START_TAG -> when (name) {
                    "navPoint" -> {
                        pointDepth++
                        label = null
                    }
                    "text" -> if (pointDepth > 0 && label == null) label = readText()
                    "content" -> if (pointDepth > 0) {
                        getAttributeValue(null, "src")?.let { BookPaths.resolve(ncxPath, it) }?.let { link ->
                            entries += TocEntry(label.orEmpty(), link.path, link.fragment, pointDepth - 1)
                        }
                    }
                }
                XmlPullParser.END_TAG -> if (name == "navPoint") pointDepth--
            }
        }
        return entries
    }

    /** True if META-INF/encryption.xml encrypts anything other than fonts, which means DRM. */
    fun isDrmProtected(parser: XmlPullParser): Boolean {
        var drm = false
        parser.forEachStartTag {
            if (name == "EncryptionMethod" && getAttributeValue(null, "Algorithm") !in FONT_OBFUSCATION) drm = true
        }
        return drm
    }

    private inline fun XmlPullParser.forEachEvent(block: XmlPullParser.(Int) -> Unit) {
        var event = eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            block(event)
            event = next()
        }
    }

    private inline fun XmlPullParser.forEachStartTag(block: XmlPullParser.() -> Unit) =
        forEachEvent { if (it == XmlPullParser.START_TAG) block() }

    /** All text inside the current element, including nested elements, on one line. Ends on its end tag. */
    private fun XmlPullParser.readText(): String {
        val start = depth
        val text = StringBuilder()
        while (true) {
            when (next()) {
                XmlPullParser.TEXT -> text.append(this.text)
                XmlPullParser.END_TAG -> if (depth == start) break
                XmlPullParser.END_DOCUMENT -> break
            }
        }
        return text.toString().replace(spaces, " ").trim()
    }
}
