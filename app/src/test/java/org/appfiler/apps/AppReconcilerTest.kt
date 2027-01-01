// SPDX-License-Identifier: GPL-3.0-or-later

package org.appfiler.apps

import org.appfiler.data.AppKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Every rule of the plan's §2 and §3, and decision B, with a fake lookup and a fake clock. */
class AppReconcilerTest {
    private val own = AppKey("org.appfiler", "org.appfiler.MainActivity")
    private val reconciler = AppReconciler(own.packageName)

    private val signal = AppKey("org.signal", "org.signal.Main")
    private val signalRenamed = AppKey("org.signal", "org.signal.NewMain")
    private val camera = AppKey("org.camera", "org.camera.Photo")
    private val video = AppKey("org.camera", "org.camera.Video")

    private fun query(vararg keys: AppKey) = QueryResult.Ok((listOf(own) + keys).map { LaunchableApp(it, it.activityName) })

    private fun lookupOf(vararg states: Pair<String, PackageState>): (String) -> PackageState {
        val map = states.toMap()
        return { pkg -> map[pkg] ?: error("unexpected lookup of $pkg") }
    }

    private val noLookups: (String) -> PackageState = { error("no lookup expected, got $it") }
    private val installed = PackageState.Installed(enabled = true, archived = false)

    private fun reconcile(
        query: QueryResult,
        stored: Set<AppKey>,
        lookup: (String) -> PackageState = noLookups,
        since: Map<String, Long> = emptyMap(),
        now: Long = 1_000_000,
    ) = reconciler.reconcile(query, stored, lookup, since, now)

    private fun done(result: ReconcileResult) = result as ReconcileResult.Done

    private fun assertNothingChanges(result: ReconcileResult) {
        val done = done(result)
        assertEquals(emptyMap<AppKey, AppKey>(), done.remaps)
        assertEquals(emptySet<String>(), done.deletedPackages)
    }

    // Present apps

    @Test
    fun `an app in the query needs nothing, and isn't even looked up`() {
        val result = done(reconcile(query(signal), setOf(signal)))
        assertNothingChanges(result)
        assertEquals(emptyMap<String, Outcome>(), result.outcomes)
    }

    @Test
    fun `an update that keeps its activity name needs nothing`() {
        // The key doesn't change, so an updated app is simply present.
        assertNothingChanges(reconcile(query(signal), setOf(signal)))
    }

    @Test
    fun `a package with two launcher activities gives two entries, each with its own tags`() {
        val result = done(reconcile(query(camera, video), setOf(camera, video)))
        assertNothingChanges(result)
        assertEquals(emptyMap<String, Outcome>(), result.outcomes)
    }

    // Remapping a renamed activity

    @Test
    fun `a single renamed launcher activity is remapped`() {
        val result = done(reconcile(query(signalRenamed), setOf(signal), lookupOf("org.signal" to installed)))
        assertEquals(mapOf(signal to signalRenamed), result.remaps)
        assertEquals(Outcome.REMAPPED, result.outcomes["org.signal"])
        assertEquals(emptySet<String>(), result.deletedPackages)
    }

    @Test
    fun `a rename onto an activity that already has stored data is ambiguous, not remapped`() {
        // The plan's §2 allows a remap only to an activity with no stored
        // data. The repository still merges safely if one ever happens
        // (TagRepositoryReconcileTest).
        val result = done(
            reconcile(query(signalRenamed), setOf(signal, signalRenamed), lookupOf("org.signal" to installed)),
        )
        assertEquals(emptyMap<AppKey, AppKey>(), result.remaps)
        assertEquals(Outcome.AMBIGUOUS, result.outcomes["org.signal"])
    }

    @Test
    fun `a rename with several new launcher activities is ambiguous, and the data is kept`() {
        val other = AppKey("org.signal", "org.signal.Other")
        val result = done(reconcile(query(signalRenamed, other), setOf(signal), lookupOf("org.signal" to installed)))
        assertNothingChanges(result)
        assertEquals(Outcome.AMBIGUOUS, result.outcomes["org.signal"])
    }

