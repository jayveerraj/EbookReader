package com.jayveerraj.ebookreader.ui

import android.annotation.SuppressLint
import android.content.Context
import android.net.Uri
import android.os.Build
import android.view.GestureDetector
import android.view.MotionEvent
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import com.jayveerraj.ebookreader.BookPaths
import com.jayveerraj.ebookreader.EpubBook
import java.io.ByteArrayInputStream
import kotlin.math.roundToInt

/** Where to go in the book. Each request is a new object, so asking for the same place twice still goes there. */
class BookLocation(val chapter: Int, val fragment: String?, val fraction: Float)

/**
 * Shows one chapter at a time. Every file is served from inside the book on a made-up https
 * address; anything else gets an empty answer, so nothing is ever loaded from the internet.
 * JavaScript, file and content access are all off.
 */
@SuppressLint("ViewConstructor")
class BookView(context: Context, private val book: EpubBook) : WebView(context) {
    var onTap: () -> Unit = {}
    var onLink: (chapter: Int, fragment: String?) -> Unit = { _, _ -> }
    var onPosition: (chapter: Int, fraction: Float) -> Unit = { _, _ -> }

    @Volatile
    private var css: String? = null
    private var shown: BookLocation? = null
    private var chapter = -1
    /** Where to scroll once the page has loaded. */
    private var pendingFraction: Float? = null
    /** Scrolls to this point again a few times while images and fonts change the page height. */
    private var restoreFraction: Float? = null
    private var restoreTries = 0
    private val restoreStep = object : Runnable {
        override fun run() {
            val fraction = restoreFraction ?: return
            val range = scrollRange()
            if (range > 0) scrollTo(0, (range * fraction).roundToInt())
            if (++restoreTries < RESTORE_TRIES) {
                postDelayed(this, RESTORE_DELAY_MS)
            } else {
                restoreFraction = null
                reportPosition()
            }
        }
    }

    private val taps = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
            val type = hitTestResult.type
            if (type != WebView.HitTestResult.SRC_ANCHOR_TYPE && type != WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE) onTap()
            return true
        }
    })

    init {
        settings.apply {
            javaScriptEnabled = false
            allowFileAccess = false
            allowContentAccess = false
            setGeolocationEnabled(false)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) safeBrowsingEnabled = false
            cacheMode = WebSettings.LOAD_NO_CACHE
            domStorageEnabled = false
            setSupportMultipleWindows(false)
            javaScriptCanOpenWindowsAutomatically = false
            mediaPlaybackRequiresUserGesture = true
            setSupportZoom(false)
            builtInZoomControls = false
            displayZoomControls = false
        }
        CookieManager.getInstance().setAcceptCookie(false)
        CookieManager.getInstance().setAcceptThirdPartyCookies(this, false)
        isHorizontalScrollBarEnabled = false
        webViewClient = Client()
        setOnScrollChangeListener { _, _, _, _, _ -> if (restoreFraction == null) reportPosition() }
    }

    /** Applies the reader's style sheet and text size, keeping the reading position. */
    fun setStyle(css: String, textZoom: Int, background: Int) {
        setBackgroundColor(background)
        if (css == this.css && textZoom == settings.textZoom) return
        val fraction = restoreFraction ?: currentFraction()
        val reload = this.css != null && css != this.css && chapter >= 0
        this.css = css
        settings.textZoom = textZoom
        if (chapter < 0) return
        if (reload) {
            pendingFraction = fraction
            reload()
        } else {
            restore(fraction)
        }
    }

    fun show(location: BookLocation) {
        if (location === shown || location.chapter !in book.spine.indices) return
        shown = location
        val sameDocument = location.chapter == chapter && location.fragment != null
        chapter = location.chapter
        restoreFraction = null
        removeCallbacks(restoreStep)
        pendingFraction = if (location.fragment == null) location.fraction else null
        if (!sameDocument) onPosition(chapter, location.fraction)
        loadUrl(urlOf(book.spine[chapter], location.fragment))
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN && restoreFraction != null) {
            // The reader took over scrolling.
            restoreFraction = null
            removeCallbacks(restoreStep)
        }
        taps.onTouchEvent(event)
        return super.onTouchEvent(event)
    }

    private fun scrollRange() = computeVerticalScrollRange() - height

    private fun currentFraction(): Float {
        val range = scrollRange()
        return if (range > 0) (scrollY.toFloat() / range).coerceIn(0f, 1f) else 0f
    }

    private fun reportPosition() {
        if (chapter >= 0) onPosition(chapter, currentFraction())
    }

    private fun restore(fraction: Float) {
        removeCallbacks(restoreStep)
        restoreFraction = fraction
        restoreTries = 0
        post(restoreStep)
    }

    private inner class Client : WebViewClient() {
        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse =
            serve(request.url) ?: empty()

        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            val url = request.url
            if (!isBookUrl(url)) return true // Links to websites open nowhere.
            if (!request.isForMainFrame) return false
            val path = url.path?.removePrefix("/")?.let(BookPaths::normalize) ?: return true
            val target = book.chapterOf(path)
            if (target < 0) return true
            // A link to a place in the same chapter is a jump inside the page.
            if (target == chapter) return url.fragment == null
            onLink(target, url.fragment)
            return true
        }

        override fun onPageFinished(view: WebView, url: String?) {
            pendingFraction?.let(::restore)
            pendingFraction = null
        }
    }

    private fun serve(url: Uri): WebResourceResponse? {
        if (!isBookUrl(url)) return null
        val raw = url.path?.removePrefix("/") ?: return null
        if (raw == STYLE_PATH) return WebResourceResponse("text/css", "utf-8", ByteArrayInputStream(css.orEmpty().toByteArray()))
        val path = BookPaths.normalize(raw) ?: return null
        return try {
            val input = book.open(path) ?: return null
            val type = book.mediaType(path)
            if (type == "application/xhtml+xml" || type == "text/html") {
                val page = input.use { it.readBytes() }
                WebResourceResponse(type, "utf-8", ByteArrayInputStream(withStyle(page)))
            } else {
                WebResourceResponse(type, if (type.startsWith("text/")) "utf-8" else null, input)
            }
        } catch (e: Exception) {
            null
        }
    }

    companion object {
        private const val HOST = "book.local"
        private const val STYLE_PATH = "~ebookreader/reader.css"
        private const val RESTORE_TRIES = 6
        private const val RESTORE_DELAY_MS = 100L
        private val headEnd = Regex("</head\\s*>", RegexOption.IGNORE_CASE)
        private val bodyStart = Regex("<body[\\s>]", RegexOption.IGNORE_CASE)

        private fun isBookUrl(url: Uri) = url.scheme == "https" && url.host == HOST

        private fun urlOf(path: String, fragment: String?): String =
            Uri.Builder().scheme("https").authority(HOST).path("/$path").fragment(fragment).build().toString()

        private fun empty() = WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))

        /** Adds the reader's style sheet after the book's own styles. */
        private fun withStyle(page: ByteArray): ByteArray {
            // UTF-16 pages are shown as they are, without the reader's style.
            if (page.size >= 2 && (page[0] == 0xFE.toByte() || page[0] == 0xFF.toByte())) return page
            val text = String(page, Charsets.UTF_8)
            val link = "<link rel=\"stylesheet\" type=\"text/css\" href=\"https://$HOST/$STYLE_PATH\"/>"
            headEnd.find(text)?.let { return text.replaceRange(it.range.first, it.range.first, link).toByteArray() }
            bodyStart.find(text)?.let { return text.replaceRange(it.range.first, it.range.first, "<head>$link</head>").toByteArray() }
            return page
        }
    }
}
