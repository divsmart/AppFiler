// SPDX-License-Identifier: GPL-3.0-or-later

package org.appfiler.tags

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/** Real grapheme counting with the device's ICU, which the JVM tests can't do. */
@RunWith(AndroidJUnit4::class)
class IcuGraphemeCounterTest {
    private val counter = IcuGraphemeCounter

    @Test
    fun plainLettersCountOneEach() {
        assertEquals(11, counter.count("Bible study"))
    }

    @Test
    fun aLetterWithACombiningAccentCountsAsOne() {
        assertEquals(1, counter.count("e\u0301"))
    }

    @Test
    fun aFlagCountsAsOne() {
        assertEquals(1, counter.count("\uD83C\uDDEB\uD83C\uDDF7"))
    }

    @Test
    fun aFamilyJoinedWithZeroWidthJoinersCountsAsOne() {
        assertEquals(1, counter.count(FAMILY))
    }

    @Test
    fun anEmojiWithASkinToneCountsAsOne() {
        assertEquals(1, counter.count("\uD83D\uDC4B\uD83C\uDFFD"))
    }

    @Test
    fun aKeycapCountsAsOne() {
        assertEquals(1, counter.count("1\uFE0F\u20E3"))
    }

    @Test
    fun aSubdivisionFlagWithTagCharactersCountsAsOne() {
        assertEquals(1, counter.count(ENGLAND))
        assertEquals(TagNameResult.Valid(ENGLAND, ENGLAND), TagName.validate(ENGLAND, counter))
    }

    @Test
    fun onlyInvisibleCharactersAreRefusedAsEmptyOnTheDevice() {
        assertEquals(TagNameResult.Empty, TagName.validate("\u200D\u200B\uFE0F", counter))
    }

    @Test
    fun twentyFamiliesCountTwenty() {
        assertEquals(20, counter.count(FAMILY.repeat(20)))
    }

    @Test
    fun theTagNameLimitUsesRealGraphemes() {
        val twenty = FAMILY.repeat(TAG_NAME_MAX_LENGTH)
        assertEquals(
            TagNameResult.Valid(twenty, twenty),
            TagName.validate(twenty, counter),
        )
        assertEquals(
            TagNameResult.TooLong(TAG_NAME_MAX_LENGTH + 1),
            TagName.validate(twenty + FAMILY, counter),
        )
    }

    private companion object {
        const val FAMILY = "\uD83D\uDC68\u200D\uD83D\uDC69\u200D\uD83D\uDC67"
        const val ENGLAND =
            "\uD83C\uDFF4\uDB40\uDC67\uDB40\uDC62\uDB40\uDC65\uDB40\uDC6E\uDB40\uDC67\uDB40\uDC7F"
    }
}
