package com.echo.loomi

import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.toShape
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import kotlin.random.Random

private const val SHAPE_COUNT = 6
private var shapeIndex by mutableIntStateOf(Random.nextInt(SHAPE_COUNT))

/** Call once per screen: picks a different shape each time the screen is opened. */
@Composable
fun RerollAvatarShapeOnOpen() {
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_START) {
                shapeIndex = (shapeIndex + 1 + Random.nextInt(SHAPE_COUNT - 1)) % SHAPE_COUNT
            }
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun avatarShape(): Shape = when (shapeIndex) {
    0 -> MaterialShapes.Cookie4Sided
    1 -> MaterialShapes.Clover8Leaf
    2 -> MaterialShapes.Bun
    3 -> MaterialShapes.Arrow
    4 -> MaterialShapes.Clover4Leaf
    else -> MaterialShapes.Sunny
}.toShape()
