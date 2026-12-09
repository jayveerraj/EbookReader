package com.jayveerraj.ebookreader

enum class ReaderTheme(val background: Long, val text: String, val link: String) {
    Light(0xFFFFFFFF, "#1C1C1C", "#1A5FB4"),
    Paper(0xFFF6F1E7, "#2E2A24", "#2F5D8A"),
    Sepia(0xFFF4ECD8, "#5B4636", "#8A4B12"),
    Dark(0xFF121212, "#DDDDDD", "#8AB4F8"),
}

enum class LineSpacing(val value: String) {
    Compact("1.3"),
    Normal("1.5"),
    Wide("1.8"),
}

/** How the book is shown. [textZoom] is in percent of the book's own text size. */
data class ReaderSettings(
    val textZoom: Int = 100,
    val theme: ReaderTheme = ReaderTheme.Light,
    val lineSpacing: LineSpacing = LineSpacing.Normal,
) {
    fun smaller() = copy(textZoom = (textZoom - ZOOM_STEP).coerceAtLeast(MIN_ZOOM))
    fun larger() = copy(textZoom = (textZoom + ZOOM_STEP).coerceAtMost(MAX_ZOOM))

    companion object {
        const val MIN_ZOOM = 60
        const val MAX_ZOOM = 250
        const val ZOOM_STEP = 10
    }
}

/**
 * The style sheet added after the book's own styles. The padding (in CSS pixels, which are dp)
 * keeps the text clear of the app's top and bottom bars.
 */
fun readerCss(settings: ReaderSettings, topPadding: Int, bottomPadding: Int): String {
    val theme = settings.theme
    val background = "#%06X".format(theme.background and 0xFFFFFF)
    val colors = if (theme == ReaderTheme.Light) "" else """
        body * { color: inherit !important; background-color: transparent !important; }
        a, a * { color: ${theme.link} !important; }
    """
    // Paper softens pictures a little so they don't glare against the warm page.
    val images = if (theme == ReaderTheme.Paper) "img, svg { filter: sepia(0.08) brightness(0.96); }" else ""
    return """
        html, body { background-color: $background !important; color: ${theme.text} !important; }
        body {
            margin: 0 !important;
            padding: ${topPadding}px 20px ${bottomPadding}px 20px !important;
            line-height: ${settings.lineSpacing.value} !important;
            overflow-wrap: break-word;
        }
        body * { line-height: inherit !important; }
        img { max-width: 100% !important; height: auto !important; }
        svg, video { max-width: 100% !important; }
        pre { white-space: pre-wrap !important; }
        $colors
        $images
    """.trimIndent()
}
