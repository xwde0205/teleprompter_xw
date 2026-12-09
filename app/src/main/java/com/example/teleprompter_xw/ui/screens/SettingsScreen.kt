package com.example.teleprompter_xw.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.teleprompter_xw.AppLanguage
import com.example.teleprompter_xw.R
import com.example.teleprompter_xw.data.OverlayConfig
import com.example.teleprompter_xw.data.OverlayConfigRepository
import com.example.teleprompter_xw.ui.BubbleSliderView
import com.example.teleprompter_xw.ui.OverlaySettingSpec
import com.example.teleprompter_xw.ui.OverlaySettingSpecs
import com.example.teleprompter_xw.ui.SpeedPreviewView
import com.example.teleprompter_xw.ui.theme.BrandYellow
import com.example.teleprompter_xw.ui.theme.BrandYellowDark
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import android.app.Activity

/** 速度预览区：数值停止变化后延时收起（与悬浮窗面板一致） */
private const val SPEED_PREVIEW_HIDE_DELAY_MS = 3000L

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    configRepository: OverlayConfigRepository,
    onBack: () -> Unit
) {
    var config by remember { mutableStateOf<OverlayConfig?>(null) }
    val scope = rememberCoroutineScope()

    fun save(newConfig: OverlayConfig) {
        scope.launch { configRepository.save(newConfig) }
    }

    LaunchedEffect(Unit) {
        configRepository.configFlow.collect { config = it }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.settings_title), style = MaterialTheme.typography.titleLarge) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                },
                colors = androidx.compose.material3.TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                )
            )
        }
    ) { innerPadding ->
        val context = LocalContext.current
        val c = config ?: return@Scaffold
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp)
                .verticalScroll(rememberScrollState())
        ) {
            // 提词窗外观：分组卡片（Google 设置风格），滑杆定义与悬浮窗面板共用
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(MaterialTheme.shapes.large)
                    .background(MaterialTheme.colorScheme.surfaceContainer)
                    .padding(horizontal = 16.dp, vertical = 12.dp)
            ) {
                // 与悬浮窗设置面板共用同一份设置项定义（ui/OverlaySettingSpecs），外观风格保持一致
                // 一行 2 个设置项，与悬浮窗面板的网格排布一致
                OverlaySettingSpecs.all.chunked(2).forEachIndexed { rowIndex, rowSpecs ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = if (rowIndex == 0) 4.dp else 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        rowSpecs.forEach { spec ->
                            Box(modifier = Modifier.weight(1f)) {
                                SliderItem(
                                    spec = spec,
                                    config = c,
                                    onSave = ::save,
                                    topPadding = 0.dp
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.height(14.dp))
                Text(
                    text = stringResource(R.string.settings_tip),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.height(16.dp))
            // 文稿文字颜色：预设色板，选中即保存，提词窗实时生效
            TextColorSection(
                current = c.textColor,
                onSelect = { sel -> save(c.copy(textColor = sel)) }
            )
            Spacer(Modifier.height(16.dp))
            // 文稿文字加粗：开关，选中即保存，提词窗实时生效
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(MaterialTheme.shapes.medium)
                    .background(MaterialTheme.colorScheme.surfaceContainer)
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    stringResource(R.string.label_text_bold),
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.weight(1f)
                )
                // 与悬浮窗设置面板共用同一套开关配色（见 TeleprompterOverlayService 的 Switch tintList）
                val lightTheme = MaterialTheme.colorScheme.background.luminance() > 0.5f
                val switchAccent = if (lightTheme) BrandYellowDark else BrandYellow
                Switch(
                    checked = c.textBold,
                    onCheckedChange = { checked -> save(c.copy(textBold = checked)) },
                    colors = SwitchDefaults.colors(
                        // 打开态：底色轨道 + 主题色描边 + 主题色圆钮（与滑杆按钮/悬浮提词按钮同款描边语言）
                        checkedTrackColor = if (lightTheme) Color.White else Color(0xFF3A3B42),
                        checkedBorderColor = switchAccent,
                        checkedThumbColor = switchAccent,
                        checkedIconColor = Color.Transparent,
                        uncheckedTrackColor = if (lightTheme) Color(0xFFE4E4DF) else Color(0xFF3A3B42),
                        uncheckedThumbColor = if (lightTheme) Color(0xFF9E9E9E) else Color(0xFF8E8E93),
                        uncheckedBorderColor = Color.Transparent,
                        uncheckedIconColor = Color.Transparent
                    )
                )
            }
            Spacer(Modifier.height(16.dp))
            LanguageSection(
                current = AppLanguage.resolve(context),
                onSelect = { sel -> (context as? Activity)?.let { AppLanguage.set(it, sel) } }
            )
            AboutSection()
        }
    }
}

/** 文稿文字颜色：预设色板圆点，选中的加品牌色描边；点击即保存，提词窗实时生效 */
@Composable
private fun TextColorSection(
    current: Int,
    onSelect: (Int) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            stringResource(R.string.label_text_color),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier
                .padding(horizontal = 4.dp)
                .padding(bottom = 10.dp)
        )
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            OverlaySettingSpecs.textColorPresets.forEach { preset ->
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .background(Color(preset))
                        .border(
                            width = if (preset == current) 3.dp else 1.dp,
                            color = if (preset == current) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)
                            },
                            shape = CircleShape
                        )
                        .clickable { onSelect(preset) }
                )
            }
        }
    }
}

