package com.ekmhckq.app

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Settings
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.theme.ColorSchemeMode
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.ThemeController

/** Compose 底栏状态（Kotlin <-> Java 桥接） */
object EkmhDockState {
    var selected by mutableIntStateOf(0)
}

/** 安装 SukiSU 的 GlassDockMiuix 底栏 */
fun installDock(view: ComposeView, dark: Boolean, onSelect: (Int) -> Unit) {
    val items = listOf(
        GlassDockItem(Icons.Filled.Home, null, "已导入", "已导入"),
        GlassDockItem(Icons.Filled.Menu, null, "册", "册"),
        GlassDockItem(Icons.Filled.Add, null, "导入", "导入"),
        GlassDockItem(Icons.Filled.Settings, null, "设置", "设置"),
    )
    view.setContent {
        val controller = remember {
            ThemeController(
                colorSchemeMode = if (dark) ColorSchemeMode.Dark else ColorSchemeMode.Light,
                isDark = dark
            )
        }
        MiuixTheme(controller = controller) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
                GlassDockMiuix(
                    items = items,
                    selectedIndex = EkmhDockState.selected,
                    onSelect = { idx -> EkmhDockState.selected = idx; onSelect(idx) },
                    backdrop = null,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}
