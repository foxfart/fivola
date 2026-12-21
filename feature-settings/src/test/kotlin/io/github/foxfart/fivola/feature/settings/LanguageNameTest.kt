// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.foxfart.fivola.feature.settings

import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Locale

class LanguageNameTest {

    @Test
    fun `capitalises names that Java writes in lower case`() {
        assertEquals("Français", languageName(Locale.FRENCH))
        assertEquals("Español", languageName(Locale.forLanguageTag("es")))
        assertEquals("Italiano", languageName(Locale.ITALIAN))
    }

    @Test
    fun `keeps names that already start with a capital letter`() {
        assertEquals("English", languageName(Locale.ENGLISH))
        assertEquals("Deutsch", languageName(Locale.GERMAN))
        assertEquals("Nederlands", languageName(Locale.forLanguageTag("nl")))
    }
}
