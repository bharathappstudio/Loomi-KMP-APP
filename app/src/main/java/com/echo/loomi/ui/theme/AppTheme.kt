package com.echo.loomi

import androidx.compose.runtime.Composable
import com.echo.loomi.ui.theme.LoomiTheme

/** Keeps screens that already say AppTheme { } working, using your own themes. */
@Composable
fun AppTheme(content: @Composable () -> Unit) = LoomiTheme(content = content)
