package com.ekmhckq.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import top.yukonga.miuix.kmp.blur.LayerBackdrop

@Composable
@ReadOnlyComposable
fun isInDarkTheme(): Boolean {
    return when (LocalColorMode.current) {
        1, 4 -> false
        2, 5, 6 -> true
        else -> isSystemInDarkTheme()
    }
}

val LocalColorMode = staticCompositionLocalOf { 0 }
val LocalEnableBlur = staticCompositionLocalOf { false }
val LocalEnableProgressiveBlur = staticCompositionLocalOf { false }

@Stable
class TopBarBandProgressState {
    var fraction by mutableFloatStateOf(1f)
}

val LocalTopBarBandProgress = staticCompositionLocalOf { TopBarBandProgressState() }
val LocalEnableFloatingBottomBar = staticCompositionLocalOf { false }
val LocalEnableFloatingBottomBarBlur = staticCompositionLocalOf { false }
val LocalEnableNavigationBadge = staticCompositionLocalOf { true }
val LocalModuleDescriptionMaxLines = staticCompositionLocalOf { 4 }
val LocalBackgroundImagePath = staticCompositionLocalOf { "" }
val LocalDynamicWallpaperActive = staticCompositionLocalOf { false }
val LocalAppBackgroundBackdrop = staticCompositionLocalOf<LayerBackdrop?> { null }
val LocalDynamicWallpaperFrameBackdrop = staticCompositionLocalOf<LayerBackdrop?> { null }
val LocalDynamicWallpaperFrame = compositionLocalOf<State<ImageBitmap?>> { mutableStateOf(null) }
val LocalBackgroundScrim = staticCompositionLocalOf<Color?> { null }
val LocalCardBackgroundAlpha = staticCompositionLocalOf { 0.6f }
