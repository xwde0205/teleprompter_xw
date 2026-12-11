package com.example.teleprompter_xw

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import com.example.teleprompter_xw.data.OverlayConfigRepository
import com.example.teleprompter_xw.overlay.TeleprompterOverlayService
import com.example.teleprompter_xw.ui.ScriptViewModel
import com.example.teleprompter_xw.ui.screens.ScriptEditorScreen
import com.example.teleprompter_xw.ui.screens.ScriptListScreen
import com.example.teleprompter_xw.ui.screens.SettingsScreen
import com.example.teleprompter_xw.ui.theme.Teleprompter_xwTheme

/** 简单页面导航状态 */
private sealed interface Screen {
    data object List : Screen
    data class Editor(val scriptId: Long?) : Screen
    data object Settings : Screen
}

class MainActivity : ComponentActivity() {

    companion object {
        const val EXTRA_OPEN_SETTINGS = "extra_open_settings"
        const val EXTRA_OPEN_SCRIPT = "extra_open_script"

        /** 上一次弹过导入提示的剪贴板文本：同一内容不反复弹 */
        private var lastClipboardPrompt: String? = null

        /** 剪贴板导入的最短文本长度（低于此值不当作口播稿） */
        private const val CLIPBOARD_MIN_LENGTH = 40
    }

    private val viewModel: ScriptViewModel by viewModels()

    /** 从后台返回时置 true：只有真正离开过 App（如去微信复制）才检查剪贴板 */
    private var wasStopped = true

    /** 检测到可导入的剪贴板文本（非空时显示导入弹层） */
    private var clipboardImportText by androidx.compose.runtime.mutableStateOf<String?>(null)

    override fun attachBaseContext(newBase: Context) {
        // 应用内语言设置（跟随系统/中文/English）
        super.attachBaseContext(com.example.teleprompter_xw.AppLanguage.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val openSettings = intent?.getBooleanExtra(EXTRA_OPEN_SETTINGS, false) == true
        val openScriptId = intent?.getLongExtra(EXTRA_OPEN_SCRIPT, -1L)?.takeIf { it > 0 }
        // 分享导入「导入并编辑」直达编辑页；其次设置页；否则主页
        val initialScreen = when {
            openScriptId != null -> Screen.Editor(openScriptId)
            openSettings -> Screen.Settings
            else -> Screen.List
        }
        setContent {
            Teleprompter_xwTheme {
                TeleprompterApp(
                    viewModel,
                    initialScreen,
                    clipboardText = clipboardImportText,
                    onClipboardDismiss = { clipboardImportText = null }
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // 本 App 在前台时隐藏悬浮提词窗
        if (TeleprompterOverlayService.isRunning) {
            ContextCompat.startForegroundService(
                this,
                Intent(this, TeleprompterOverlayService::class.java)
                    .putExtra(TeleprompterOverlayService.EXTRA_ACTION, TeleprompterOverlayService.ACTION_HIDE_OVERLAY)
            )
        }
        // 从后台（如微信复制）返回时检查剪贴板：
        // Android 10+ 只允许「有焦点」的 App 读剪贴板，onResume 时窗口还没拿到焦点会读到空，
        // 所以放在 onWindowFocusChanged(hasFocus=true) 里
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && wasStopped) {
            wasStopped = false
            checkClipboardForImport()
        }
    }

    override fun onPause() {
        super.onPause()
        // 切到相机等其他应用时恢复悬浮提词窗
        if (TeleprompterOverlayService.isRunning) {
            ContextCompat.startForegroundService(
                this,
                Intent(this, TeleprompterOverlayService::class.java)
                    .putExtra(TeleprompterOverlayService.EXTRA_ACTION, TeleprompterOverlayService.ACTION_SHOW_OVERLAY)
            )
        }
    }

    override fun onStop() {
        super.onStop()
        wasStopped = true
    }

    /** 剪贴板快捷导入：回到前台时读一次剪贴板，发现长文本（且没弹过）就弹导入层 */
    private fun checkClipboardForImport() {
        val cm = getSystemService(CLIPBOARD_SERVICE) as? android.content.ClipboardManager ?: return
        val clip = cm.primaryClip ?: return
        if (clip.itemCount == 0) return
        val text = clip.getItemAt(0).coerceToText(this)?.toString()?.trim() ?: return
        if (text.length < CLIPBOARD_MIN_LENGTH || text == lastClipboardPrompt) return
        lastClipboardPrompt = text
        clipboardImportText = text
    }
}

@Composable
private fun TeleprompterApp(
    viewModel: ScriptViewModel,
    initialScreen: Screen,
    clipboardText: String?,
    onClipboardDismiss: () -> Unit
) {
    var screen by remember { mutableStateOf(initialScreen) }
    val context = LocalContext.current
    val configRepository = remember { OverlayConfigRepository(context) }

    Box {
        when (val current = screen) {
            Screen.List -> ScriptListScreen(
                viewModel = viewModel,
                onNewScript = { screen = Screen.Editor(null) },
                onOpenScript = { id -> screen = Screen.Editor(id) },
                onTeleprompt = { script -> startTeleprompter(context, script) },
                onOpenSettings = { screen = Screen.Settings }
            )
            is Screen.Editor -> ScriptEditorScreen(
                scriptId = current.scriptId,
                viewModel = viewModel,
                onSaved = { screen = Screen.List },
                onBack = { screen = Screen.List }
            )
            Screen.Settings -> SettingsScreen(
                configRepository = configRepository,
                onBack = { screen = Screen.List }
            )
        }
        // 剪贴板快捷导入：复用分享导入弹层（微信里复制后切回 App 即弹）
        if (clipboardText != null) {
            val title = viewModel.previewImportTitle(null, clipboardText)
            ShareImportSheet(
                title = title,
                contentPreview = clipboardText.lines().take(8).joinToString("\n"),
                sheetTitleRes = R.string.clipboard_import_title,
                onImport = {
                    viewModel.importSharedText(clipboardText, null) { _, existed ->
                        Toast.makeText(
                            context,
                            if (existed) context.getString(R.string.share_import_duplicate_toast)
                            else context.getString(R.string.share_imported_toast, title),
                            Toast.LENGTH_SHORT
                        ).show()
                        onClipboardDismiss()
                    }
                },
                onImportAndEdit = {
                    viewModel.importSharedText(clipboardText, null) { id, _ ->
                        screen = Screen.Editor(id)
                        onClipboardDismiss()
                    }
                },
                onCancel = onClipboardDismiss
            )
        }
    }
}

/** 检查悬浮窗权限后启动提词服务 */
private fun startTeleprompter(context: Context, script: com.example.teleprompter_xw.data.ScriptEntity) {
    if (!Settings.canDrawOverlays(context)) {
        Toast.makeText(context, context.getString(R.string.overlay_permission_needed), Toast.LENGTH_LONG).show()
        context.startActivity(
            Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:${context.packageName}")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
        return
    }
    val intent = Intent(context, TeleprompterOverlayService::class.java)
        .putExtra(TeleprompterOverlayService.EXTRA_TITLE, script.title)
        .putExtra(TeleprompterOverlayService.EXTRA_CONTENT, script.content)
        .putExtra(TeleprompterOverlayService.EXTRA_ID, script.id)
    ContextCompat.startForegroundService(context, intent)
}