    @Test
    fun `an installed, enabled package with no launcher activity left is ambiguous, and the data is kept`() {
        // For example an app that hid its own icon, or one caught mid-update.
        val result = done(reconcile(query(), setOf(signal), lookupOf("org.signal" to installed)))
        assertNothingChanges(result)
        assertEquals(Outcome.AMBIGUOUS, result.outcomes["org.signal"])
    }

    @Test
    fun `one of two launcher activities going missing is ambiguous, and both keep their data`() {
        val result = done(reconcile(query(camera), setOf(camera, video), lookupOf("org.camera" to installed)))
        assertNothingChanges(result)
        assertEquals(Outcome.AMBIGUOUS, result.outcomes["org.camera"])
    }

    // Disabled and archived

    @Test
    fun `a disabled app keeps its data`() {
        val disabled = PackageState.Installed(enabled = false, archived = false)
        val result = done(reconcile(query(), setOf(signal), lookupOf("org.signal" to disabled)))
        assertNothingChanges(result)
        assertEquals(Outcome.DISABLED, result.outcomes["org.signal"])
    }

    @Test
    fun `an archived app keeps its data`() {
        val archived = PackageState.Installed(enabled = true, archived = true)
        val result = done(reconcile(query(), setOf(signal), lookupOf("org.signal" to archived)))
        assertNothingChanges(result)
        assertEquals(Outcome.ARCHIVED, result.outcomes["org.signal"])
    }

    // Uninstalled: the second check (decision B)

    @Test
    fun `a first NotFound deletes nothing and records when it was seen`() {
        val result = done(reconcile(query(), setOf(signal), lookupOf("org.signal" to PackageState.NotFound), now = 100))
        assertNothingChanges(result)
        assertEquals(Outcome.PENDING_UNINSTALL, result.outcomes["org.signal"])
        assertEquals(mapOf("org.signal" to 100L), result.notFoundSince)
    }

    @Test
    fun `a second NotFound 4,9 seconds later still deletes nothing, and keeps the first time`() {
        val result = done(
            reconcile(
                query(), setOf(signal), lookupOf("org.signal" to PackageState.NotFound),
                since = mapOf("org.signal" to 100L), now = 100 + 4_900,
            ),
        )
        assertNothingChanges(result)
        assertEquals(mapOf("org.signal" to 100L), result.notFoundSince)
    }

    @Test
    fun `a second NotFound 5 seconds later deletes the package`() {
        val result = done(
            reconcile(
                query(), setOf(signal), lookupOf("org.signal" to PackageState.NotFound),
                since = mapOf("org.signal" to 100L), now = 100 + UNINSTALL_RECHECK_MS,
            ),
        )
        assertEquals(setOf("org.signal"), result.deletedPackages)
        assertEquals(Outcome.UNINSTALLED, result.outcomes["org.signal"])
        assertEquals(emptyMap<String, Long>(), result.notFoundSince)
    }

    @Test
    fun `a package found between the two checks clears its record, and a later NotFound starts again`() {
        val found = done(reconcile(query(signal), setOf(signal), since = mapOf("org.signal" to 100L), now = 6_000))
        assertNothingChanges(found)
        assertEquals(emptyMap<String, Long>(), found.notFoundSince)

        // Well past 5 seconds after the first sighting, but the record was
        // cleared, so this is a first sighting again: nothing is deleted.
        val again = done(
            reconcile(
                query(), setOf(signal), lookupOf("org.signal" to PackageState.NotFound),
                since = found.notFoundSince, now = 7_000,
            ),
        )
        assertNothingChanges(again)
        assertEquals(mapOf("org.signal" to 7_000L), again.notFoundSince)
    }

    @Test
    fun `a package found disabled between the checks also clears its record`() {
        val disabled = PackageState.Installed(enabled = false, archived = false)
        val result = done(
            reconcile(query(), setOf(signal), lookupOf("org.signal" to disabled), since = mapOf("org.signal" to 100L)),
        )
        assertEquals(emptyMap<String, Long>(), result.notFoundSince)
    }

