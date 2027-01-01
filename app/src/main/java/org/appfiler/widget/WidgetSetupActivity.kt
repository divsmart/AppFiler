// SPDX-License-Identifier: GPL-3.0-or-later

package org.appfiler.widget

import android.app.Activity
import android.app.Application
import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.appfiler.MainActivity
import org.appfiler.data.AppFilerDatabase
import org.appfiler.data.TagEntity
import org.appfiler.data.WidgetEntity
import org.appfiler.data.WidgetRepository
import org.appfiler.ui.WidgetSetupScreen
import org.appfiler.ui.theme.AppFilerTheme

/**
 * Chooses a widget's tags and how it looks. The home-screen app starts it
 * when a widget is added, and on Android 12 and later from the widget's edit
 * button, so it's open to other apps. AppFiler's Widgets screen starts it too. It does nothing unless the number it's
 * given is one of AppFiler's own placed widgets, and gives nothing back but
 * that number. Leaving it without choosing makes the home screen remove a
 * widget that is being added.
 */
class WidgetSetupActivity : ComponentActivity() {
    private val viewModel: WidgetSetupViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val widgetId = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        val result = Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId)
        setResult(Activity.RESULT_CANCELED, result)
        if (!AppFilerWidget.isPlaced(this, widgetId)) {
            finish()
            return
        }
        viewModel.load(widgetId)
        enableEdgeToEdge()
        setContent {
            val state by viewModel.state.collectAsStateWithLifecycle()
            LaunchedEffect(state) {
                if (state == WidgetSetupState.Saved) {
                    setResult(Activity.RESULT_OK, result)
                    finish()
                }
            }
            AppFilerTheme {
                WidgetSetupScreen(
                    state = state,
                    adding = intent.action == AppWidgetManager.ACTION_APPWIDGET_CONFIGURE,
                    onSave = { tagIds, settings -> viewModel.save(widgetId, tagIds, settings) },
                    onOpenAppFiler = {
                        startActivity(MainActivity.open(this))
                        finish()
                    },
                )
            }
        }
    }

    companion object {
        /** Changes a placed widget. */
        fun change(context: Context, widgetId: Int): Intent = Intent(context, WidgetSetupActivity::class.java)
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId)
            .setData(address("appfiler-widget://$widgetId"))
    }
}

sealed interface WidgetSetupState {
    data object Loading : WidgetSetupState

    /**
     * [current]: the tags the widget has now, if it was set up before.
     * [settings]: its other settings, or the defaults. [isSetUp]: it's being
     * changed, not added.
     */
    data class Choose(
        val tags: List<TagEntity>,
        val current: Set<Long>,
        val settings: WidgetEntity,
        val isSetUp: Boolean,
    ) : WidgetSetupState

    /** The tags couldn't be read, perhaps because the database is damaged. Opening AppFiler deals with it, and says so. */
    data object Failed : WidgetSetupState

    data object Saved : WidgetSetupState
}

class WidgetSetupViewModel(application: Application) : AndroidViewModel(application) {
    private val _state = MutableStateFlow<WidgetSetupState>(WidgetSetupState.Loading)
    val state: StateFlow<WidgetSetupState> = _state.asStateFlow()
    private var saving = false

    fun load(widgetId: Int) {
        if (_state.value is WidgetSetupState.Saved || saving) return
        viewModelScope.launch { _state.value = read { choose(widgetId) } }
    }

    /** Saves and draws the widget before the screen closes, so it's never seen empty. */
    fun save(widgetId: Int, tagIds: Set<Long>, settings: WidgetEntity) {
        if (saving) return
        saving = true
        viewModelScope.launch {
            val next = read {
                // They may all have been deleted meanwhile: then choose again.
                val saved = repository().setTags(widgetId, tagIds) {
                    it.copy(textSize = settings.textSize, showNames = settings.showNames, showTagName = settings.showTagName)
                }
                if (saved) WidgetSetupState.Saved else choose(widgetId)
            }
            if (next == WidgetSetupState.Saved) {
                WidgetDrawer.drawLater(getApplication(), intArrayOf(widgetId), WidgetDrawer.Scroll.APPS_TO_TOP).join()
            }
            _state.value = next
            saving = false
        }
    }

    private fun choose(widgetId: Int): WidgetSetupState {
        val repository = repository()
        val now = repository.load(widgetId)
        return WidgetSetupState.Choose(repository.tags(), now?.tagIds.orEmpty(), now?.widget ?: WidgetEntity(widgetId), now != null)
    }

    private fun repository() = WidgetRepository(AppFilerDatabase.get(getApplication()))

    private suspend fun read(block: () -> WidgetSetupState): WidgetSetupState = withContext(Dispatchers.IO) {
        try {
            block()
        } catch (e: Exception) {
            Log.w("AppFiler", "Widget setup: couldn't read the tags", e)
            WidgetSetupState.Failed
        }
    }
}
