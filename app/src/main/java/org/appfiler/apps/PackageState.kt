// SPDX-License-Identifier: GPL-3.0-or-later

package org.appfiler.apps

/** What the package manager says about one package. */
sealed interface PackageState {
    data class Installed(
        val enabled: Boolean,
        val archived: Boolean,
        val onOtherStorage: Boolean = false,
    ) : PackageState

    /**
     * `NameNotFoundException`: uninstalled, or no longer visible to AppFiler.
     * Without QUERY_ALL_PACKAGES, the two can't be told apart.
     */
    data object NotFound : PackageState

    /** Anything else went wrong: the system couldn't answer. */
    data object LookupFailed : PackageState
}

/** The result of asking for every launcher activity. */
sealed interface QueryResult {
    data class Ok(val apps: List<LaunchableApp>) : QueryResult

    data object Failed : QueryResult
}