    // A failed or implausible refresh changes nothing (§3)

    @Test
    fun `a failed query changes nothing`() {
        assertEquals(ReconcileResult.Skipped(SkipReason.QUERY_FAILED), reconcile(QueryResult.Failed, setOf(signal)))
    }

    @Test
    fun `an empty query changes nothing`() {
        assertEquals(ReconcileResult.Skipped(SkipReason.QUERY_EMPTY), reconcile(QueryResult.Ok(emptyList()), setOf(signal)))
    }

    @Test
    fun `a query without AppFiler's own activity changes nothing`() {
        val withoutSelf = QueryResult.Ok(listOf(LaunchableApp(camera, "Camera")))
        assertEquals(ReconcileResult.Skipped(SkipReason.QUERY_MISSING_SELF), reconcile(withoutSelf, setOf(signal)))
    }

    @Test
    fun `one failed lookup changes nothing at all, even for packages already decided`() {
        // org.camera is NotFound past 5 seconds and would be deleted, but
        // org.signal's lookup fails, so the whole refresh is abandoned.
        val result = reconcile(
            query(), setOf(camera, signal),
            lookupOf("org.camera" to PackageState.NotFound, "org.signal" to PackageState.LookupFailed),
            since = mapOf("org.camera" to 0L), now = 10_000,
        )
        assertEquals(ReconcileResult.Skipped(SkipReason.LOOKUP_FAILED), result)
    }

    // Storage that can be taken out, such as an SD card

    private fun cardGone(since: Map<String, Long>, now: Long) = done(
        reconciler.reconcile(query(), setOf(signal), gone, since, now, lastOnOtherStorage = setOf("org.signal")),
    )

    @Test
    fun `an app last seen on a card is never deleted, however often it's NotFound`() {
        for (now in listOf(0L, UNINSTALL_RECHECK_MS, 1_000_000)) {
            val result = cardGone(since = mapOf("org.signal" to 0L), now = now)
            assertNothingChanges(result)
            assertEquals(Outcome.OTHER_STORAGE, result.outcomes["org.signal"])
            assertEquals("no recheck is due", emptyMap<String, Long>(), result.notFoundSince)
        }
    }

    @Test
    fun `a card in the phone doesn't protect an app on internal storage`() {
        val result = done(
            reconciler.reconcile(
                query(), setOf(signal), gone, mapOf("org.signal" to 0L), UNINSTALL_RECHECK_MS,
                lastOnOtherStorage = setOf("org.camera"),
            ),
        )
        assertEquals(setOf("org.signal"), result.deletedPackages)
    }

    @Test
    fun `where each installed app is, hidden ones included`() {
        val card = LaunchableApp(camera, "Camera", onOtherStorage = true)
        val result = done(
            reconciler.reconcile(
                QueryResult.Ok(listOf(LaunchableApp(own, "AppFiler"), card)),
                setOf(signal),
                lookupOf("org.signal" to PackageState.Installed(enabled = false, archived = false, onOtherStorage = true)),
                emptyMap(), 0,
            ),
        )
        assertEquals(mapOf(own.packageName to false, "org.camera" to true, "org.signal" to true), result.onOtherStorage)
    }

    @Test
    fun `an archived app on internal storage doesn't say where it was`() {
        val result = done(
            reconciler.reconcile(
                query(), setOf(signal), lookupOf("org.signal" to PackageState.Installed(enabled = true, archived = true)), emptyMap(), 0,
            ),
        )
        assertTrue("org.signal" !in result.onOtherStorage)
    }

    // UninstallCheck: the records between refreshes

    private class FakeClock(var now: Long = 0)

    private fun check(clock: FakeClock) = UninstallCheck(reconciler, clock::now)

    private val gone = lookupOf("org.signal" to PackageState.NotFound)

