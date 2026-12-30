// SPDX-License-Identifier: GPL-3.0-or-later

package org.appfiler.apps

import org.appfiler.data.AppKey

/**
 * One launcher activity, as the system reports it right now. A package with
 * two launcher icons gives two of these, each tagged separately.
 *
 * The label is read from the system each time and never stored.
 */
data class LaunchableApp(val key: AppKey, val label: String)
