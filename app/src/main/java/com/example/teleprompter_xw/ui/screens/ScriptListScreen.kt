package com.example.teleprompter_xw.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.teleprompter_xw.R
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import com.example.teleprompter_xw.data.ScriptEntity
import kotlin.math.roundToInt
import com.example.teleprompter_xw.ui.ScriptViewModel
import com.example.teleprompter_xw.ui.theme.BrandYellow
import com.example.teleprompter_xw.ui.theme.BrandYellowDark
import kotlinx.coroutines.launch
import androidx.compose.ui.graphics.luminance
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 口播语速（字/分钟）：读取设置里的语速配置，默认 220，随设置变化实时刷新 */
@Composable
fun rememberSpeechRate(): Int {
    val context = LocalContext.current
    val flow = remember(context) {
        com.example.teleprompter_xw.data.OverlayConfigRepository(context).configFlow
    }
    val config by flow.collectAsState(initial = com.example.teleprompter_xw.data.OverlayConfig())
    return config.speechRate.roundToInt()
}

fun estimateSpeechDuration(text: String, charsPerMinute: Int, context: android.content.Context): String {
    val chars = text.count { !it.isWhitespace() }
    if (chars == 0) return context.getString(R.string.duration_sec_only, 0)
    val totalSeconds = (chars * 60.0 / charsPerMinute).toInt()
    val minutes = totalSeconds / 60
    val seconds = totalSeconds % 60
    return if (minutes > 0) context.getString(R.string.duration_min_sec, minutes, seconds)
    else context.getString(R.string.duration_sec_only, seconds)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScriptListScreen(
    viewModel: ScriptViewModel,
    onNewScript: () -> Unit,
    onOpenScript: (Long) -> Unit,
    onTeleprompt: (ScriptEntity) -> Unit,
    onOpenSettings: () -> Unit
) {
    val scripts by viewModel.scripts.collectAsState()
    val dateFormat = rememberDateFormatter()
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val context = LocalContext.current
    // 语速只在本屏收集一次：避免每张卡片各挂一个 DataStore Flow 收集器
    val speechRate = rememberSpeechRate()

    // 主页分两页：0 = 默认页（未完成稿件），1 = 完成页（完整滚动过的稿件，可切换排序）
    val pagerState = rememberPagerState(pageCount = { 2 })
    // 默认页排序：0 = 创建时间（默认），1 = 修改时间；均为新→旧，点击循环切换
    var pendingSortMode by androidx.compose.runtime.saveable.rememberSaveable {
        androidx.compose.runtime.mutableStateOf(0)
    }
    val pendingScripts = scripts.filter { it.completedAt == 0L }.let { pending ->
        if (pendingSortMode == 0) {
            pending.sortedByDescending { s -> s.createdAt }
        } else {
            pending.sortedByDescending { s -> s.updatedAt }
        }
    }
    // 完成页排序：0 = 完成时间（默认），1 = 创建时间，2 = 修改时间；均为新→旧，点击循环切换
    var completedSortMode by androidx.compose.runtime.saveable.rememberSaveable {
        androidx.compose.runtime.mutableStateOf(0)
    }
    val completedScripts = scripts.filter { it.completedAt > 0L }.let { completed ->
        when (completedSortMode) {
            1 -> completed.sortedByDescending { s -> s.createdAt }
            2 -> completed.sortedByDescending { s -> s.updatedAt }
            else -> completed.sortedByDescending { s -> s.completedAt }
        }
    }

    // 删除撤销：Snackbar 提示被删稿件，点「撤销」按原实体恢复入库
    val snackbarHostState = remember { SnackbarHostState() }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            Column {
                TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        // App 图标：与桌面/关于页同款（白圆底 + 悬浮提词窗）
                        // 自适应图标画布内容只占 2/3，桌面会放大裁切显示；这里同样放大 1.5 倍 + 圆形裁切，比例才与桌面一致
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(Color.White),
                            contentAlignment = Alignment.Center
                        ) {
                            Image(
                                painterResource(R.drawable.ic_launcher_foreground),
                                contentDescription = null,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .graphicsLayer(scaleX = 1.5f, scaleY = 1.5f)
                            )
                        }
                        Spacer(Modifier.width(10.dp))
                        Column {
                            Text(
                                stringResource(R.string.home_title),
                                style = MaterialTheme.typography.titleLarge,
                                color = MaterialTheme.colorScheme.onBackground
                            )
                            Text(
                                stringResource(R.string.home_subtitle),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                },
                actions = {
                    // 排序图标按钮 + 下拉菜单（跟随当前页签）：稿件页 创建/修改；已完成页 完成/创建/修改
                    Box {
                        var sortMenuOpen by androidx.compose.runtime.remember {
                            androidx.compose.runtime.mutableStateOf(false)
                        }
                        IconButton(onClick = { sortMenuOpen = true }) {
                            Icon(
                                painterResource(R.drawable.ic_sort),
                                contentDescription = stringResource(R.string.sort_menu_desc),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        androidx.compose.material3.DropdownMenu(
                            expanded = sortMenuOpen,
                            onDismissRequest = { sortMenuOpen = false }
                        ) {
                            val sortOptions: List<Pair<Int, Int>> = when (pagerState.currentPage) {
                                // (排序模式, 菜单文案)
                                0 -> listOf(0 to R.string.sort_current_created, 1 to R.string.sort_current_updated)
                                else -> listOf(
                                    0 to R.string.sort_current_completion,
                                    1 to R.string.sort_current_created,
                                    2 to R.string.sort_current_updated
                                )
                            }
                            val currentMode = when (pagerState.currentPage) {
                                0 -> pendingSortMode
                                else -> completedSortMode
                            }
                            sortOptions.forEach { (mode, labelRes) ->
                                androidx.compose.material3.DropdownMenuItem(
                                    text = { Text(stringResource(labelRes)) },
                                    trailingIcon = {
                                        if (mode == currentMode) {
                                            Icon(
                                                Icons.Default.Check,
                                                contentDescription = null,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                    },
                                    onClick = {
                                        when (pagerState.currentPage) {
                                            0 -> pendingSortMode = mode
                                            else -> completedSortMode = mode
                                        }
                                        sortMenuOpen = false
                                    }
                                )
                            }
                        }
                    }
                    IconButton(onClick = onOpenSettings) {
                        Icon(
                            Icons.Default.Settings,
                            contentDescription = stringResource(R.string.settings),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                )
            )
                // 主页两个页签：默认页 / 完成页，支持点击切换和左右滑动
                // 文字用中性色（选中=正文色，未选中=次要灰色），品牌黄只留在指示条上
                TabRow(
                    selectedTabIndex = pagerState.currentPage,
                    containerColor = MaterialTheme.colorScheme.background
                ) {
                    Tab(
                        selected = pagerState.currentPage == 0,
                        onClick = { scope.launch { pagerState.animateScrollToPage(0) } },
                        selectedContentColor = MaterialTheme.colorScheme.onSurface,
                        unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        text = {
                            Text(
                                "${stringResource(R.string.tab_scripts)} (${pendingScripts.size})",
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    )
                    Tab(
                        selected = pagerState.currentPage == 1,
                        onClick = { scope.launch { pagerState.animateScrollToPage(1) } },
                        selectedContentColor = MaterialTheme.colorScheme.onSurface,
                        unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        text = {
                            Text(
                                "${stringResource(R.string.tab_completed)} (${completedScripts.size})",
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    )
                }
            }
        },
        floatingActionButton = {
            // 新建入口只放在默认页；完成页专注查看已完成稿件
            if (pagerState.currentPage == 0) {
                ExtendedFloatingActionButton(
                onClick = onNewScript,
                modifier = Modifier.height(38.dp),
                shape = MaterialTheme.shapes.large,
                containerColor = BrandYellow,
                contentColor = Color(0xFF141414)
            ) {
                Icon(
                    Icons.Default.Add,
                    contentDescription = null,
                    tint = Color(0xFF141414),
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    stringResource(R.string.new_script),
                    color = Color(0xFF141414),
                    fontWeight = FontWeight.SemiBold
                )
            }
            }
        }
    ) { innerPadding ->
        HorizontalPager(
            state = pagerState,
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) { page ->
            val list = if (page == 0) pendingScripts else completedScripts
            val listState = androidx.compose.foundation.lazy.rememberLazyListState()
            var prevTopId by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf<Long?>(null) }
            // 新条目插入顶部时自动滚回顶部：新建台词/剪贴板导入后不用再手动下拉找新稿
            androidx.compose.runtime.LaunchedEffect(list.firstOrNull()?.id) {
                val topId = list.firstOrNull()?.id
                if (topId != null && prevTopId != null && topId > prevTopId!! &&
                    listState.firstVisibleItemIndex > 0
                ) {
                    listState.animateScrollToItem(0)
                }
                prevTopId = topId
            }
            if (list.isEmpty()) {
                Column(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Spacer(Modifier.height(16.dp))
                    Text(
                        // 两页空状态文案不同：默认页提示新建，完成页提示滚动完成才会出现在这里
                        stringResource(if (page == 0) R.string.empty_title else R.string.empty_completed_title),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        stringResource(if (page == 0) R.string.empty_hint else R.string.empty_completed_hint),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(
                        start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp
                    ),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(list, key = { it.id }) { script ->
                        // 完成页卡片显示完成时间而非编辑时间
                        val cardDate = dateFormat.format(
                            Date(if (page == 1) script.completedAt else script.updatedAt)
                        )
                        ScriptCard(
                            script = script,
                            dateText = cardDate,
                            showCompletionDate = page == 1,
                            speechRate = speechRate,
                            onClick = { onOpenScript(script.id) },
                            onDelete = {
                                scope.launch {
                                    viewModel.delete(script.id)
                                    val result = snackbarHostState.showSnackbar(
                                        message = context.getString(R.string.deleted_snackbar, script.title),
                                        actionLabel = context.getString(R.string.undo),
                                        duration = SnackbarDuration.Short
                                    )
                                    if (result == SnackbarResult.ActionPerformed) {
                                        viewModel.restore(script)
                                    }
                                }
                            },
                            onTeleprompt = { onTeleprompt(script) },
                            onMarkCompleted = { viewModel.markCompleted(script.id) },
                            onClearCompleted = { viewModel.clearCompleted(script.id) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun rememberDateFormatter(): SimpleDateFormat =
    androidx.compose.runtime.remember { SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()) }

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun ScriptCard(
    script: ScriptEntity,
    dateText: String,
    showCompletionDate: Boolean,
    speechRate: Int,
    onClick: () -> Unit,
    onDelete: () -> Unit,
    onTeleprompt: () -> Unit,
    onMarkCompleted: () -> Unit,
    onClearCompleted: () -> Unit
) {
    var showClearDialog by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    // 长按未完成稿件：弹窗确认手动标记已完成
    var showMarkDialog by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    if (showMarkDialog) {
        AlertDialog(
            onDismissRequest = { showMarkDialog = false },
            title = { Text(stringResource(R.string.dialog_mark_completed_title)) },
            text = { Text(stringResource(R.string.dialog_mark_completed_message)) },
            dismissButton = {
                TextButton(onClick = { showMarkDialog = false }) {
                    Text(stringResource(R.string.dialog_keep_action))
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    showMarkDialog = false
                    onMarkCompleted()
                }) {
                    Text(stringResource(R.string.dialog_mark_completed_confirm))
                }
            }
        )
    }
    if (showClearDialog) {
        AlertDialog(
            onDismissRequest = { showClearDialog = false },
            title = { Text(stringResource(R.string.dialog_completed_title)) },
            text = { Text(stringResource(R.string.dialog_completed_message)) },
            dismissButton = {
                TextButton(onClick = { showClearDialog = false }) {
                    Text(stringResource(R.string.dialog_keep_action))
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    showClearDialog = false
                    onClearCompleted()
                }) {
                    Text(
                        stringResource(R.string.dialog_clear_mark),
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        )
    }
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(
                onClick = onClick,
                // 长按条目：未完成 → 弹窗确认标记已完成；已完成 → 弹窗确认取消标记
                onLongClick = {
                    if (script.completedAt > 0) showClearDialog = true else showMarkDialog = true
                }
            ),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.Top
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    // 完整滚动过一遍的稿件：标题前显示绿色完成标记（点击可取消标记）
                    if (script.completedAt > 0) {
                        Icon(
                            Icons.Default.CheckCircle,
                            contentDescription = null,
                            tint = Color(0xFF4ADE80),
                            modifier = Modifier
                                .size(16.dp)
                                .clickable { showClearDialog = true }
                        )
                        Spacer(Modifier.width(6.dp))
                    }
                    Text(
                        text = script.title,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(
                        onClick = onDelete,
                        modifier = Modifier.size(36.dp)
                    ) {
                        Icon(
                            Icons.Outlined.Delete,
                            contentDescription = stringResource(R.string.delete),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
                if (script.content.isNotBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = script.content,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        lineHeight = 20.sp
                    )
                }
                Spacer(Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = stringResource(
                            R.string.card_meta,
                            // 完成页显示完成时间（前缀「完成于」），默认页显示编辑时间
                            if (showCompletionDate) stringResource(R.string.completed_date_prefix, dateText) else dateText,
                            script.content.count { !it.isWhitespace() },
                            estimateSpeechDuration(script.content, speechRate, LocalContext.current)
                        ),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f)
                    )
                    // 品牌黄在浅色背景上不可读，亮色主题换深琥珀（黄系），暗色主题保持品牌黄
                    val lightTheme = MaterialTheme.colorScheme.background.luminance() > 0.5f
                    val accent = if (lightTheme) BrandYellowDark else BrandYellow
                    Button(
                        onClick = onTeleprompt,
                        modifier = Modifier.height(30.dp),
                        shape = RoundedCornerShape(50),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Color.Transparent,
                            contentColor = accent
                        ),
                        border = BorderStroke(1.dp, accent),
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(
                            horizontal = 14.dp, vertical = 0.dp
                        )
                    ) {
                        Image(
                            painterResource(
                                if (lightTheme) R.drawable.ic_overlay_glyph_dark
                                else R.drawable.ic_overlay_glyph
                            ),
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            stringResource(R.string.teleprompt_action),
                            style = MaterialTheme.typography.labelLarge
                        )
                    }
                }
            }
        }
    }
}
