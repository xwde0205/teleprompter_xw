package com.example.teleprompter_xw.ui.screens

import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.teleprompter_xw.R

/**
 * 稿件编辑页：Google Keep / 文档式无边框输入——标题大字、正文占满，
 * 底部字数与预估时长做成小胶囊徽标，保存为顶栏文字按钮。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScriptEditorScreen(
    scriptId: Long?,
    viewModel: com.example.teleprompter_xw.ui.ScriptViewModel,
    onSaved: () -> Unit,
    onBack: () -> Unit
) {
    var title by remember { mutableStateOf("") }
    var content by remember { mutableStateOf("") }
    // 自动保存的落点 id：新建首次自动入库后切换为更新模式，保存按钮也用它避免重复建条
    var savedId by remember { mutableStateOf(scriptId) }
    // 上次已入库的标题/正文基线：与当前输入不一致才触发自动保存
    var lastSavedTitle by remember { mutableStateOf("") }
    var lastSavedContent by remember { mutableStateOf("") }

    LaunchedEffect(scriptId) {
        if (scriptId != null) {
            viewModel.getScript(scriptId)?.let {
                title = it.title
                content = it.content
                savedId = scriptId
                lastSavedTitle = it.title
                lastSavedContent = it.content
            }
        }
    }

    // 自动保存草稿：输入停止 1.5 秒后无感入库，闪退/误退不丢稿；空稿不落库
    LaunchedEffect(title, content) {
        if (title != lastSavedTitle || content != lastSavedContent) {
            kotlinx.coroutines.delay(1500)
            if (title.isBlank() && content.isBlank()) return@LaunchedEffect
            savedId = viewModel.saveDraft(savedId, title, content)
            lastSavedTitle = title
            lastSavedContent = content
        }
    }

    val context = androidx.compose.ui.platform.LocalContext.current
    fun flushAndBack() {
        if ((title != lastSavedTitle || content != lastSavedContent) &&
            (title.isNotBlank() || content.isNotBlank())
        ) {
            viewModel.save(savedId, title, content) {}
        }
        onBack()
    }
    // 系统返回键回到列表（此前没注册 BackHandler，返回键会直接退出 App）
    androidx.activity.compose.BackHandler { flushAndBack() }
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        stringResource(if (scriptId == null) R.string.editor_new else R.string.editor_edit),
                        style = MaterialTheme.typography.titleLarge
                    )
                },
                navigationIcon = {
                    IconButton(onClick = ::flushAndBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                },
                actions = {
                    // 保存：顶栏文字按钮（Google 应用惯例），主色高亮；用 savedId 避免与自动保存重复建条
                    TextButton(onClick = { viewModel.save(savedId, title, content) { onSaved() } }) {
                        Icon(
                            Icons.Default.Check,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(stringResource(R.string.save), style = MaterialTheme.typography.labelLarge)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                )
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp)
        ) {
            // 标题：无边框大字输入（Keep / 文档风格）
            TextField(
                value = title,
                onValueChange = { title = it },
                placeholder = {
                    Text(
                        stringResource(R.string.hint_title),
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                    )
                },
                textStyle = TextStyle(
                    fontSize = 24.sp,
                    lineHeight = 32.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onBackground
                ),
                singleLine = true,
                shape = MaterialTheme.shapes.medium,
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = Color.Transparent,
                    unfocusedContainerColor = Color.Transparent,
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent
                ),
                modifier = Modifier.fillMaxWidth()
            )
            // 正文：无边框，占满剩余空间
            TextField(
                value = content,
                onValueChange = { content = it },
                placeholder = {
                    Text(
                        stringResource(R.string.hint_content),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                    )
                },
                textStyle = TextStyle(
                    fontSize = 16.sp,
                    lineHeight = 24.sp,
                    color = MaterialTheme.colorScheme.onBackground
                ),
                shape = MaterialTheme.shapes.medium,
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = Color.Transparent,
                    unfocusedContainerColor = Color.Transparent,
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            )
            // 底部元信息：字数 + 预估时长，小胶囊徽标
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val overlayConfig by viewModel.overlayConfig.collectAsState()
                val speechRate = kotlin.math.round(overlayConfig.speechRate).toInt()
                EditorMetaChip(
                    text = stringResource(
                        R.string.editor_meta,
                        content.count { !it.isWhitespace() },
                        estimateSpeechDuration(content, speechRate, context),
                        speechRate
                    )
                )
            }
        }
    }
}

/** 底部元信息小胶囊：圆角灰底 + 小号文字 */
@Composable
private fun EditorMetaChip(text: String) {
    Box(
        modifier = Modifier
            .background(
                MaterialTheme.colorScheme.surfaceContainerHigh,
                RoundedCornerShape(8.dp)
            )
            .padding(horizontal = 10.dp, vertical = 5.dp)
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
