// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.foxfart.fivola.feature.settings

import android.content.Intent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.foxfart.fivola.designsystem.BackTopBar
import io.github.foxfart.fivola.designsystem.FivolaTheme
import io.github.foxfart.fivola.designsystem.ListRow
import io.github.foxfart.fivola.designsystem.SectionHeader

/** The about screen, connected to its ViewModel. */
@Composable
fun AboutRoute(viewModel: AboutViewModel, onBack: () -> Unit, onOpenLicense: (License) -> Unit) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbar = remember { SnackbarHostState() }
    val message = stringResource(R.string.about_developer_mode_on)
    LaunchedEffect(state.developerModeEnabled) {
        if (state.developerModeEnabled) {
            // Clear the flag only after the message is gone: it is the key of this effect, so
            // clearing it earlier would cancel the effect and take the message away at once.
            snackbar.showSnackbar(message)
            viewModel.onDeveloperModeMessageShown()
        }
    }
    AboutScreen(
        state = state,
        snackbar = snackbar,
        onBack = onBack,
        onVersionTapped = viewModel::onVersionTapped,
        onOpenSource = { context.startSafely(Intent(Intent.ACTION_VIEW, SOURCE_URL.toUri())) },
        onOpenLicense = onOpenLicense,
    )
}

private const val SOURCE_URL = "https://github.com/foxfart/fivola"

/** Libraries and icons in the app and their licences. */
private val thirdParty = listOf(
    R.string.about_lib_androidx to License.APACHE_2_0,
    R.string.about_lib_compose to License.APACHE_2_0,
    R.string.about_lib_kotlin to License.APACHE_2_0,
    R.string.about_lib_okio to License.APACHE_2_0,
    R.string.about_lib_icons to License.APACHE_2_0,
    R.string.about_lib_protobuf to License.PROTOBUF,
    R.string.about_lib_lucide to License.LUCIDE,
    R.string.about_lib_feather to License.FEATHER,
)

@Composable
fun AboutScreen(
    state: AboutUiState,
    snackbar: SnackbarHostState,
    onBack: () -> Unit,
    onVersionTapped: () -> Unit,
    onOpenSource: () -> Unit,
    onOpenLicense: (License) -> Unit,
) {
    Scaffold(
        topBar = { BackTopBar(stringResource(R.string.about_title), onBack) },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(bottom = 24.dp),
        ) {
            ListRow(
                title = stringResource(R.string.about_version),
                text = state.versionName,
                modifier = Modifier.clickable(onClick = onVersionTapped),
            )
            ListRow(
                title = stringResource(R.string.about_copyright),
                text = stringResource(R.string.about_copyright_text),
            )
            ListRow(
                title = stringResource(R.string.about_license),
                text = stringResource(R.string.about_license_text),
                modifier = Modifier.clickable { onOpenLicense(License.GPL_3_0) },
            )
            ListRow(
                title = stringResource(R.string.about_source),
                text = SOURCE_URL,
                modifier = Modifier.clickable(onClick = onOpenSource),
            )

            SectionHeader(stringResource(R.string.about_privacy))
            Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(
                    R.string.about_privacy_1,
                    R.string.about_privacy_2,
                    R.string.about_privacy_3,
                    R.string.about_privacy_titles,
                    R.string.about_privacy_4,
                    R.string.about_privacy_5,
                    R.string.about_privacy_6,
                ).forEach { Text(stringResource(it), style = MaterialTheme.typography.bodyMedium) }
            }

            SectionHeader(stringResource(R.string.about_trademarks))
            Text(
                stringResource(R.string.about_trademarks_text),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(horizontal = 16.dp),
            )

            SectionHeader(stringResource(R.string.about_third_party))
            Text(
                stringResource(R.string.about_third_party_text),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
            thirdParty.forEach { (name, license) ->
                ListRow(title = stringResource(name), modifier = Modifier.clickable { onOpenLicense(license) })
            }
        }
    }
}

@Preview(name = "About, light", heightDp = 1800)
@Composable
private fun AboutPreview() = FivolaTheme(darkTheme = false, dynamicColor = false) {
    AboutScreen(AboutUiState("0.1.0"), SnackbarHostState(), {}, {}, {}, {})
}

@Preview(name = "About, dark", heightDp = 1800)
@Composable
private fun AboutDarkPreview() = FivolaTheme(darkTheme = true, dynamicColor = false) {
    AboutScreen(AboutUiState("0.1.0"), SnackbarHostState(), {}, {}, {}, {})
}
