// SPDX-License-Identifier: GPL-3.0-or-later

package org.appfiler.apps

import android.content.pm.ApplicationInfo
import android.os.storage.StorageManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

/** What counts as storage that can be taken out. The card is made up: no test here needs a real one. */
@RunWith(AndroidJUnit4::class)
class OtherStorageTest {
    private fun info(storage: UUID?, extraFlags: Int = 0) = ApplicationInfo().apply {
        storageUuid = storage
        flags = extraFlags
    }

    @Test
    fun onlyThePhonesOwnStorageIsInternal() {
        assertFalse(isOnOtherStorage(info(StorageManager.UUID_DEFAULT)))
        assertTrue(isOnOtherStorage(info(UUID.fromString("57f8f4bc-abf4-655f-bf67-946fc0f9f25b"))))
        assertTrue(isOnOtherStorage(info(StorageManager.UUID_DEFAULT, ApplicationInfo.FLAG_EXTERNAL_STORAGE)))
        assertTrue("unnamed storage keeps the tags", isOnOtherStorage(info(null)))
    }

    /** The system really fills the storage in, in both the list of apps and a lookup. */
    @Test
    fun appFilerItselfIsOnInternalStorage() {
        val installed = InstalledApps(InstrumentationRegistry.getInstrumentation().targetContext)
        val own = (installed.query() as QueryResult.Ok).apps.first { it.key.packageName == installed.ownPackage }
        assertFalse(own.onOtherStorage)
        assertEquals(
            PackageState.Installed(enabled = true, archived = false, onOtherStorage = false),
            installed.lookup(installed.ownPackage),
        )
    }
}
