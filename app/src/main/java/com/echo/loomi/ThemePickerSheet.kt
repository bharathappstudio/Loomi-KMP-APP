package com.echo.loomi.ui.theme

import android.os.Build
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ThemePickerBottomSheet(
    selected: ThemePresetId,
    onSelect: (ThemePresetId) -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        shape = RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp),
        containerColor = MaterialTheme.colorScheme.surface,
        dragHandle = null
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 24.dp)
        ) {
            val gap = 12.dp
            val tile = (maxWidth - gap * 3) / 4   // 4 tiles fill one line

            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(gap),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                // line 1: four themes, line 2: three themes in the center
                ThemePresets.chunked(4).forEach { line ->
                    Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                        line.forEach { preset ->
                            ThemeTile(
                                preset = preset,
                                size = tile,
                                isSelected = preset.id == selected,
                                onClick = { onSelect(preset.id) }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ThemeTile(
    preset: ThemePresetInfo,
    size: Dp,
    isSelected: Boolean,
    onClick: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val outline by animateColorAsState(
        if (isSelected) colors.primary else Color.Transparent,
        label = "tile_outline"
    )
    val shape = RoundedCornerShape(24.dp)
    val (top, left, right) = pieColors(preset)

    Box(
        modifier = Modifier
            .size(size)
            .clip(shape)
            .background(colors.surfaceContainerHigh)
            .border(2.5.dp, outline, shape)
            .selectable(selected = isSelected, role = Role.RadioButton, onClick = onClick)
            .semantics { contentDescription = preset.title },
        contentAlignment = Alignment.Center
    ) {
        // circle: top half, bottom left quarter, bottom right quarter
        Canvas(Modifier.fillMaxSize().padding(size * 0.18f)) {
            drawArc(top, startAngle = 180f, sweepAngle = 180f, useCenter = true)
            drawArc(left, startAngle = 90f, sweepAngle = 90f, useCenter = true)
            drawArc(right, startAngle = 0f, sweepAngle = 90f, useCenter = true)
        }
    }
}

/** The 3 colors of each theme circle: top, bottom left, bottom right. */
@Composable
private fun pieColors(preset: ThemePresetInfo): Triple<Color, Color, Color> = when (preset.id) {
    ThemePresetId.DEFAULT_DYNAMIC ->
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val wallpaper = dynamicLightColorScheme(LocalContext.current)
            Triple(wallpaper.inversePrimary, wallpaper.primaryContainer, wallpaper.primary)
        } else {
            Triple(Color(0xFFD0BCFF), Color(0xFFEADDFF), Color(0xFF6650A4))
        }
    ThemePresetId.SAGE_GREEN -> Triple(Color(0xFFA9D392), Color(0xFFD6E8CE), Color(0xFF6A9897))
    ThemePresetId.SUNSET_ORANGE -> Triple(Color(0xFFF3A86A), Color(0xFFFFDBC9), Color(0xFFB8591E))
    ThemePresetId.PURPLE_PINK -> Triple(Color(0xFFE3A8F0), Color(0xFFE6DEFF), Color(0xFFA287BD))
    ThemePresetId.OCEAN_BLUE -> Triple(Color(0xFF8CC8F0), Color(0xFFCBE6FF), Color(0xFF4C6B8A))
    ThemePresetId.SUNNY_YELLOW -> Triple(Color(0xFFEDC04A), Color(0xFFEBE78E), Color(0xFF759C62))
    ThemePresetId.DARK_GREY -> Triple(Color(0xFFC0C0C0), Color(0xFFE2E2E2), Color(0xFF6E6E6E))
}
