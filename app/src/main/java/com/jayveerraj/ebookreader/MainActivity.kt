package com.jayveerraj.ebookreader

import android.content.ContentResolver
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.core.content.IntentCompat
import com.jayveerraj.ebookreader.ui.EbookReaderTheme
import com.jayveerraj.ebookreader.ui.ReaderApp

class MainActivity : ComponentActivity() {
    private val viewModel: ReaderViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) intent.bookUri()?.let { viewModel.open(it, external = true) }
        setContent {
            EbookReaderTheme {
                ReaderApp(viewModel, onLeave = ::finish)
            }
        }
    }

    override fun onStop() {
        viewModel.savePosition()
        super.onStop()
    }
}

/** The book another app asked to open. Only content:// links are accepted, never direct file paths. */
private fun Intent.bookUri(): Uri? {
    val uri = when (action) {
        Intent.ACTION_VIEW -> data
        Intent.ACTION_SEND -> IntentCompat.getParcelableExtra(this, Intent.EXTRA_STREAM, Uri::class.java)
        else -> null
    }
    return uri?.takeIf { it.scheme == ContentResolver.SCHEME_CONTENT }
}
