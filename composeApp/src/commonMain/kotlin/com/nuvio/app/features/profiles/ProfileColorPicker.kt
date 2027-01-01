package com.nuvio.app.features.profiles

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.custom_theme_color_number
import org.jetbrains.compose.resources.stringResource

/** The first color no profile has yet, so that new profiles can be told apart at a glance. */
internal fun unusedProfileColor(profiles: List<NuvioProfile>): String =
    PROFILE_COLORS.firstOrNull { color -> profiles.none { it.avatarColorHex.equals(color, ignoreCase = true) } }
        ?: PROFILE_COLORS[profiles.size % PROFILE_COLORS.size]

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ProfileColorPicker(
    selectedColorHex: String,
    onColorSelected: (String) -> Unit,
) {
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        PROFILE_COLORS.forEachIndexed { index, color ->
            val isSelected = color.equals(selectedColorHex, ignoreCase = true)
            val label = stringResource(Res.string.custom_theme_color_number, index + 1)
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(parseHexColor(color))
                    .border(
                        width = if (isSelected) 3.dp else 1.dp,
                        color = if (isSelected) MaterialTheme.colorScheme.onSurface else Color.White.copy(alpha = 0.2f),
                        shape = CircleShape,
                    )
                    .selectable(selected = isSelected, role = Role.RadioButton, onClick = { onColorSelected(color) })
                    .semantics { contentDescription = label },
            )
        }
    }
}
