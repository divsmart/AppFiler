// SPDX-License-Identifier: GPL-3.0-or-later

package org.appfiler.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.time.LocalDateTime

class DamagedFilesTest {
    @get:Rule
    val folder = TemporaryFolder()

    private lateinit var database: File
    private val time = LocalDateTime.of(2027, 1, 2, 3, 4, 5)
    private val name = "appfiler-damaged-2027-01-02-030405"

    @Before
    fun start() {
        database = File(folder.root, "appfiler.db")
    }

    private fun write(vararg endings: String, text: String = "old") =
        endings.forEach { File(database.path + it).writeText(text + it) }

    /** Every file there is, with what's in it. */
    private fun files() = folder.root.listFiles()!!.associate { it.name to it.readText() }

    @Test
    fun theDatabaseAndTheFilesBesideItMoveTogether() {
        write("", "-wal", "-shm", "-journal")
        val files = DamagedFiles(database, { time })
        assertTrue(files.setAside())
        assertEquals(
            mapOf(
                "$name.db" to "old",
                "$name.db-wal" to "old-wal",
                "$name.db-shm" to "old-shm",
                "$name.db-journal" to "old-journal",
            ),
            files(),
        )
        assertEquals(setOf("$name.db"), files.kept())
    }

    @Test
    fun anEarlierOneFromTheSameSecondIsNeverOverwritten() {
        val files = DamagedFiles(database, { time })
        for (text in listOf("first", "second", "third")) {
            write("", text = text)
            assertTrue(files.setAside())
        }
        assertEquals(mapOf("$name.db" to "first", "$name-2.db" to "second", "$name-3.db" to "third"), files())
    }

    @Test
    fun anEarlierWalAloneAlsoKeepsItsName() {
        File(folder.root, "$name.db-wal").writeText("earlier")
        write("", "-wal")
        assertTrue(DamagedFiles(database, { time }).setAside())
        assertEquals(
            mapOf("$name.db-wal" to "earlier", "$name-2.db" to "old", "$name-2.db-wal" to "old-wal"),
            files(),
        )
    }

    @Test
    fun ifOneFileCannotBeMovedAllStayWhereTheyWere() {
        write("", "-wal", "-shm")
        val before = files()
        val files = DamagedFiles(database, { time }) { from, to ->
            if (from == database) throw IOException("No")
            Files.move(from.toPath(), to.toPath())
        }
        assertFalse(files.setAside())
        assertEquals(before, files())
        assertTrue(files.kept().isEmpty())
    }
}
