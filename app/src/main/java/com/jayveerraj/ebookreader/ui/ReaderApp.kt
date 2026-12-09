package com.jayveerraj.ebookreader.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.jayveerraj.ebookreader.R
import com.jayveerraj.ebookreader.ReaderViewModel
import com.jayveerraj.ebookreader.RecentBook

@Composable
fun ReaderApp(viewModel: ReaderViewModel, onLeave: () -> Unit) {
    val document = viewModel.document
    if (document == null) {
        HomeScreen(
            recents = viewModel.recents,
            loading = viewModel.loading,
            error = viewModel.error,
            onErrorShown = viewModel::clearError,
            onOpen = { viewModel.open(it, external = false) },
            onOpenRecent = { viewModel.open(Uri.parse(it.uri), external = false) },
            onRemove = viewModel::remove,
            onClear = viewModel::clearRecents,
        )
    } else {
        key(document) {
            ViewerScreen(
                document = document,
                settings = viewModel.settings,
                onSettingsChange = viewModel::updateSettings,
                onPositionChange = { chapter, fraction ->
                    viewModel.currentChapter = chapter
                    viewModel.currentFraction = fraction
                },
                onBack = {
                    viewModel.closeDocument()
                    if (document.external) onLeave()
                },
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HomeScreen(
    recents: List<RecentBook>,
    loading: Boolean,
    error: Int?,
    onErrorShown: () -> Unit,
    onOpen: (Uri) -> Unit,
    onOpenRecent: (RecentBook) -> Unit,
    onRemove: (RecentBook) -> Unit,
    onClear: () -> Unit,
) {
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) onOpen(uri)
    }
    val snackbar = remember { SnackbarHostState() }
    val errorText = error?.let { stringResource(it) }
    LaunchedEffect(errorText) {
        if (errorText != null) {
            snackbar.showSnackbar(errorText)
            onErrorShown()
        }
    }
    var menuOpen by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.app_name)) },
                actions = {
                    if (recents.isNotEmpty()) {
                        IconButton(onClick = { menuOpen = true }) {
                            Icon(Icons.Filled.MoreVert, contentDescription = stringResource(R.string.more))
                        }
                        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.clear_recent)) },
                                onClick = {
                                    menuOpen = false
                                    onClear()
                                },
                            )
                        }
                    }
                },
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { if (!loading) picker.launch(arrayOf("application/epub+zip")) },
                icon = { Icon(painterResource(R.drawable.ic_book), contentDescription = null) },
                text = { Text(stringResource(R.string.open_book)) },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            if (recents.isEmpty()) {
                EmptyState(Modifier.align(Alignment.Center).padding(32.dp))
            } else {
                LazyColumn(contentPadding = PaddingValues(bottom = 96.dp)) {
                    item {
                        Text(
                            stringResource(R.string.recent),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                        )
                    }
                    items(recents, key = { it.uri }) { book ->
                        val chapter = book.chapterTitle.ifBlank { stringResource(R.string.chapter_n, book.chapter + 1) }
                        ListItem(
                            headlineContent = { Text(book.title, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                            supportingContent = {
                                Column {
                                    if (book.author.isNotBlank()) Text(book.author, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(chapter, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            },
                            leadingContent = {
                                Icon(
                                    painterResource(R.drawable.ic_book),
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                            },
                            trailingContent = {
                                IconButton(onClick = { onRemove(book) }) {
                                    Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.remove))
                                }
                            },
                            modifier = Modifier.clickable(enabled = !loading) { onOpenRecent(book) },
                        )
                    }
                }
            }
            if (loading) CircularProgressIndicator(Modifier.align(Alignment.Center))
        }
    }
}

@Composable
private fun EmptyState(modifier: Modifier = Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Icon(
            painterResource(R.drawable.ic_book),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(72.dp),
        )
        Text(stringResource(R.string.empty_title), style = MaterialTheme.typography.titleLarge)
        Text(
            stringResource(R.string.empty_text),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}
