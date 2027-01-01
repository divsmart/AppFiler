// SPDX-License-Identifier: GPL-3.0-or-later

package org.appfiler.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Upsert

/** Plain reads and writes on the widget tables. Only WidgetRepository calls these. */
@Dao
interface WidgetDao {
    @Query("SELECT * FROM widget WHERE widget_id = :widgetId")
    fun getWidget(widgetId: Int): WidgetEntity?

    @Query("SELECT tag_id FROM widget_tag WHERE widget_id = :widgetId")
    fun getTagIds(widgetId: Int): List<Long>

    /** In this order so that it reads the same index as [getTagIds]. */
    @Query("SELECT * FROM widget_tag ORDER BY widget_id, tag_id")
    fun getAllTags(): List<WidgetTagEntity>

    @Query("SELECT widget_id FROM widget")
    fun getWidgetIds(): List<Int>

    @Upsert
    fun putWidget(widget: WidgetEntity)

    @Insert
    fun insertTags(rows: List<WidgetTagEntity>)

    @Query("DELETE FROM widget_tag WHERE widget_id = :widgetId")
    fun deleteTags(widgetId: Int): Int

    /** Deleting a widget also deletes its widget_tag rows (ON DELETE CASCADE). */
    @Query("DELETE FROM widget WHERE widget_id = :widgetId")
    fun deleteWidget(widgetId: Int): Int
}
