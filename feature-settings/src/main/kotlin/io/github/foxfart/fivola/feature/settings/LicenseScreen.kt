// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.foxfart.fivola.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.foxfart.fivola.designsystem.BackTopBar
import io.github.foxfart.fivola.designsystem.FivolaTheme

/** The page with one licence text, connected to its ViewModel. */
@Composable
fun LicenseRoute(viewModel: LicenseViewModel, onBack: () -> Unit) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    LicenseScreen(state, onBack)
}

@Composable
fun LicenseScreen(state: LicenseUiState, onBack: () -> Unit) {
    Scaffold(topBar = { BackTopBar(stringResource(state.license.title), onBack) }) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(state.paragraphs) { Text(it, style = MaterialTheme.typography.bodyMedium) }
        }
    }
}

private val previewState = LicenseUiState(
    License.LUCIDE,
    listOf("Copyright (c) Example", "Permission to use, copy, modify, and/or distribute this software is granted."),
)

@Preview(name = "License, light")
@Composable
private fun LicensePreview() = FivolaTheme(darkTheme = false, dynamicColor = false) {
    LicenseScreen(previewState) {}
}

@Preview(name = "License, dark")
@Composable
private fun LicenseDarkPreview() = FivolaTheme(darkTheme = true, dynamicColor = false) {
    LicenseScreen(previewState) {}
}
