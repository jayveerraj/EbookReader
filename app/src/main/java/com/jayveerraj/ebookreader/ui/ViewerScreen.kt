package com.jayveerraj.ebookreader.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsIgnoringVisibility
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.jayveerraj.ebookreader.EpubBook
import com.jayveerraj.ebookreader.LineSpacing
import com.jayveerraj.ebookreader.OpenBook
import com.jayveerraj.ebookreader.R
import com.jayveerraj.ebookreader.ReaderSettings
import com.jayveerraj.ebookreader.ReaderTheme
import com.jayveerraj.ebookreader.TocEntry
import com.jayveerraj.ebookreader.readerCss
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ViewerScreen(
    document: OpenBook,
    settings: ReaderSettings,
    onSettingsChange: (ReaderSettings) -> Unit,
    onPositionChange: (chapter: Int, fraction: Float) -> Unit,
    onBack: () -> Unit,
) {
    BackHandler(onBack = onBack)
    val book = document.book
    var location by remember { mutableStateOf(BookLocation(document.startChapter, null, document.startFraction)) }
    var barsVisible by remember { mutableStateOf(true) }
    var menuOpen by remember { mutableStateOf(false) }
    var contentsOpen by remember { mutableStateOf(false) }
    val chapter = location.chapter
    HideSystemBars(hidden = !barsVisible)

    fun goTo(index: Int, fragment: String? = null) {
        if (index in book.spine.indices) location = BookLocation(index, fragment, 0f)
    }

    val insets = WindowInsets.systemBarsIgnoringVisibility.asPaddingValues()
    val topPadding = (insets.calculateTopPadding() + 72.dp).value.roundToInt()
    val bottomPadding = (insets.calculateBottomPadding() + 80.dp).value.roundToInt()
    val css = remember(settings, topPadding, bottomPadding) { readerCss(settings, topPadding, bottomPadding) }
    val background = Color(settings.theme.background)

    Box(Modifier.fillMaxSize().background(background)) {
        AndroidView(
            factory = { context -> BookView(context, book) },
            update = { view ->
                view.onTap = { barsVisible = !barsVisible }
                view.onLink = { index, fragment -> goTo(index, fragment) }
                view.onPosition = onPositionChange
                view.setStyle(css, settings.textZoom, background.toArgb())
                view.show(location)
            },
            onRelease = { it.destroy() },
            modifier = Modifier.fillMaxSize(),
        )

        AnimatedVisibility(visible = barsVisible, enter = fadeIn(), exit = fadeOut()) {
            TopAppBar(
                title = { Text(document.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                },
                actions = {
                    IconButton(onClick = { contentsOpen = true }) {
                        Icon(Icons.AutoMirrored.Filled.List, contentDescription = stringResource(R.string.contents))
                    }
                    IconButton(onClick = { menuOpen = true }) {
                        Icon(Icons.Filled.MoreVert, contentDescription = stringResource(R.string.more))
                    }
                    SettingsMenu(
                        expanded = menuOpen,
                        settings = settings,
                        onSettingsChange = onSettingsChange,
                        onDismiss = { menuOpen = false },
                    )
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.95f),
                ),
            )
        }

        AnimatedVisibility(
            visible = barsVisible,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = insets.calculateBottomPadding() + 16.dp),
        ) {
            Surface(
                shape = RoundedCornerShape(50),
                color = MaterialTheme.colorScheme.inverseSurface.copy(alpha = 0.85f),
                contentColor = MaterialTheme.colorScheme.inverseOnSurface,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { goTo(chapter - 1) }, enabled = chapter > 0) {
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = stringResource(R.string.previous_chapter))
                    }
                    Text(
                        stringResource(R.string.chapter_counter, chapter + 1, book.spine.size),
                        style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier
                            .clickable { contentsOpen = true }
                            .padding(horizontal = 8.dp, vertical = 8.dp),
                    )
                    IconButton(onClick = { goTo(chapter + 1) }, enabled = chapter < book.spine.lastIndex) {
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = stringResource(R.string.next_chapter))
                    }
                }
            }
        }
    }

    if (contentsOpen) {
        ContentsDialog(
            book = book,
            chapter = chapter,
            onSelect = { entry ->
                contentsOpen = false
                goTo(book.chapterOf(entry.path), entry.fragment)
            },
            onDismiss = { contentsOpen = false },
        )
    }
}

