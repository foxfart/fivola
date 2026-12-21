// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.foxfart.fivola.designsystem

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * The name FIVOLA as a wordmark, with rising volume bars as the left side of the "A".
 *
 * Letters and bars are separate drawables on the same canvas, so that each takes its colour from
 * the theme and follows light, dark and Dynamic Color.
 *
 * @param height height of the drawing; the width follows from it. The default suits a top app bar.
 */
@Composable
fun FivolaWordmark(modifier: Modifier = Modifier, height: Dp = 18.72.dp) {
    val description = stringResource(R.string.wordmark)
    Box(
        modifier
            .semantics(mergeDescendants = true) {
                contentDescription = description
                role = Role.Image
                heading()
            }
            .size(width = height * WORDMARK_ASPECT_RATIO, height = height),
    ) {
        Icon(
            painter = painterResource(R.drawable.ic_wordmark_letters),
            contentDescription = null,
            modifier = Modifier.fillMaxSize(),
            tint = MaterialTheme.colorScheme.onSurface,
        )
        Icon(
            painter = painterResource(R.drawable.ic_wordmark_bars),
            contentDescription = null,
            modifier = Modifier.fillMaxSize(),
            tint = MaterialTheme.colorScheme.primary,
        )
    }
}

/** Width to height of the canvas that both wordmark drawables share. */
private const val WORDMARK_ASPECT_RATIO = 473f / 104f

@Preview(name = "Wordmark, light")
@Composable
private fun WordmarkPreview() = FivolaTheme(darkTheme = false, dynamicColor = false) {
    Surface { FivolaWordmark(Modifier.padding(16.dp)) }
}

@Preview(name = "Wordmark, dark")
@Composable
private fun WordmarkDarkPreview() = FivolaTheme(darkTheme = true, dynamicColor = false) {
    Surface { FivolaWordmark(Modifier.padding(16.dp)) }
}
