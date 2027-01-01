// SPDX-License-Identifier: GPL-3.0-or-later

package org.appfiler.ui

import android.content.Context
import androidx.core.content.edit

// The beginner's guide: four cards, each pointing at the real control
// (docs/plans/milestone-2.md, step 12b). The rules are plain Kotlin, so
// they're JVM tests. The card itself is GuideCard, in Controls.kt.

/** The guide's steps, numbered as on the cards. */
object GuideStep {
    /** "Press and hold an app". Done when a tag sheet opens for an app. */
    const val OPEN_SHEET = 1

    /** "Make your first tag". Done when a tag is added to the app. */
    const val ADD_TAG = 2

    /** "Put more apps in Games". Done when multi-select starts with a carried tag. */
    const val SELECT_MORE = 3

    /** "Tap apps, then Add to Games". Done when the tag is added to apps. */
    const val ADD_TO_APPS = 4

    const val LAST = ADD_TO_APPS
}

/** Where the person is, as far as the guide is concerned. */
sealed interface GuidePlace {
    /** The list, not selecting. [rows]: it's "All", and has an app to point at. */
    data class AppList(val rows: Boolean) : GuidePlace

    /** One app's tag sheet. [carried]: exactly one tag was added in it. [naming]: a new tag is being named. */
    data class AppSheet(val carried: Boolean, val naming: Boolean) : GuidePlace

    /** Multi-select, [carried] over from a sheet with a tag or not. */
    data class Selecting(val carried: Boolean) : GuidePlace
}

/**
 * The card to show, or null. It depends on where the person is, and shows
 * only if its step is higher than [finished], the highest step finished: so
 * finishing a later step finishes the earlier ones too. Nothing shows until
 * [finished] is loaded.
 */
fun guideCard(finished: Int?, place: GuidePlace): Int? {
    if (finished == null) return null
    val step = when (place) {
        is GuidePlace.AppList -> GuideStep.OPEN_SHEET.takeIf { place.rows }
        is GuidePlace.AppSheet -> when {
            place.carried -> GuideStep.SELECT_MORE
            place.naming -> null
            else -> GuideStep.ADD_TAG
        }
        is GuidePlace.Selecting -> GuideStep.ADD_TO_APPS.takeIf { place.carried }
    }
    return step?.takeIf { it > finished }
}

/** The highest step finished, once [step] is: finishing an earlier step again never goes back. */
fun finishedAfter(finished: Int, step: Int): Int = maxOf(finished, step)

/**
 * The guide's progress, kept in a private SharedPreferences file of its own:
 * one integer, the highest step finished (0 to 4). It holds no tags and no
 * app names, and the data-extraction rules exclude it like everything else.
 */
class GuideStore(context: Context) {
    private val prefs = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    /** Reads the file, so not on the main thread. */
    fun load(): Int = prefs.getInt(FINISHED, 0).coerceIn(0, GuideStep.LAST)

    fun save(finished: Int) = prefs.edit { putInt(FINISHED, finished) }

    private companion object {
        const val FILE = "guide"
        const val FINISHED = "finished"
    }
}
