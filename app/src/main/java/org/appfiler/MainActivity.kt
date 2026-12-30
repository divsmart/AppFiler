// SPDX-License-Identifier: GPL-3.0-or-later

package org.appfiler

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import org.appfiler.ui.AppListScreen
import org.appfiler.ui.MainViewModel
import org.appfiler.ui.theme.AppFilerTheme

class MainActivity : ComponentActivity() {
    private val viewModel: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            AppFilerTheme {
                AppListScreen(viewModel)
            }
        }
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
}
