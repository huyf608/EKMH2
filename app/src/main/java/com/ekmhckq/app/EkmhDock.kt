package com.ekmhckq.app

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ekmhckq.app.ui.component.FloatingBottomBar
import com.ekmhckq.app.ui.component.FloatingBottomBarItem
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.material.isRuntimeShaderSupported
import top.yukonga.miuix.kmp.theme.ColorSchemeMode
import top.yukonga.miuix.kmp.theme.LocalContentColor as MiuixLocalContentColor
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.ThemeController

/** Compose 底栏状态（Kotlin <-> Java 桥接） */
object EkmhDockState {
    var selected by mutableIntStateOf(0)
}

/**
 * 1:1 照搬 SukiSU 的悬浮底栏（FloatingBottomBar + 液态玻璃），
 * 仅把图标/文字替换为 EKMH 的（已导入 / 册 / 导入 / 设置）。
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
            // 拖动跨过 tab 时只更新选中外观；停稳后（140ms）再回调真正切页，避免拖动卡顿
            val pending = EkmhDockState.selected
            LaunchedEffect(pending) {
                kotlinx.coroutines.delay(140)
                onSelect(pending)
            }
            val backdrop = rememberLayerBackdrop()
            val icons: List<ImageVector> = listOf(
                ImageVector.vectorResource(R.drawable.ic_tab_imported),
                ImageVector.vectorResource(R.drawable.ic_tab_book),
                ImageVector.vectorResource(R.drawable.ic_tab_import),
                ImageVector.vectorResource(R.drawable.ic_tab_settings)
            )
            val labels = listOf("已导入", "册", "导入", "设置")
            val bottomPadding = WindowInsets.navigationBars.asPaddingValues()
                .calculateBottomPadding()
                .let { inset -> if (inset != 0.dp) 8.dp + inset else 28.dp }
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
                FloatingBottomBar(
                    modifier = Modifier.padding(start = 28.dp, end = 28.dp, bottom = bottomPadding),
                    selectedIndex = EkmhDockState.selected,
                    onSelected = { idx -> EkmhDockState.selected = idx },
                    backdrop = backdrop,
                    tabsCount = labels.size,
                    isBlurEnabled = isRuntimeShaderSupported()
                ) { activateTab ->
                    labels.forEachIndexed { index, label ->
                        FloatingBottomBarItem(
                            selected = EkmhDockState.selected == index,
                            onClick = { activateTab(index) },
                            modifier = Modifier.defaultMinSize(minWidth = 76.dp)
                        ) {
                            BottomBarIconContent(
                                icon = icons[index],
                                iconPath = null,
                                contentDescription = label,
                                tint = MiuixLocalContentColor.current
                            )
                            Text(
                                text = label,
                                fontSize = 11.sp,
                                lineHeight = 14.sp,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Visible
                            )
                        }
                    }
                }
            }
        }
    }
}
