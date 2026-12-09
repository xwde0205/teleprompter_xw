package com.example.teleprompter_xw.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.border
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
import androidx.compose.material3.Slider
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.teleprompter_xw.AppLanguage
import com.example.teleprompter_xw.R
import com.example.teleprompter_xw.data.OverlayConfig
import com.example.teleprompter_xw.data.OverlayConfigRepository
import com.example.teleprompter_xw.ui.theme.BrandYellow
import kotlinx.coroutines.launch
import android.app.Activity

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
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.settings_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                }
            )
        }
    ) { innerPadding ->
        val context = LocalContext.current
        val c = config ?: return@Scaffold
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 20.dp)
                .verticalScroll(rememberScrollState())
        ) {
            SliderItem(
                label = stringResource(R.string.label_font_size),
                valueText = "${c.fontSizeSp.toInt()} sp",
                value = c.fontSizeSp,
                valueRange = 14f..44f,
                steps = 29,
                onChange = { c.copy(fontSizeSp = it) },
                onFinish = ::save
            )
            SliderItem(
                label = stringResource(R.string.label_line_spacing),
                valueText = stringResource(R.string.times_value, 1f + c.lineSpacingFactor),
                value = c.lineSpacingFactor,
                valueRange = 0f..1f,
                onChange = { c.copy(lineSpacingFactor = it) },
                onFinish = ::save
            )
            SliderItem(
                label = stringResource(R.string.label_bg_opacity),
                valueText = "${(c.backgroundOpacity * 100).toInt()}%",
                value = c.backgroundOpacity,
                valueRange = 0f..0.95f,
                onChange = { c.copy(backgroundOpacity = it) },
                onFinish = ::save
            )
            SliderItem(
                label = stringResource(R.string.label_marker_pos),
                valueText = stringResource(R.string.marker_value, (c.markerFraction * 100).toInt()),
                value = c.markerFraction,
                valueRange = 0.05f..0.6f,
                onChange = { c.copy(markerFraction = it) },
                onFinish = ::save
            )
            SliderItem(
                label = stringResource(R.string.label_speed),
                valueText = "${c.defaultSpeed.toInt()}",
                value = c.defaultSpeed,
                valueRange = 0f..20f,
                steps = 19,
                onChange = { c.copy(defaultSpeed = it) },
                onFinish = ::save
            )
            Spacer(Modifier.height(16.dp))
            Text(
                text = stringResource(R.string.settings_tip),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 24.dp)
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))
            LanguageSection(
                current = AppLanguage.resolve(context),
                onSelect = { sel -> (context as? Activity)?.let { AppLanguage.set(it, sel) } }
            )
            AboutSection()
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
            style = MaterialTheme.typography.titleSmall
        )
        Box(modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
            OutlinedButton(
                onClick = { expanded = true },
                modifier = Modifier.fillMaxWidth()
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
        // 品牌标志：与桌面图标同款（白圆底 + 悬浮提词窗）
        Box(
            modifier = Modifier
                .size(56.dp)
                .clip(CircleShape)
        ) {
            Image(
                painterResource(R.drawable.ic_launcher_foreground),
                contentDescription = null,
                modifier = Modifier.fillMaxSize()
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

@Composable
private fun SliderItem(
    label: String,
    valueText: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    steps: Int = 0,
    onChange: (Float) -> OverlayConfig,
    onFinish: (OverlayConfig) -> Unit
) {
    var dragging by remember { mutableStateOf(false) }
    var localValue by remember(value) { mutableStateOf(value) }

    Column(modifier = Modifier.fillMaxWidth().padding(top = 16.dp)) {
        Row(modifier = Modifier.fillMaxWidth()) {
            Text(label, style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.weight(1f))
            Text(
                valueText,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary
            )
        }
        Slider(
            value = if (dragging) localValue else value,
            onValueChange = {
                localValue = it
                dragging = true
                onChange(it)
            },
            onValueChangeFinished = {
                dragging = false
                onFinish(onChange(localValue))
            },
            valueRange = valueRange,
            steps = steps
        )
    }
}
