// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.foxfart.fivola.feature.settings

import java.util.Locale

/**
 * The name of [locale]'s language, written in that language and starting with a capital letter.
 *
 * Java returns some language names in lower case, such as "français", "español" or "italiano",
 * because that is how they are written inside a sentence. Shown on their own as a setting's
 * value, they need a capital letter like every other value on the screen.
 */
internal fun languageName(locale: Locale): String =
    locale.getDisplayLanguage(locale).replaceFirstChar { it.titlecase(locale) }