/** 语言设置：下拉菜单选择，跟随系统 / 中文 / English，改动立即生效并重建界面 */
@Composable
private fun LanguageSection(
    current: String,
    onSelect: (String) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    val options = listOf(
        "system" to stringResource(R.string.language_follow_system),
        "zh" to stringResource(R.string.language_chinese),
        "en" to stringResource(R.string.language_english)
    )
    val currentLabel = options.firstOrNull { it.first == current }?.second
        ?: options.first().second

    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        Text(
            stringResource(R.string.label_language),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier
                .padding(horizontal = 4.dp)
                .padding(bottom = 8.dp)
        )
        Box(modifier = Modifier.fillMaxWidth()) {
            OutlinedButton(
                onClick = { expanded = true },
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.medium
            ) {
                Text(currentLabel)
                Spacer(Modifier.weight(1f))
                Icon(Icons.Default.ArrowDropDown, contentDescription = null)
            }
            DropdownMenu(
                expanded = expanded,
                onDismissRequest = { expanded = false }
            ) {
                options.forEach { (value, label) ->
                    DropdownMenuItem(
                        text = { Text(label) },
                        trailingIcon = if (current == value) {
                            { Icon(Icons.Default.Check, contentDescription = null) }
                        } else null,
                        onClick = {
                            expanded = false
                            if (current != value) onSelect(value)
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun AboutSection() {
    val context = androidx.compose.ui.platform.LocalContext.current
    val versionName = remember {
        try {
            @Suppress("DEPRECATION")
            context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "1.0"
        } catch (e: Exception) {
            "1.0"
        }
    }

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 32.dp)
    ) {
        // 品牌标志：与桌面图标同款（白圆底 + 悬浮提词窗），放大 1.5 倍裁切，比例与桌面一致
        Box(
            modifier = Modifier
                .size(56.dp)
                .clip(CircleShape)
                .background(Color.White)
        ) {
            Image(
                painterResource(R.drawable.ic_launcher_foreground),
                contentDescription = null,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer(scaleX = 1.5f, scaleY = 1.5f)
            )
        }
        Spacer(Modifier.height(12.dp))
        Text(
            stringResource(R.string.app_name),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onBackground
        )
        Spacer(Modifier.height(4.dp))
        Text(
            stringResource(R.string.version_format, versionName),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(8.dp))
        Text(
            stringResource(R.string.about_tagline),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center
        )
    }
}

/** 设置滑杆：与悬浮窗面板共用 ui/BubbleSliderView（按钮嵌在轨道内、数值气泡跟随按钮），拖动即实时保存。
 *  速度滑杆拖动时在下方弹出实时滚动预览区，数值停止变化 3 秒后自动收起 */
@Composable
private fun SliderItem(
    spec: OverlaySettingSpec,
    config: OverlayConfig,
    onSave: (OverlayConfig) -> Unit,
    topPadding: androidx.compose.ui.unit.Dp = 16.dp
) {
    var showPreview by remember { mutableStateOf(false) }
    var hideTick by remember { mutableStateOf(0) }

    LaunchedEffect(showPreview, hideTick) {
        if (showPreview) {
            delay(SPEED_PREVIEW_HIDE_DELAY_MS)
            showPreview = false
        }
    }

    Column(modifier = Modifier.fillMaxWidth().padding(top = topPadding)) {
        Text(spec.label(LocalContext.current), style = MaterialTheme.typography.titleSmall)
        // 滑杆配色跟随当前主题（暗色/亮色），悬浮窗面板恒为暗色（在其调用处写死）
        val sliderDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
        AndroidView(
            factory = { context ->
                BubbleSliderView(context).apply {
                    configure(spec.range.start, spec.range.endInclusive, spec.steps)
                    setValue(spec.valueOf(config))
                    format = spec.format
                    setDarkTheme(sliderDark)
                }
            },
            modifier = Modifier
                .fillMaxWidth()
                .height(36.dp),
            update = { view ->
                view.setDarkTheme(sliderDark)
                view.setValue(spec.valueOf(config))
                // 每次重组刷新回调，确保闭包拿到最新 config（避免旧快照覆盖其他设置项）
                view.onValueChanged = { v ->
                    if (spec.isSpeed) {
                        showPreview = true
                        hideTick++
                    }
                    onSave(spec.update(config, v))
                }
                view.onDraggingFinished = {
                    if (spec.isSpeed) hideTick++
                }
            }
        )
        if (spec.isSpeed && showPreview) {
            SpeedPreviewContent(
                speed = config.defaultSpeed,
                fontSizeSp = config.fontSizeSp,
                lineSpacing = config.lineSpacingFactor
            )
        }
    }
}

/** 速度实时预览区：与悬浮窗面板共用 ui/SpeedPreviewView，样式同款（深色圆角、96dp 高） */
@Composable
private fun SpeedPreviewContent(
    speed: Float,
    fontSizeSp: Float,
    lineSpacing: Float
) {
    val sample = stringResource(R.string.speed_preview_sample)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp)
            .height(96.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(Color(0xFF1F1F1F))
    ) {
        AndroidView(
            factory = { context -> SpeedPreviewView(context) },
            modifier = Modifier.fillMaxSize(),
            update = { view -> view.update(speed, fontSizeSp, lineSpacing, sample) }
        )
    }
}
