// SPDX-License-Identifier: GPL-3.0-or-later

package org.appfiler.tags

import android.icu.text.BreakIterator

/**
 * Counts user-visible characters (extended grapheme clusters): an accented
 * letter, a flag or an emoji joined with zero-width joiners counts as one.
 *
 * It's an interface so the tag-name rules can be unit-tested on the JVM,
 * where `android.icu` isn't available.
 */
fun interface GraphemeCounter {
    fun count(text: String): Int
}

/**
 * Counts with the device's ICU. An emoji newer than the device's ICU may be
 * counted as more than one, so such a name is refused at a shorter length on
 * that device only.
 */
object IcuGraphemeCounter : GraphemeCounter {
    override fun count(text: String): Int {
        // A BreakIterator holds state, so each call gets its own.
        val iterator = BreakIterator.getCharacterInstance()
        iterator.setText(text)
        var count = 0
        while (iterator.next() != BreakIterator.DONE) count++
        return count
    }
}