@Composable
private fun SettingsMenu(
    expanded: Boolean,
    settings: ReaderSettings,
    onSettingsChange: (ReaderSettings) -> Unit,
    onDismiss: () -> Unit,
) {
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 8.dp)) {
            TextButton(
                onClick = { onSettingsChange(settings.smaller()) },
                enabled = settings.textZoom > ReaderSettings.MIN_ZOOM,
            ) { Text("A−", contentDescriptionOf(R.string.smaller_text)) }
            Text(stringResource(R.string.text_size, settings.textZoom), style = MaterialTheme.typography.labelLarge)
            TextButton(
                onClick = { onSettingsChange(settings.larger()) },
                enabled = settings.textZoom < ReaderSettings.MAX_ZOOM,
            ) { Text("A+", contentDescriptionOf(R.string.larger_text)) }
        }
        HorizontalDivider()
        MenuHeader(R.string.theme)
        ReaderTheme.entries.forEach { theme ->
            CheckItem(
                label = when (theme) {
                    ReaderTheme.Light -> R.string.theme_light
                    ReaderTheme.Paper -> R.string.theme_paper
                    ReaderTheme.Sepia -> R.string.theme_sepia
                    ReaderTheme.Dark -> R.string.theme_dark
                },
                checked = settings.theme == theme,
                onClick = {
                    onDismiss()
                    onSettingsChange(settings.copy(theme = theme))
                },
            )
        }
        HorizontalDivider()
        MenuHeader(R.string.line_spacing)
        LineSpacing.entries.forEach { spacing ->
            CheckItem(
                label = when (spacing) {
                    LineSpacing.Compact -> R.string.spacing_compact
                    LineSpacing.Normal -> R.string.spacing_normal
                    LineSpacing.Wide -> R.string.spacing_wide
                },
                checked = settings.lineSpacing == spacing,
                onClick = {
                    onDismiss()
                    onSettingsChange(settings.copy(lineSpacing = spacing))
                },
            )
        }
    }
}

@Composable
private fun contentDescriptionOf(label: Int): Modifier {
    val description = stringResource(label)
    return Modifier.semantics { contentDescription = description }
}

@Composable
private fun MenuHeader(label: Int) {
    Text(
        stringResource(label),
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
    )
}

@Composable
private fun CheckItem(label: Int, checked: Boolean, onClick: () -> Unit) {
    DropdownMenuItem(
        text = { Text(stringResource(label)) },
        trailingIcon = { if (checked) Icon(Icons.Filled.Check, contentDescription = null) },
        onClick = onClick,
    )
}

@Composable
private fun ContentsDialog(book: EpubBook, chapter: Int, onSelect: (TocEntry) -> Unit, onDismiss: () -> Unit) {
    val current = remember(chapter) { book.tocIndexOf(chapter) }
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = (current - 2).coerceAtLeast(0))
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.contents)) },
        text = {
            LazyColumn(state = listState) {
                itemsIndexed(book.toc) { index, entry ->
                    Text(
                        entry.title.ifBlank { stringResource(R.string.chapter_n, book.chapterOf(entry.path) + 1) },
                        color = if (index == current) MaterialTheme.colorScheme.primary else Color.Unspecified,
                        fontWeight = if (index == current) FontWeight.Bold else null,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelect(entry) }
                            .padding(start = (entry.depth.coerceAtMost(4) * 16).dp, top = 12.dp, bottom = 12.dp),
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.close)) }
        },
    )
}

/** Full-screen reading: hides the status and navigation bars; a swipe from the edge shows them for a moment. */
@Composable
private fun HideSystemBars(hidden: Boolean) {
    val view = LocalView.current
    DisposableEffect(hidden) {
        val window = view.context.findActivity()?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, view) }
        if (controller != null) {
            controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            if (hidden) controller.hide(WindowInsetsCompat.Type.systemBars()) else controller.show(WindowInsetsCompat.Type.systemBars())
        }
        onDispose { controller?.show(WindowInsetsCompat.Type.systemBars()) }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
