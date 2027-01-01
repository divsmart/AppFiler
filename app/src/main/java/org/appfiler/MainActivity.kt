// SPDX-License-Identifier: GPL-3.0-or-later

package org.appfiler

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import org.appfiler.ui.AppFilerApp
import org.appfiler.ui.MainViewModel
import org.appfiler.ui.theme.AppFilerTheme

class MainActivity : ComponentActivity() {
    private val viewModel: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // Not again after a rotation, or when it's reopened from Recents.
        val reopened = intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0
        if (savedInstanceState == null && !reopened) openTagFrom(intent)
        setContent {
            AppFilerTheme {
                AppFilerApp(viewModel)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        openTagFrom(intent)
    }

    private fun openTagFrom(intent: Intent) {
        val tagId = intent.getLongExtra(EXTRA_TAG, NO_TAG)
        if (tagId != NO_TAG) viewModel.openTag(tagId)
    }

    // The list is refreshed every time AppFiler comes to the front, and kept
    // current only while it's on screen. Nothing runs in the background.
    override fun onStart() {
        super.onStart()
        viewModel.onStart()
    }

    override fun onStop() {
        viewModel.onStop()
        super.onStop()
    }

    companion object {
        private const val EXTRA_TAG = "org.appfiler.extra.TAG"
        private const val NO_TAG = -1L

        /** Opens AppFiler on a tag's view. */
        fun openTag(context: Context, tagId: Long): Intent = open(context).putExtra(EXTRA_TAG, tagId)

        /** Opens AppFiler, in the window it already has, if any. */
        fun open(context: Context): Intent = Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
    }
}
