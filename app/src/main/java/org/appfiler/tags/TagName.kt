// SPDX-License-Identifier: GPL-3.0-or-later

package org.appfiler.tags

import java.text.Normalizer
import java.util.Locale

/**
 * The most user-visible characters a tag name may have. This is the only
 * place the number lives: the database has no length constraint.
 */
const val TAG_NAME_MAX_LENGTH = 20

/** The outcome of checking a tag name the user typed. */
sealed interface TagNameResult {
    /** [name] is what to store and show; [key] is what must be unique. */
    data class Valid(val name: String, val key: String) : TagNameResult

    /** Nothing visible: blank, or only invisible characters such as zero-width joiners. */
    data object Empty : TagNameResult

    data class TooLong(val length: Int) : TagNameResult

    /** Tabs, newlines and other control characters would break the rule file's line format. */
    data object ForbiddenCharacter : TagNameResult

    data object Duplicate : TagNameResult
}

object TagName {
    private val spaceRuns = Regex("\\p{Zs}+")

    /**
     * Unicode NFC, trimmed, and each run of spaces collapsed to one ordinary
     * space. Spaces inside a name are kept: "Bible study" is a valid name.
     */
    fun normalize(input: String): String =
        Normalizer.normalize(input, Normalizer.Form.NFC).trim().replace(spaceRuns, " ")

    /** The uniqueness key: two names that differ only in case share it. */
    fun key(name: String): String = normalize(name).lowercase(Locale.ROOT)

    /** The length the name field's counter shows, after normalising. */
    fun length(input: String, counter: GraphemeCounter): Int = counter.count(normalize(input))

    /**
     * Checks [input] as a new name, or as a rename when [currentKey] is the
     * key of the tag being renamed, so a case-only rename is allowed.
     * [existingKeys] are the keys of every tag, as stored.
     */
    fun validate(
        input: String,
        counter: GraphemeCounter,
        existingKeys: Set<String> = emptySet(),
        currentKey: String? = null,
    ): TagNameResult {
        val name = normalize(input)
        if (name.codePoints().allMatch(::isInvisible)) return TagNameResult.Empty
        if (name.codePoints().anyMatch(::isForbidden)) return TagNameResult.ForbiddenCharacter
        val length = counter.count(name)
        if (length > TAG_NAME_MAX_LENGTH) return TagNameResult.TooLong(length)
        val key = name.lowercase(Locale.ROOT)
        if (key != currentKey && key in existingKeys) return TagNameResult.Duplicate
        return TagNameResult.Valid(name, key)
    }

    /**
     * True for a character that shows nothing on its own: whitespace, format
     * characters (Cf, such as the zero-width joiner and zero-width space) and
     * Unicode's other default-ignorable code points, such as variation
     * selectors and the Hangul fillers. A name needs at least one character
     * that isn't one of these. They stay allowed inside a name, because emoji
     * are built with them.
     */
    private fun isInvisible(codePoint: Int): Boolean =
        Character.isWhitespace(codePoint) ||
            Character.isSpaceChar(codePoint) ||
            Character.getType(codePoint).toByte() == Character.FORMAT ||
            isDefaultIgnorable(codePoint)

    // Default_Ignorable_Code_Point, from Unicode's DerivedCoreProperties.txt.
    // Several of these are format characters already; the rest are listed so
    // that the check doesn't depend on Java's Unicode version.
    private fun isDefaultIgnorable(codePoint: Int): Boolean =
        codePoint == 0x00AD || codePoint == 0x034F || codePoint == 0x061C ||
            codePoint in 0x115F..0x1160 || codePoint in 0x17B4..0x17B5 ||
            codePoint in 0x180B..0x180F || codePoint in 0x200B..0x200F ||
            codePoint in 0x202A..0x202E || codePoint in 0x2060..0x206F ||
            codePoint == 0x3164 || codePoint in 0xFE00..0xFE0F ||
            codePoint == 0xFEFF || codePoint == 0xFFA0 || codePoint in 0xFFF0..0xFFF8 ||
            codePoint in 0x1BCA0..0x1BCA3 || codePoint in 0x1D173..0x1D17A ||
            codePoint in 0xE0000..0xE0FFF

    // Format characters (Cf) stay allowed: emoji need zero-width joiners.
    private fun isForbidden(codePoint: Int): Boolean =
        when (Character.getType(codePoint).toByte()) {
            Character.CONTROL,
            Character.LINE_SEPARATOR,
            Character.PARAGRAPH_SEPARATOR -> true
            else -> false
        }
}
