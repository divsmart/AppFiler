// SPDX-License-Identifier: GPL-3.0-or-later

package org.appfiler.data

/** A widget's settings, with everything needed to draw it, read at one moment. */
data class WidgetData(
    val widget: WidgetEntity,
    val tagIds: Set<Long>,
    /** Every tag, in order. */
    val tags: List<TagEntity>,
    val assignments: List<AppTagEntity>,
) {
    /** The widget's own tags, in AppFiler's order. */
    val widgetTags: List<TagEntity> get() = tags.filter { it.id in tagIds }

    /** The tag whose apps show: the one tapped last, or the first if that one is no longer in the widget. */
    val shownTag: TagEntity? get() = widgetTags.let { own -> own.firstOrNull { it.id == widget.selectedTagId } ?: own.firstOrNull() }
}

/**
 * The only place that writes the widget tables. It never writes a tag or an
 * assignment. The calls block, so callers run them off the main thread.
 *
 * Every call throws if the database is damaged, and none writes to it from
 * then on ([AppFilerDatabase.unlessDamaged]).
 */
class WidgetRepository(private val db: AppFilerDatabase) {
    private val dao = db.widgetDao()

    private fun <T> transaction(block: () -> T): T = db.unlessDamaged { db.runInTransaction<T> { block() } }

    /**
     * Reads everything about the widgets, and throws if it's damaged. AppFiler
     * doesn't show these tables, so without this it would never notice, and a
     * widget would go on sending people to AppFiler for nothing.
     */
    fun check() {
        transaction {
            dao.getWidgetIds()
            dao.getAllTags()
        }
    }

    /** Every tag, in order, to choose from. */
    fun tags(): List<TagEntity> = transaction { db.tagDao().getTags() }

    /** Null for a widget that hasn't been set up, or was set up before a damaged database was replaced. */
    fun load(widgetId: Int): WidgetData? = transaction {
        dao.getWidget(widgetId)?.let { widget ->
            WidgetData(widget, dao.getTagIds(widgetId).toSet(), db.tagDao().getTags(), db.tagDao().getAllAppTags())
        }
    }

    /**
     * Sets the tags of a widget, and its other settings with [change], which
     * is given the present ones, or the defaults for a new widget. Returns
     * false, and writes nothing, if none of [tagIds] exists any more.
     */
    fun setTags(widgetId: Int, tagIds: Set<Long>, change: (WidgetEntity) -> WidgetEntity = { it }): Boolean = transaction {
        val existing = db.tagDao().getTags().map { it.id }.filter { it in tagIds }
        if (existing.isEmpty()) return@transaction false
        dao.putWidget(change(dao.getWidget(widgetId) ?: WidgetEntity(widgetId)))
        dao.deleteTags(widgetId)
        dao.insertTags(existing.map { WidgetTagEntity(widgetId, it) })
        true
    }

    /**
     * A tag was tapped in a widget, which shows it from now on. Returns
     * whether that had to be saved. That includes a tag that showed already,
     * but only for being the first: otherwise another could take its place. A
     * tag that isn't the widget's, or no longer, changes nothing.
     */
    fun selectTag(widgetId: Int, tagId: Long): Boolean = transaction {
        val data = load(widgetId)
        if (data == null || tagId !in data.tagIds || data.widget.selectedTagId == tagId) return@transaction false
        dao.putWidget(data.widget.copy(selectedTagId = tagId))
        true
    }

    /** The widgets were removed from the home screen. */
    fun delete(widgetIds: Collection<Int>): Unit = transaction { widgetIds.forEach { dao.deleteWidget(it) } }
}
