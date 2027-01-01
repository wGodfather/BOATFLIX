package com.nuvio.app.features.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.core.ui.DEFAULT_INTERFACE_SCALE_PERCENT
import com.nuvio.app.core.ui.InterfaceScale
import com.nuvio.app.core.ui.MAX_INTERFACE_SCALE_PERCENT
import com.nuvio.app.core.ui.MIN_INTERFACE_SCALE_PERCENT
import com.nuvio.app.core.ui.nuvio
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.action_reset
import nuvio.composeapp.generated.resources.v151_set_scale_description
import nuvio.composeapp.generated.resources.v151_set_scale_larger
import nuvio.composeapp.generated.resources.v151_set_scale_smaller
import nuvio.composeapp.generated.resources.v151_set_scale_title
import nuvio.composeapp.generated.resources.v151_set_scale_value
import org.jetbrains.compose.resources.stringResource

/** Buttons instead of a slider: the page itself changes size, which would pull a slider away from under the mouse. */
@Composable
internal fun InterfaceScaleRow(isTablet: Boolean) {
    val percent by InterfaceScale.percent.collectAsStateWithLifecycle()
    val tokens = MaterialTheme.nuvio
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = if (isTablet) 20.dp else 16.dp, vertical = if (isTablet) 16.dp else 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier.weight(1f).padding(end = 12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = stringResource(Res.string.v151_set_scale_title),
                style = MaterialTheme.typography.bodyLarge,
                color = tokens.colors.textPrimary,
                fontWeight = FontWeight.Medium,
            )
            Text(
                text = stringResource(Res.string.v151_set_scale_description),
                style = MaterialTheme.typography.bodyMedium,
                color = tokens.colors.textMuted,
            )
            if (percent != DEFAULT_INTERFACE_SCALE_PERCENT) {
                TextButton(onClick = InterfaceScale::reset) { Text(stringResource(Res.string.action_reset)) }
            }
        }
        IconButton(onClick = InterfaceScale::decrease, enabled = percent > MIN_INTERFACE_SCALE_PERCENT) {
            Icon(Icons.Rounded.Remove, contentDescription = stringResource(Res.string.v151_set_scale_smaller))
        }
        Text(
            text = stringResource(Res.string.v151_set_scale_value, percent),
            modifier = Modifier.width(56.dp),
            style = MaterialTheme.typography.bodyMedium,
            color = tokens.colors.accent,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
            maxLines = 1,
        )
        IconButton(onClick = InterfaceScale::increase, enabled = percent < MAX_INTERFACE_SCALE_PERCENT) {
            Icon(Icons.Rounded.Add, contentDescription = stringResource(Res.string.v151_set_scale_larger))
        }
    }
}
