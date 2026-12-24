package com.ekmhckq.app

import android.content.SharedPreferences
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** 主题设置页（Compose 版）：颜色 / 底栏导航 / 图标文字 / 交互手势 / 界面细节（不含主题包） */
class ThemeSettingsActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = getSharedPreferences("ekmhckq", 0)
        val dark = UiTheme.dark(this)
        setContent {
            MaterialTheme(colorScheme = if (dark) darkColorScheme() else lightColorScheme()) {
                ThemeSettingsScreen(prefs) { finish() }
            }
        }
    }
}

@Composable
private fun SectionTitle(t: String) {
    Text(t, fontWeight = FontWeight.Bold, fontSize = 14.sp,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = 14.dp, bottom = 6.dp))
}

@Composable
private fun SwitchRow(title: String, desc: String?, value: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 15.sp)
            if (desc != null) Text(desc, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = value, onCheckedChange = onChange)
    }
}

@Composable
private fun ChipRow(items: List<Pair<String, String>>, selected: String, onSelect: (String) -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items.forEach { (key, label) ->
            val sel = key == selected
            Text(
                label,
                fontSize = 13.sp,
                color = if (sel) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                modifier = Modifier
                    .clickable { onSelect(key) }
                    .background(if (sel) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant)
                    .padding(horizontal = 12.dp, vertical = 6.dp)
            )
        }
    }
}

@Composable
private fun ThemeSettingsScreen(prefs: SharedPreferences, onBack: () -> Unit) {
    fun write(block: SharedPreferences.Editor.() -> Unit) {
        val e = prefs.edit()
        e.block()
        e.putBoolean("theme_dirty", true)
        e.apply()
    }
    var darkUi by remember { mutableStateOf(prefs.getBoolean("dark_ui", false)) }
    var themeColor by remember { mutableStateOf(prefs.getString("theme_color", "auto") ?: "auto") }
    var themeMode by remember { mutableIntStateOf(prefs.getInt("theme_mode", 0)) }
    var uiStyle by remember { mutableStateOf(prefs.getString("ui_style", "default") ?: "default") }
    var dockBlur by remember { mutableStateOf(prefs.getBoolean("dock_blur", true)) }
    var dockFloating by remember { mutableStateOf(prefs.getBoolean("dock_floating", true)) }
    var dockLiquid by remember { mutableStateOf(prefs.getBoolean("dock_liquid", true)) }
    var dockBadge by remember { mutableStateOf(prefs.getBoolean("dock_badge", true)) }
    var dockDrag by remember { mutableStateOf(prefs.getBoolean("dock_drag", true)) }
    var dockHaptic by remember { mutableStateOf(prefs.getBoolean("dock_haptic", true)) }
    val labels = remember {
        mutableStateListOf(
            prefs.getString("dock_text_0", "已导入") ?: "已导入",
            prefs.getString("dock_text_1", "册") ?: "册",
            prefs.getString("dock_text_2", "导入") ?: "导入",
            prefs.getString("dock_text_3", "设置") ?: "设置"
        )
    }

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).verticalScroll(rememberScrollState()).padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("←", fontSize = 20.sp, modifier = Modifier.clickable { onBack() }.padding(8.dp))
            Text("主题设置", fontSize = 20.sp, fontWeight = FontWeight.Bold)
        }

        SectionTitle("颜色")
        Text("主题色", fontSize = 15.sp)
        ChipRow(listOf("auto" to "自动", "green" to "绿", "blue" to "蓝", "purple" to "紫", "orange" to "橙", "red" to "红"), themeColor) {
            themeColor = it; write { putString("theme_color", it) }
        }
        Spacer(Modifier.height(8.dp))
        Text("主题模式", fontSize = 15.sp)
        ChipRow(listOf("0" to "跟随系统", "1" to "浅色", "2" to "深色"), themeMode.toString()) {
            themeMode = it.toInt(); write { putInt("theme_mode", themeMode) }
        }
        SwitchRow("深色界面", "关闭则用浅色", darkUi) { darkUi = it; write { putBoolean("dark_ui", it) } }
        Text("界面风格", fontSize = 15.sp)
        ChipRow(listOf("default" to "默认", "miuix" to "Miuix", "material" to "Material"), uiStyle) {
            uiStyle = it; write { putString("ui_style", it) }
        }

        SectionTitle("底栏导航")
        SwitchRow("模糊", "启用底栏的玻璃模糊效果", dockBlur) { dockBlur = it; write { putBoolean("dock_blur", it) } }
        SwitchRow("悬浮底栏", "Apple 风格悬浮底栏（关闭用旧版 GlassDock）", dockFloating) { dockFloating = it; write { putBoolean("dock_floating", it) } }
        SwitchRow("液态玻璃", "启用悬浮底栏的折射高光", dockLiquid) { dockLiquid = it; write { putBoolean("dock_liquid", it) } }
        SwitchRow("导航栏角标", "（预留）EKMH 暂无角标数据", dockBadge) { dockBadge = it; write { putBoolean("dock_badge", it) } }

        SectionTitle("图标文字")
        labels.forEachIndexed { i, value ->
            OutlinedTextField(
                value = value,
                onValueChange = { v -> labels[i] = v; write { putString("dock_text_$i", v) } },
                label = { Text("底栏标签 ${i + 1}") },
                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                singleLine = true
            )
        }

        SectionTitle("交互手势")
        SwitchRow("拖动切换", "在底栏上左右拖动切换页面", dockDrag) { dockDrag = it; write { putBoolean("dock_drag", it) } }
        SwitchRow("点击震动反馈", "底栏点击时触发震动", dockHaptic) { dockHaptic = it; write { putBoolean("dock_haptic", it) } }

        SectionTitle("界面细节")
        Text("背景图：在设置页「自定义背景图」中设置", fontSize = 13.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(24.dp))
    }
}
