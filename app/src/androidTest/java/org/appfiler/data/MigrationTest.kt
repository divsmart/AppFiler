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
 * A real version 1 file, made from the exported schema 1.json, opened by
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

    private fun makeVersion1(fill: (SQLiteDatabase) -> Unit) {
        val path = "org.appfiler.data.AppFilerDatabase/1.json"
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
            db.version = 1
        }
    }

    @Test
    fun version1KeepsEveryRowAndGetsWidgets() {
        makeVersion1 { db ->
            db.execSQL("INSERT INTO tag VALUES (3, 'Games', 'games', 1), (5, 'Église', 'église', 0)")
            db.execSQL("INSERT INTO app_tag VALUES ('org.a', 'org.a.Main', 3, 4, 'user'), ('org.b', 'org.b.Main', 3, 2, 'rule')")
            db.execSQL("INSERT INTO app_tag_removed VALUES ('org.a', 'org.a.Main', 5)")
            db.execSQL("INSERT INTO app_on_other_storage VALUES ('org.b')")
        }
        val db = Room.databaseBuilder(context, AppFilerDatabase::class.java, name)
            .addMigrations(AppFilerDatabase.MIGRATION_1_2)
            .build()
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
