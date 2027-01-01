// SPDX-License-Identifier: GPL-3.0-or-later

package org.appfiler.apps

import org.appfiler.data.AppKey

/**
 * One launcher activity, as the system reports it right now. A package with
 * two launcher icons gives two of these, each tagged separately.
 *
 * The label is read from the system each time and never stored.
 *
 * [onOtherStorage]: installed on storage that can be taken out, such as an SD
 * card, not on the phone's own.
 *
 * [installPath]: where this version of the app is installed. Android gives it
 * a new one at every update, so it tells whether an icon read earlier is
 * still the app's own. Never stored.
 */
data class LaunchableApp(
    val key: AppKey,
    val label: String,
    val onOtherStorage: Boolean = false,
    val installPath: String = "",
)
