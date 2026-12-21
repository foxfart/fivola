// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.foxfart.fivola.feature.settings

import androidx.annotation.RawRes
import androidx.annotation.StringRes

/**
 * A licence whose full text comes with the app: FIVOLA's own and those of the libraries and icons in
 * it. They all require that every copy of the app includes their text.
 *
 * @property title name of the licence, shown as the title of its page.
 * @property text the licence text; blank lines separate its paragraphs.
 */
enum class License(@param:StringRes val title: Int, @param:RawRes val text: Int) {
    GPL_3_0(R.string.license_gpl_3_0, R.raw.license_gpl_3_0),
    APACHE_2_0(R.string.license_apache_2_0, R.raw.license_apache_2_0),
    PROTOBUF(R.string.license_bsd_3_clause, R.raw.license_protobuf),
    LUCIDE(R.string.license_isc, R.raw.license_lucide),
    FEATHER(R.string.license_mit, R.raw.license_feather),
}
