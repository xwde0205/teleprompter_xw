package com.example.teleprompter_xw.ui.screens

import android.app.Activity
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.teleprompter_xw.AppLanguage
import com.example.teleprompter_xw.R
import com.example.teleprompter_xw.data.OverlayConfig
import com.example.teleprompter_xw.data.OverlayConfigRepository
import com.example.teleprompter_xw.ui.OverlaySettingsContentView
import kotlinx.coroutines.delay

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    configRepository: OverlayConfigRepository,
    onBack: () -> Unit
) {
    var config by remember { mutableStateOf<OverlayConfig?>(null) }
    // 防抖写盘：拖动过程只做乐观更新+暂存，停止 300ms 后才真正写入 DataStore
    var pendingSave by remember { mutableStateOf<OverlayConfig?>(null) }
    var saveTick by remember { mutableIntStateOf(0) }

    fun save(newConfig: OverlayConfig) {
        config = newConfig
        pendingSave = newConfig
        saveTick++
    }

    LaunchedEffect(saveTick) {
        if (saveTick > 0) {
            delay(300)
            pendingSave?.let { configRepository.save(it) }
            pendingSave = null
        }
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
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                )
            )
        }
    ) { innerPadding ->
        val context = LocalContext.current
        val c = config ?: return@Scaffold
        val lightTheme = MaterialTheme.colorScheme.background.luminance() > 0.5f
        var selectedTab by remember { mutableIntStateOf(0) }
        var contentViewRef by remember { mutableStateOf<OverlaySettingsContentView?>(null) }

        DisposableEffect(Unit) {
            onDispose { contentViewRef?.release() }
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp)
                .verticalScroll(rememberScrollState())
        ) {
            Spacer(Modifier.height(8.dp))
            // 直接复用悬浮窗同一套 OverlaySettingsContentView，保证两处分页、范围与交互 100% 一致
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(MaterialTheme.shapes.large)
                    .background(MaterialTheme.colorScheme.surfaceContainer)
                    .padding(horizontal = 16.dp, vertical = 14.dp)
            ) {
                AndroidView(
                    factory = { ctx ->
                        OverlaySettingsContentView(
                            context = ctx,
                            isLightUi = lightTheme,
                            initialConfig = c,
                            onConfigChange = { transform ->
                                save(transform(pendingSave ?: config ?: c))
                            },
                            onTabChanged = { tab -> selectedTab = tab }
                        ).also { contentViewRef = it }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    update = { view -> view.bind(c) }
                )
            }

            if (selectedTab == 1) {
                Spacer(Modifier.height(14.dp))
                Text(
                    text = stringResource(R.string.settings_tip),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 4.dp)
                )
                Spacer(Modifier.height(16.dp))
                LanguageSection(
                    current = AppLanguage.resolve(context),
                    onSelect = { sel -> (context as? Activity)?.let { AppLanguage.set(it, sel) } }
                )
                AboutSection()
            } else {
                Spacer(Modifier.height(24.dp))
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
    val context = LocalContext.current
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
            textAlign = TextAlign.Center
        )
    }
}
