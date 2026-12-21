// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.foxfart.fivola.feature.settings

import java.io.File
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class LicenseViewModelTest {

    private val dispatcher = StandardTestDispatcher()

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `shows the paragraphs once the text is loaded`() = runTest(dispatcher) {
        val text = CompletableDeferred<String>()
        val vm = LicenseViewModel(License.APACHE_2_0) { text.await() }
        runCurrent()
        assertEquals(LicenseUiState(License.APACHE_2_0), vm.uiState.value)

        text.complete("Title\nVersion\n\nFirst\r\n\r\n\r\n  Second\n")
        runCurrent()
        assertEquals(listOf("Title\nVersion", "First", "Second"), vm.uiState.value.paragraphs)
    }

    @Test
    fun `the app shows the same GPL text as the LICENSE file`() {
        assertEquals(File("../LICENSE").readLines(), File("src/main/res/raw/license_gpl_3_0.txt").readLines())
    }
}
