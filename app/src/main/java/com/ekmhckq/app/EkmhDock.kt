package com.ekmhckq.app

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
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
    var taskCount by mutableIntStateOf(0)
    var taskPercent by mutableIntStateOf(0)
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
            val ctx = LocalContext.current
            val prefs = remember { ctx.getSharedPreferences("ekmhckq", 0) }
            val floating = prefs.getBoolean("dock_floating", true)
            val blur = prefs.getBoolean("dock_blur", true) && prefs.getBoolean("dock_liquid", true)
            val baseLabels = listOf(
                prefs.getString("dock_text_0", "已导入") ?: "已导入",
                prefs.getString("dock_text_1", "册") ?: "册",
                prefs.getString("dock_text_2", "导入") ?: "导入",
                prefs.getString("dock_text_3", "设置") ?: "设置"
            )
            val baseIcons: List<ImageVector> = listOf(
                ImageVector.vectorResource(R.drawable.ic_tab_imported),
                ImageVector.vectorResource(R.drawable.ic_tab_book),
                ImageVector.vectorResource(R.drawable.ic_tab_import),
                ImageVector.vectorResource(R.drawable.ic_tab_settings)
            )
            // 固定「处理任务」项（有任务时显示百分比）
            val hasTask = EkmhDockState.taskCount > 0
            val taskLabel = if (hasTask) "处理 " + EkmhDockState.taskPercent + "%" else "处理任务"
            val labels = baseLabels.take(3) + taskLabel + baseLabels.drop(3)
            val icons: List<ImageVector> = baseIcons.take(3) + baseIcons[2] + baseIcons.drop(3)
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
                if (floating) {
                    val backdrop = rememberLayerBackdrop()
                    val bottomPadding = WindowInsets.navigationBars.asPaddingValues()
                        .calculateBottomPadding()
                        .let { inset -> if (inset != 0.dp) 8.dp + inset else 28.dp }
                    FloatingBottomBar(
                        modifier = Modifier.padding(start = 28.dp, end = 28.dp, bottom = bottomPadding),
                        selectedIndex = EkmhDockState.selected,
                        onSelected = { idx -> EkmhDockState.selected = idx; onSelect(idx) },
                        backdrop = backdrop,
                        tabsCount = labels.size,
                        isBlurEnabled = blur && isRuntimeShaderSupported()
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
                } else {
                    val items = labels.mapIndexed { i, l -> GlassDockItem(icons[i], null, l, l) }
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
}
