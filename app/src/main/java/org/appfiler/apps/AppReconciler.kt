// SPDX-License-Identifier: GPL-3.0-or-later

package org.appfiler.apps

import org.appfiler.data.AppKey

/** How long a package must stay NotFound, with AppFiler on screen, before its tags are deleted. */
const val UNINSTALL_RECHECK_MS = 5_000L

/** What happened to one package that has stored data but is missing from the launcher query. */
enum class Outcome {
    /** Disabled: hidden, tags kept. */
    DISABLED,

    /** Archived (Android 15+): hidden, tags kept. */
    ARCHIVED,

    /** Its only launcher activity was renamed by an update: tags moved to the new one. */
    REMAPPED,

    /** Installed and enabled, but no safe guess: hidden, tags kept. */
    AMBIGUOUS,

    /** NotFound once, or not yet for 5 seconds: hidden, nothing deleted yet. */
    PENDING_UNINSTALL,

    /** NotFound, but last seen on storage that can be taken out, so maybe only ejected: hidden, tags always kept. */
    OTHER_STORAGE,

    /** NotFound again at least 5 seconds after the first time: tags deleted. */
    UNINSTALLED,
}

/** Why a refresh changed nothing at all. */
enum class SkipReason { QUERY_FAILED, QUERY_EMPTY, QUERY_MISSING_SELF, LOOKUP_FAILED }

sealed interface ReconcileResult {
    /**
     * Nothing may change, and this refresh doesn't count as a check: the
     * first-NotFound times stay as they were.
     */
    data class Skipped(val reason: SkipReason) : ReconcileResult

    data class Done(
        /** Old activity to new activity, for each package whose only launcher activity was renamed. */
        val remaps: Map<AppKey, AppKey>,
        /** Packages to delete every row of. */
        val deletedPackages: Set<String>,
        /** Each missing package's outcome, for the screen and for tests. */
        val outcomes: Map<String, Outcome>,
        /** The first-NotFound times to keep for the next refresh. */
        val notFoundSince: Map<String, Long>,
        /** For each installed package seen now: whether it's on storage that can be taken out. */
        val onOtherStorage: Map<String, Boolean>,
    ) : ReconcileResult
}

/**
 * Compares the launcher query with the apps that have stored data, and says
 * what to change (docs/plans/milestone-2.md, §2 and §3). Plain Kotlin, so
 * every rule is a JVM unit test.
 *
 * An app missing from the query is never taken as uninstalled on that alone.
 * A failed, empty or implausible query changes nothing. A single NotFound
 * deletes nothing: the package must be NotFound again, on a refresh at least
 * [UNINSTALL_RECHECK_MS] after the first. And a package last seen on storage
 * that can be taken out, such as an SD card, is never deleted: Android gives
 * the same answer for an app on an ejected card as for an uninstalled one.
 */
