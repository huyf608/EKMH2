package com.ekmhckq.app

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.theme.ColorSchemeMode
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.ThemeController

/** Compose 底栏状态（Kotlin <-> Java 桥接） */
object EkmhDockState {
    var selected by mutableIntStateOf(0)
}

/**
 * 1:1 复刻 SukiSU 的 GlassDockMiuix 底栏：
 * modifier = padding(horizontal = 24.dp).widthIn(max = 400.dp)，
 * 仅把图标/文字换成 EKMH 的（已导入 / 册 / 导入 / 设置）。
 */
fun installDock(view: ComposeView, dark: Boolean, onSelect: (Int) -> Unit) {
    view.setContent {
        val controller = remember {
            ThemeController(
                colorSchemeMode = if (dark) ColorSchemeMode.Dark else ColorSchemeMode.Light,
                isDark = dark
            )
        }
        MiuixTheme(controller = controller) {
            val icons: List<ImageVector> = listOf(
                ImageVector.vectorResource(R.drawable.ic_tab_imported),
                ImageVector.vectorResource(R.drawable.ic_tab_book),
                ImageVector.vectorResource(R.drawable.ic_tab_import),
                ImageVector.vectorResource(R.drawable.ic_tab_settings)
            )
            val items = listOf(
                GlassDockItem(icons[0], null, "已导入", "已导入"),
                GlassDockItem(icons[1], null, "册", "册"),
                GlassDockItem(icons[2], null, "导入", "导入"),
                GlassDockItem(icons[3], null, "设置", "设置")
            )
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
                GlassDockMiuix(
                    items = items,
                    selectedIndex = EkmhDockState.selected,
                    onSelect = { idx -> EkmhDockState.selected = idx; onSelect(idx) },
                    backdrop = null,
                    modifier = Modifier
                        .padding(horizontal = 24.dp)
                        .widthIn(max = 400.dp)
                )
            }
        }
    }
}
