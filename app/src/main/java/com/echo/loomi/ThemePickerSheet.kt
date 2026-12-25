package com.echo.loomi.ui.theme

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Highlight color for the selected row — matches the mint-green highlight in the design reference. */
private val SelectedRowColor = Color(0xFF9FE6B4)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ThemePickerBottomSheet(
    selected: ThemePresetId,
    onSelect: (ThemePresetId) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp)
        ) {
            Text(
                "Theme Preset",
                fontSize = 24.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(vertical = 12.dp),
                color = MaterialTheme.colorScheme.onSurface
            )

            ThemePresets.forEach { preset ->
                ThemePresetRow(
                    preset = preset,
                    isSelected = preset.id == selected,
                    onClick = { onSelect(preset.id) }
                )
                Spacer(Modifier.height(10.dp))
            }
        }
    }
}

@Composable
private fun ThemePresetRow(
    preset: ThemePresetInfo,
    isSelected: Boolean,
    onClick: () -> Unit
) {
    val isDark = isSystemInDarkTheme()
    val rowBackground = when {
        isSelected -> SelectedRowColor
        isDark -> Color.White.copy(alpha = 0.06f)
        else -> Color(0xFFEDEDED)
    }
    val titleColor = if (isSelected) Color.Black else MaterialTheme.colorScheme.onSurface
    val subtitleColor = if (isSelected) {
        Color.Black.copy(alpha = 0.7f)
    } else {
        MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f)
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(rowBackground)
            .clickable { onClick() }
            .padding(horizontal = 18.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(preset.title, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = titleColor)
            Spacer(Modifier.height(2.dp))
            Text(preset.subtitle, fontSize = 13.sp, color = subtitleColor)
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            preset.swatches.forEachIndexed { index, color ->
                if (index != 0) Spacer(Modifier.width(6.dp))
                Box(
                    modifier = Modifier
                        .size(24.dp)
                        .clip(RoundedCornerShape(50))
                        .background(color)
                )
            }
        }

        if (isSelected) {
            Spacer(Modifier.width(14.dp))
            Icon(Icons.Default.Check, contentDescription = "Selected", tint = Color.Black)
        }
    }
}
