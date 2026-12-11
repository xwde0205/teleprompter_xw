package com.example.teleprompter_xw.ui.screens

import android.app.Activity
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.teleprompter_xw.AppLanguage
import com.example.teleprompter_xw.R
import com.example.teleprompter_xw.data.OverlayConfig
import com.example.teleprompter_xw.data.OverlayConfigRepository
import com.example.teleprompter_xw.ui.OverlaySettingsContentView
import com.example.teleprompter_xw.ui.ScriptViewModel
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import android.widget.Toast
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    viewModel: ScriptViewModel,
    configRepository: OverlayConfigRepository,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val ioScope = rememberCoroutineScope()

    fun toast(resId: Int, vararg args: Any) {
        Toast.makeText(context, context.getString(resId, *args), Toast.LENGTH_SHORT).show()
    }

    // 待导出的 .md 备份文本与篇数（点「导出全部稿件」时生成，CreateDocument 回调里写盘）
    var pendingExportMd by remember { mutableStateOf<String?>(null) }
    var pendingExportCount by remember { mutableIntStateOf(0) }
    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/markdown")
    ) { uri ->
        val md = pendingExportMd
        val count = pendingExportCount
        pendingExportMd = null
        pendingExportCount = 0
        if (uri == null || md == null) return@rememberLauncherForActivityResult
        ioScope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(md.toByteArray(Charsets.UTF_8))
                        out.flush()
                    } ?: error("null stream")
                }.isSuccess
            }
            if (ok) toast(R.string.export_md_done, count) else toast(R.string.export_md_failed)
        }
    }
    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        ioScope.launch {
            val (fileName, text) = withContext(Dispatchers.IO) {
                val name = queryFileName(context, uri)
                if (name != null && !name.endsWith(".md", true) &&
                    !name.endsWith(".markdown", true)
                ) {
                    return@withContext name to null
                }
                val content = runCatching {
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        input.readBytes().toString(Charsets.UTF_8)
                    }
                }.getOrNull()
                name to content
            }
            if (fileName != null && !fileName.endsWith(".md", true) &&
                !fileName.endsWith(".markdown", true)
            ) {
                toast(R.string.import_file_invalid)
                return@launch
            }
            when {
                text == null -> toast(R.string.import_file_failed)
                text.isBlank() -> toast(R.string.import_file_empty)
                else -> {
                    val fallbackTitle = fileName?.removeSuffix(".md")
                        ?.removeSuffix(".markdown")?.trim().orEmpty()
                    viewModel.importFromMd(text, fallbackTitle) { imported, total ->
                        toast(R.string.import_md_result, imported, total)
                    }
                }
            }
        }
    }
    var config by remember { mutableStateOf<OverlayConfig?>(null) }
    // 防抖写盘：拖动过程只做乐观更新+暂存，停止 300ms 后才真正写入 DataStore
    var pendingSave by remember { mutableStateOf<OverlayConfig?>(null) }
    var saveTick by remember { mutableIntStateOf(0) }

    fun save(newConfig: OverlayConfig) {
        config = newConfig
        pendingSave = newConfig
        saveTick++
    }

    fun flushPendingSave() {
        val toSave = pendingSave ?: return
        pendingSave = null
        kotlinx.coroutines.CoroutineScope(
            kotlinx.coroutines.Dispatchers.IO + kotlinx.coroutines.NonCancellable
        ).launch {
            configRepository.save(toSave)
        }
    }

    fun flushAndBack() {
        flushPendingSave()
        onBack()
    }

    androidx.activity.compose.BackHandler { flushAndBack() }

    LaunchedEffect(saveTick) {
        if (saveTick > 0) {
            delay(300)
            pendingSave?.let { configRepository.save(it) }
            pendingSave = null
        }
    }

    LaunchedEffect(Unit) {
        configRepository.configFlow.collect {
            if (pendingSave == null) config = it
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.settings_title), style = MaterialTheme.typography.titleLarge) },
                navigationIcon = {
                    IconButton(onClick = ::flushAndBack) {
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
            onDispose {
                flushPendingSave()
                contentViewRef?.release()
            }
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
                Spacer(Modifier.height(14.dp))
                // 导入 / 导出备份：只在「显示排版」页签显示（从系统文件选择器导入 .md，全部稿件导出为 .md 备份）
                Text(
                    text = stringResource(R.string.import_export_section_title),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 4.dp)
                )
                Spacer(Modifier.height(8.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(
                        onClick = { importLauncher.launch(arrayOf("*/*")) },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(stringResource(R.string.menu_import_md))
                    }
                    OutlinedButton(
                        onClick = {
                            val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.getDefault()).format(Date())
                            val fileName = "${context.getString(R.string.app_name)}_备份_$stamp.md"
                            viewModel.exportAll(fileName) { count, md ->
                                if (count == 0) {
                                    toast(R.string.export_md_empty)
                                } else {
                                    pendingExportMd = md
                                    pendingExportCount = count
                                    exportLauncher.launch(fileName)
                                }
                            }
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(stringResource(R.string.menu_export_md))
                    }
                }
                Spacer(Modifier.height(14.dp))
                // 备份文件格式说明
                Text(
                    text = stringResource(R.string.md_format_section_title),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 4.dp)
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = stringResource(R.string.md_format_section_desc),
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

/** 查询 SAF 选择的文件显示名（拿不到时返回 null，导入则跳过扩展名校验） */
private fun queryFileName(context: android.content.Context, uri: android.net.Uri): String? {
    return runCatching {
        context.contentResolver.query(
            uri,
            arrayOf(android.provider.OpenableColumns.DISPLAY_NAME),
            null, null, null
        )?.use { cursor ->
            val idx = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
            if (idx >= 0 && cursor.moveToFirst()) cursor.getString(idx) else null
        }
    }.getOrNull()
}