    @Test
    fun `the recheck is due 5 seconds after the first sighting`() {
        val clock = FakeClock(1_000)
        val check = check(clock)
        assertNull(check.nextRecheckAt())
        check.refresh(query(), setOf(signal), gone)
        assertEquals(1_000 + UNINSTALL_RECHECK_MS, check.nextRecheckAt())
    }

    @Test
    fun `NotFound twice 5 seconds apart, on screen, deletes`() {
        val clock = FakeClock(0)
        val check = check(clock)
        check.refresh(query(), setOf(signal), gone)
        clock.now = UNINSTALL_RECHECK_MS
        assertEquals(setOf("org.signal"), done(check.refresh(query(), setOf(signal), gone)).deletedPackages)
        assertNull(check.nextRecheckAt())
    }

    @Test
    fun `callback refreshes before 5 seconds never delete, however many there are`() {
        val clock = FakeClock(0)
        val check = check(clock)
        for (t in listOf(0L, 500, 1_000, 2_500, 4_999)) {
            clock.now = t
            assertNothingChanges(check.refresh(query(), setOf(signal), gone))
        }
        assertEquals(mapOf("org.signal" to 0L), check.notFoundSince)
    }

    @Test
    fun `leaving the screen clears every record, so nothing is deleted`() {
        val clock = FakeClock(0)
        val check = check(clock)
        check.refresh(query(), setOf(signal), gone)
        check.onStop()
        assertEquals(emptyMap<String, Long>(), check.notFoundSince)
        clock.now = 60_000
        // Back on screen: this NotFound is a first sighting again.
        val result = done(check.refresh(query(), setOf(signal), gone))
        assertNothingChanges(result)
        assertEquals(mapOf("org.signal" to 60_000L), check.notFoundSince)
    }

    @Test
    fun `a failed refresh between the checks deletes nothing and doesn't count as a check`() {
        val clock = FakeClock(0)
        val check = check(clock)
        check.refresh(query(), setOf(signal), gone)
        clock.now = 5_000
        assertTrue(check.refresh(QueryResult.Failed, setOf(signal), gone) is ReconcileResult.Skipped)
        assertEquals("the record survives a failed refresh", mapOf("org.signal" to 0L), check.notFoundSince)
        clock.now = 6_000
        assertEquals(setOf("org.signal"), done(check.refresh(query(), setOf(signal), gone)).deletedPackages)
    }

    @Test
    fun `after a failed refresh, the recheck waits 5 seconds, not 0`() {
        val clock = FakeClock(0)
        val check = check(clock)
        check.refresh(query(), setOf(signal), gone)
        // Every retry fails too: each is 5 seconds after the last one.
        for (now in listOf(5_000L, 10_000, 15_000)) {
            clock.now = now
            check.refresh(QueryResult.Failed, setOf(signal), gone)
            assertEquals(now + UNINSTALL_RECHECK_MS, check.nextRecheckAt())
        }
        clock.now = 20_000
        assertEquals(setOf("org.signal"), done(check.refresh(query(), setOf(signal), gone)).deletedPackages)
        assertNull(check.nextRecheckAt())
    }

    @Test
    fun `a successful refresh before the recheck doesn't put it off`() {
        val clock = FakeClock(0)
        val check = check(clock)
        check.refresh(query(), setOf(signal), gone)
        clock.now = 1_000
        check.refresh(QueryResult.Failed, setOf(signal), gone)
        clock.now = 2_000
        check.refresh(query(), setOf(signal), gone)
        assertEquals(UNINSTALL_RECHECK_MS, check.nextRecheckAt())
    }

    @Test
    fun `an aborted refresh between the checks deletes nothing`() {
        val clock = FakeClock(0)
        val check = check(clock)
        check.refresh(query(), setOf(signal), gone)
        clock.now = 5_000
        val aborted = check.refresh(query(), setOf(signal), lookupOf("org.signal" to PackageState.LookupFailed))
        assertEquals(ReconcileResult.Skipped(SkipReason.LOOKUP_FAILED), aborted)
        assertEquals(mapOf("org.signal" to 0L), check.notFoundSince)
    }
}
