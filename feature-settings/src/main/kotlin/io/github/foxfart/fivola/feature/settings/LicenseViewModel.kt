// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.foxfart.fivola.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class LicenseUiState(
    val license: License,
    /** The licence text, split so that a long text is laid out only where it is visible. Empty while loading. */
    val paragraphs: List<String> = emptyList(),
)

/**
 * The page with the full text of one licence.
 *
 * @param loadText reads the text of a licence away from the main thread.
 */
class LicenseViewModel(
    license: License,
    loadText: suspend (License) -> String,
) : ViewModel() {

    private val _uiState = MutableStateFlow(LicenseUiState(license))
    val uiState: StateFlow<LicenseUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            val paragraphs = loadText(license).split(BLANK_LINES).map(String::trim).filter(String::isNotEmpty)
            _uiState.update { it.copy(paragraphs = paragraphs) }
        }
    }

    private companion object {
        val BLANK_LINES = Regex("""\R\s*\R""")
    }
}
