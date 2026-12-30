// SPDX-License-Identifier: GPL-3.0-or-later

package org.appfiler.tags

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The tag-name rules, on the JVM. Real grapheme counting needs the device's
 * ICU (see IcuGraphemeCounterTest), so here one code point counts as one
 * character, which is right for every name used below.
 */
class TagNameTest {
    private val codePoints = GraphemeCounter { it.codePointCount(0, it.length) }

    private fun validate(
        input: String,
        existingKeys: Set<String> = emptySet(),
        currentKey: String? = null,
    ) = TagName.validate(input, codePoints, existingKeys, currentKey)

    @Test
    fun `trims and collapses spaces, keeping one space inside`() {
        assertEquals(TagNameResult.Valid("Bible study", "bible study"), validate("  Bible    study  "))
    }

    @Test
    fun `collapses non-breaking and other Unicode spaces to an ordinary space`() {
        assertEquals("Bible study", TagName.normalize("Bible\u00A0\u2003study"))
    }

    @Test
    fun `a line break pasted at either end is trimmed away`() {
        assertEquals(TagNameResult.Valid("Games", "games"), validate("\nGames\r\n"))
    }

    @Test
    fun `empty and blank names are refused`() {
        assertEquals(TagNameResult.Empty, validate(""))
        assertEquals(TagNameResult.Empty, validate("   "))
    }

    @Test
    fun `a name made only of invisible characters is refused as empty`() {
        val invisible = listOf(
            "\u200D", // zero-width joiner
            "\u200B\u200B", // zero-width spaces
            "\uFE0F", // variation selector 16
            "\u200C", // zero-width non-joiner
            "\u2060", // word joiner
            "\uFEFF", // byte order mark
            "\u00AD", // soft hyphen
            "\u3164", // Hangul filler, a letter by category but invisible
            "\u115F\u1160", // Hangul choseong and jungseong fillers
            "\uDB40\uDC67\uDB40\uDC62", // tag characters with no flag before them
            "\uDB40\uDD00", // variation selector 17
            " \u200D \uFE0F \u200B ", // a mix, with spaces
        )
        for (name in invisible) {
            assertEquals("for ${name.map { "%04X".format(it.code) }}", TagNameResult.Empty, validate(name))
        }
    }

    @Test
    fun `emoji built with joiners, selectors and tag characters still work`() {
        val family = "\uD83D\uDC68\u200D\uD83D\uDC69\u200D\uD83D\uDC67"
        val rainbowFlag = "\uD83C\uDFF3\uFE0F\u200D\uD83C\uDF08"
        val englandFlag = "\uD83C\uDFF4\uDB40\uDC67\uDB40\uDC62\uDB40\uDC65\uDB40\uDC6E\uDB40\uDC67\uDB40\uDC7F"
        for (emoji in listOf(family, rainbowFlag, englandFlag)) {
            assertEquals(TagNameResult.Valid(emoji, emoji), TagName.validate(emoji, { 1 }))
        }
        assertEquals(
            TagNameResult.Valid("Work \uD83D\uDCBC\uFE0F", "work \uD83D\uDCBC\uFE0F"),
            validate("Work \uD83D\uDCBC\uFE0F"),
        )
    }

    @Test
    fun `20 characters are accepted and 21 refused`() {
        val twenty = "a".repeat(TAG_NAME_MAX_LENGTH)
        assertEquals(TagNameResult.Valid(twenty, twenty), validate(twenty))
        assertEquals(TagNameResult.TooLong(21), validate(twenty + "b"))
    }

    @Test
    fun `the limit counts what the counter counts, not UTF-16 units`() {
        // 20 emoji are 40 UTF-16 units, but 20 characters.
        val emoji = "\uD83C\uDFAE".repeat(TAG_NAME_MAX_LENGTH)
        assertEquals(TagNameResult.Valid(emoji, emoji), validate(emoji))
    }

    @Test
    fun `spaces collapsed before counting don't count against the limit`() {
        val name = "a".repeat(10) + "     " + "b".repeat(9)
        assertEquals(20, TagName.length(name, codePoints))
    }

    @Test
    fun `tabs, newlines and other control characters inside a name are refused`() {
        assertEquals(TagNameResult.ForbiddenCharacter, validate("Bible\tstudy"))
        assertEquals(TagNameResult.ForbiddenCharacter, validate("Bible\nstudy"))
        assertEquals(TagNameResult.ForbiddenCharacter, validate("Bible\u0000study"))
        assertEquals(TagNameResult.ForbiddenCharacter, validate("Bible\u007Fstudy"))
    }

    @Test
    fun `line and paragraph separators are refused`() {
        assertEquals(TagNameResult.ForbiddenCharacter, validate("Bible\u2028study"))
        assertEquals(TagNameResult.ForbiddenCharacter, validate("Bible\u2029study"))
    }

    @Test
    fun `zero-width joiners and variation selectors are allowed, because emoji need them`() {
        val family = "\uD83D\uDC68\u200D\uD83D\uDC69\u200D\uD83D\uDC67"
        assertEquals(TagNameResult.Valid(family, family), validate(family))
        val keycap = "1\uFE0F\u20E3"
        assertEquals(TagNameResult.Valid(keycap, keycap), validate(keycap))
    }

    @Test
    fun `names are stored in NFC, so the same letter typed two ways is one name`() {
        val decomposed = "E\u0301glise"
        val composed = "\u00C9glise"
        assertEquals(TagNameResult.Valid(composed, "\u00E9glise"), validate(decomposed))
        assertEquals(TagName.key(composed), TagName.key(decomposed))
    }

    @Test
    fun `keys ignore case, including outside ASCII`() {
        assertEquals(TagName.key("\u00C9glise"), TagName.key("\u00E9glise"))
        assertEquals(TagName.key("Bible Study"), TagName.key("bible study"))
    }

    @Test
    fun `a name that differs from an existing one only in case is a duplicate`() {
        val existing = setOf(TagName.key("\u00E9glise"), TagName.key("Games"))
        assertEquals(TagNameResult.Duplicate, validate("\u00C9glise", existing))
        assertEquals(TagNameResult.Duplicate, validate("  GAMES ", existing))
    }

    @Test
    fun `renaming a tag to a different case of its own name is allowed`() {
        val own = TagName.key("bible study")
        assertEquals(
            TagNameResult.Valid("Bible study", own),
            validate("Bible study", existingKeys = setOf(own), currentKey = own),
        )
    }

    @Test
    fun `renaming a tag to another tag's name is still a duplicate`() {
        val existing = setOf(TagName.key("Games"), TagName.key("Work"))
        assertEquals(
            TagNameResult.Duplicate,
            validate("work", existingKeys = existing, currentKey = TagName.key("Games")),
        )
    }
}
