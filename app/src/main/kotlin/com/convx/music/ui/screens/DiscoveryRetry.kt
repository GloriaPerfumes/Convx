package com.convx.music.ui.screens

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.convx.music.R
import com.convx.music.ui.ios.compat.Text
import com.convx.music.ui.ios.foundation.IosTheme

@Composable
internal fun DiscoveryRetry(onRetry: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(stringResource(R.string.discovery_load_failed), color = IosTheme.colors.secondaryLabel)
        TextButton(onClick = onRetry) { Text(stringResource(R.string.retry), color = IosTheme.tint) }
    }
}