class AppReconciler(private val ownPackage: String) {
    fun reconcile(
        query: QueryResult,
        stored: Set<AppKey>,
        lookup: (String) -> PackageState,
        notFoundSince: Map<String, Long>,
        now: Long,
        lastOnOtherStorage: Set<String> = emptySet(),
    ): ReconcileResult {
        val apps = when (query) {
            QueryResult.Failed -> return ReconcileResult.Skipped(SkipReason.QUERY_FAILED)
            is QueryResult.Ok -> query.apps
        }
        if (apps.isEmpty()) return ReconcileResult.Skipped(SkipReason.QUERY_EMPTY)
        // AppFiler always has a launcher activity, so a real result includes it.
        if (apps.none { it.key.packageName == ownPackage }) {
            return ReconcileResult.Skipped(SkipReason.QUERY_MISSING_SELF)
        }

        val present = apps.mapTo(HashSet()) { it.key }
        val storedByPackage = stored.groupBy { it.packageName }
        val missingPackages = stored.filter { it !in present }.mapTo(sortedSetOf()) { it.packageName }

        val remaps = mutableMapOf<AppKey, AppKey>()
        val deleted = mutableSetOf<String>()
        val outcomes = mutableMapOf<String, Outcome>()
        val stillNotFound = mutableMapOf<String, Long>()
        val onOtherStorage = apps.associateTo(mutableMapOf()) { it.key.packageName to it.onOtherStorage }

        for (pkg in missingPackages) {
            when (val state = lookup(pkg)) {
                // One unanswered lookup aborts the whole refresh.
                PackageState.LookupFailed -> return ReconcileResult.Skipped(SkipReason.LOOKUP_FAILED)
                PackageState.NotFound -> {
                    val since = notFoundSince[pkg]
                    if (pkg in lastOnOtherStorage) {
                        outcomes[pkg] = Outcome.OTHER_STORAGE
                    } else if (since != null && now - since >= UNINSTALL_RECHECK_MS) {
                        deleted += pkg
                        outcomes[pkg] = Outcome.UNINSTALLED
                    } else {
                        stillNotFound[pkg] = since ?: now
                        outcomes[pkg] = Outcome.PENDING_UNINSTALL
                    }
                }
                is PackageState.Installed -> {
                    // An archived app has no files, so "internal" says nothing about where it was.
                    if (state.onOtherStorage || !state.archived) onOtherStorage[pkg] = state.onOtherStorage
                    outcomes[pkg] = when {
                        state.archived -> Outcome.ARCHIVED
                        !state.enabled -> Outcome.DISABLED
                        else -> {
                            val remap = remapFor(storedByPackage.getValue(pkg), present.filter { it.packageName == pkg })
                            if (remap == null) {
                                Outcome.AMBIGUOUS
                            } else {
                                remaps += remap
                                Outcome.REMAPPED
                            }
                        }
                    }
                }
            }
        }
        return ReconcileResult.Done(remaps, deleted, outcomes, stillNotFound, onOtherStorage)
    }

    /**
     * A rename is assumed only when the package had exactly one stored
     * activity and now has exactly one launcher activity, which has no stored
     * data. Anything else is ambiguous, and nothing is guessed.
     */
    private fun remapFor(storedOfPackage: List<AppKey>, presentOfPackage: List<AppKey>): Pair<AppKey, AppKey>? {
        val old = storedOfPackage.singleOrNull() ?: return null
        val new = presentOfPackage.singleOrNull() ?: return null
        return if (new != old) old to new else null
    }
}

/**
 * Holds the first-NotFound times between refreshes, for as long as AppFiler
 * stays on screen (decision B). [onStop] clears them, so nothing is deleted
 * if AppFiler leaves the screen before the recheck. They're only in memory,
 * so a process death clears them too.
 */
class UninstallCheck(private val reconciler: AppReconciler, private val clock: () -> Long) {
    var notFoundSince: Map<String, Long> = emptyMap()
        private set

    /** No recheck before this, after a refresh that couldn't finish; null after one that did. */
    private var retryAt: Long? = null

    fun refresh(
        query: QueryResult,
        stored: Set<AppKey>,
        lookup: (String) -> PackageState,
        lastOnOtherStorage: Set<String> = emptySet(),
    ): ReconcileResult {
        val now = clock()
        val result = reconciler.reconcile(query, stored, lookup, notFoundSince, now, lastOnOtherStorage)
        when (result) {
            is ReconcileResult.Done -> {
                notFoundSince = result.notFoundSince
                retryAt = null
            }
            is ReconcileResult.Skipped -> retryAt = now + UNINSTALL_RECHECK_MS
        }
        return result
    }

    fun onStop() {
        notFoundSince = emptyMap()
        retryAt = null
    }

    /**
     * When the next recheck is due, on the same clock, or null if nothing is
     * pending. After a refresh that couldn't finish, the first-NotFound times
     * are unchanged and may be long past, so it waits [UNINSTALL_RECHECK_MS]
     * from that refresh instead of running again at once, over and over.
     */
    fun nextRecheckAt(): Long? {
        val due = (notFoundSince.values.minOrNull() ?: return null) + UNINSTALL_RECHECK_MS
        return maxOf(due, retryAt ?: due)
    }
}
