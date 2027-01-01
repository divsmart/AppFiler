// SPDX-License-Identifier: GPL-3.0-or-later

package org.appfiler.data

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update

/**
 * Plain reads and writes on the tables. Only TagRepository (step 5)
 * calls these for real, inside transactions that keep the invariant between
 * app_tag and app_tag_removed.
 */
@Dao
interface TagDao {
    /** Fails with a constraint error if another tag has the same name key. */
    @Insert
    fun insertTag(tag: TagEntity): Long

    @Update
    fun updateTag(tag: TagEntity): Int

    /** Deleting a tag also deletes its app_tag and app_tag_removed rows (ON DELETE CASCADE). */
    @Query("DELETE FROM tag WHERE id = :id")
    fun deleteTag(id: Long): Int

    @Query("SELECT * FROM tag WHERE id = :id")
    fun getTag(id: Long): TagEntity?

    @Query("SELECT * FROM tag ORDER BY position, id")
    fun getTags(): List<TagEntity>

    @Insert
    fun insertAppTag(row: AppTagEntity)

    @Query("SELECT * FROM app_tag WHERE package_name = :packageName AND activity_name = :activityName ORDER BY tag_id")
    fun getAppTags(packageName: String, activityName: String): List<AppTagEntity>

    @Query("SELECT * FROM app_tag WHERE tag_id = :tagId ORDER BY position")
    fun getAppsInTag(tagId: Long): List<AppTagEntity>

    @Insert
    fun insertRemoved(row: AppTagRemovedEntity)

    @Query("SELECT * FROM app_tag_removed WHERE tag_id = :tagId ORDER BY package_name, activity_name")
    fun getRemovedForTag(tagId: Long): List<AppTagRemovedEntity>

    @Query("SELECT MAX(position) FROM tag")
    fun maxTagPosition(): Int?

    @Query("SELECT MAX(position) FROM app_tag WHERE tag_id = :tagId")
    fun maxAppPosition(tagId: Long): Int?

    @Query("SELECT * FROM app_tag WHERE package_name = :packageName AND activity_name = :activityName AND tag_id = :tagId")
    fun getAppTag(packageName: String, activityName: String, tagId: Long): AppTagEntity?

    @Query("SELECT * FROM app_tag_removed WHERE package_name = :packageName AND activity_name = :activityName AND tag_id = :tagId")
    fun getRemoved(packageName: String, activityName: String, tagId: Long): AppTagRemovedEntity?

    @Query("DELETE FROM app_tag WHERE package_name = :packageName AND activity_name = :activityName AND tag_id = :tagId")
    fun deleteAppTag(packageName: String, activityName: String, tagId: Long): Int

    @Query("DELETE FROM app_tag_removed WHERE package_name = :packageName AND activity_name = :activityName AND tag_id = :tagId")
    fun deleteRemoved(packageName: String, activityName: String, tagId: Long): Int

    @Update
    fun updateAppTags(rows: List<AppTagEntity>): Int

    @Update
    fun updateTags(tags: List<TagEntity>): Int

    @Query("SELECT * FROM app_tag ORDER BY tag_id, position")
    fun getAllAppTags(): List<AppTagEntity>

    @Query("SELECT * FROM app_tag_removed ORDER BY tag_id, package_name, activity_name")
    fun getAllRemoved(): List<AppTagRemovedEntity>

    @Query("SELECT * FROM app_tag_removed WHERE package_name = :packageName AND activity_name = :activityName ORDER BY tag_id")
    fun getRemovedForApp(packageName: String, activityName: String): List<AppTagRemovedEntity>

    /** Every app that has stored data: an assignment or a removal record. */
    @Query(
        "SELECT package_name, activity_name FROM app_tag UNION SELECT package_name, activity_name FROM app_tag_removed",
    )
    fun getStoredApps(): List<StoredApp>

    @Query("DELETE FROM app_tag WHERE package_name = :packageName")
    fun deletePackageAppTags(packageName: String): Int

    @Query("DELETE FROM app_tag_removed WHERE package_name = :packageName")
    fun deletePackageRemoved(packageName: String): Int

    /** The packages with stored data last seen on storage that can be taken out. */
    @Query("SELECT package_name FROM app_on_other_storage")
    fun getOnOtherStorage(): List<String>

    /** Notes the package, if it has stored data and isn't noted yet. */
    @Query(
        "INSERT OR IGNORE INTO app_on_other_storage (package_name) SELECT :packageName " +
            "WHERE EXISTS (SELECT 1 FROM app_tag WHERE package_name = :packageName) " +
            "OR EXISTS (SELECT 1 FROM app_tag_removed WHERE package_name = :packageName)",
    )
    fun noteOnOtherStorage(packageName: String)

    @Query("DELETE FROM app_on_other_storage WHERE package_name = :packageName")
    fun forgetOnOtherStorage(packageName: String): Int

    /** Drops the notes of packages that have no stored data any more. */
    @Query(
        "DELETE FROM app_on_other_storage WHERE package_name NOT IN " +
            "(SELECT package_name FROM app_tag UNION SELECT package_name FROM app_tag_removed)",
    )
    fun forgetUntaggedOnOtherStorage(): Int
}

/** One row of [TagDao.getStoredApps]. */
data class StoredApp(
    @ColumnInfo(name = "package_name") val packageName: String,
    @ColumnInfo(name = "activity_name") val activityName: String,
)
