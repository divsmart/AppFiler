// SPDX-License-Identifier: GPL-3.0-or-later

package org.appfiler.data

import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Real files of older versions, made from the exported schemas, opened by
 * Room: every row survives. Room itself refuses to open a file whose tables
 * don't match after the migration. It uses a file of its own.
 */
@RunWith(AndroidJUnit4::class)
class MigrationTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val name = "migration-test.db"

    @Before
    @After
    fun clean() {
        context.deleteDatabase(name)
    }

    private fun makeVersion(version: Int, fill: (SQLiteDatabase) -> Unit) {
        val path = "org.appfiler.data.AppFilerDatabase/$version.json"
        val schema = JSONObject(instrumentation.context.assets.open(path).bufferedReader().readText()).getJSONObject("database")
        val file = context.getDatabasePath(name).apply { parentFile!!.mkdirs() }
        SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
            val entities = schema.getJSONArray("entities")
            for (i in 0 until entities.length()) {
                val entity = entities.getJSONObject(i)
                val table = entity.getString("tableName")
                db.execSQL(entity.getString("createSql").replace("\${TABLE_NAME}", table))
                val indices = entity.optJSONArray("indices") ?: continue
                for (j in 0 until indices.length()) {
                    db.execSQL(indices.getJSONObject(j).getString("createSql").replace("\${TABLE_NAME}", table))
                }
            }
            val setup = schema.getJSONArray("setupQueries")
            for (i in 0 until setup.length()) db.execSQL(setup.getString(i))
            fill(db)
            db.version = version
        }
    }

    private fun open() = Room.databaseBuilder(context, AppFilerDatabase::class.java, name)
        .addMigrations(AppFilerDatabase.MIGRATION_1_2, AppFilerDatabase.MIGRATION_2_3)
        .build()

    @Test
    fun version2KeepsItsWidgetsAndHowTheyLook() {
        makeVersion(2) { db ->
            db.execSQL("INSERT INTO tag VALUES (1, 'Games', 'games', 0), (2, 'Work', 'work', 1)")
            db.execSQL("INSERT INTO app_tag VALUES ('org.a', 'org.a.Main', 1, 0, 'user')")
            db.execSQL("INSERT INTO widget VALUES (26, 2, 'medium', 1), (27, NULL, 'medium', 1)")
            db.execSQL("INSERT INTO widget_tag VALUES (26, 1), (26, 2), (27, 1)")
        }
        val db = open()
        try {
            val widgets = WidgetRepository(db)
            // Small, as they were drawn, and without the name that is new.
            assertEquals(WidgetEntity(26, 2, WidgetTextSize.SMALL, showNames = true, showTagName = false), widgets.load(26)?.widget)
            assertEquals(WidgetEntity(27, null, WidgetTextSize.SMALL, showNames = true, showTagName = false), widgets.load(27)?.widget)
            assertEquals(setOf(1L, 2L), widgets.load(26)?.tagIds)
            assertEquals(setOf(1L), widgets.load(27)?.tagIds)
            assertEquals(listOf("Games", "Work"), db.tagDao().getTags().map { it.name })
            assertEquals(1, db.tagDao().getAllAppTags().size)
            widgets.setTags(28, setOf(1))
            assertEquals("a new one shows its tag's name", WidgetEntity(28, null, WidgetTextSize.SMALL, true, true), widgets.load(28)?.widget)
        } finally {
            db.close()
        }
    }

    @Test
    fun version1KeepsEveryRowAndGetsWidgets() {
        makeVersion(1) { db ->
            db.execSQL("INSERT INTO tag VALUES (3, 'Games', 'games', 1), (5, 'Église', 'église', 0)")
            db.execSQL("INSERT INTO app_tag VALUES ('org.a', 'org.a.Main', 3, 4, 'user'), ('org.b', 'org.b.Main', 3, 2, 'rule')")
            db.execSQL("INSERT INTO app_tag_removed VALUES ('org.a', 'org.a.Main', 5)")
            db.execSQL("INSERT INTO app_on_other_storage VALUES ('org.b')")
        }
        val db = open()
        try {
            val dao = db.tagDao()
            assertEquals(listOf(TagEntity(5, "Église", "église", 0), TagEntity(3, "Games", "games", 1)), dao.getTags())
            assertEquals(
                listOf(
                    AppTagEntity("org.b", "org.b.Main", 3, 2, TagSource.RULE),
                    AppTagEntity("org.a", "org.a.Main", 3, 4, TagSource.USER),
                ),
                dao.getAllAppTags(),
            )
            assertEquals(listOf(AppTagRemovedEntity("org.a", "org.a.Main", 5)), dao.getAllRemoved())
            assertEquals(listOf("org.b"), dao.getOnOtherStorage())

            // The new tables work, and a new tag's id isn't a used one.
            val widgets = WidgetRepository(db)
            assertNull(widgets.load(7))
            assertEquals(true, widgets.setTags(7, setOf(3)))
            assertEquals(setOf(3L), widgets.load(7)?.tagIds)
            assertEquals(6L, dao.insertTag(TagEntity(name = "New", nameKey = "new", position = 2)))
        } finally {
            db.close()
        }
    }
}
