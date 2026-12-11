package com.example.teleprompter_xw.overlay

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.util.Log
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.hardware.camera2.CameraManager
import android.hardware.display.DisplayManager
import android.media.AudioManager
import android.media.AudioRecordingConfiguration
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.view.Display
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.Surface
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.core.app.NotificationCompat
import android.content.res.Configuration
import android.graphics.PorterDuff
import com.example.teleprompter_xw.data.AppDatabase
import com.example.teleprompter_xw.data.OverlayConfig
import com.example.teleprompter_xw.data.OverlayConfigRepository
import com.example.teleprompter_xw.data.ScriptEntity
import com.example.teleprompter_xw.R
import com.example.teleprompter_xw.ui.OverlayPalette
import com.example.teleprompter_xw.ui.OverlaySettingsContentView
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 悬浮提词窗服务。
 *
 * 交互流程：进入悬浮窗 → 正中大「开始」按钮 → 单击后 3-2-1 倒计时 → 自动滚动（隐藏顶栏/工具栏）
 * → 单击文本区暂停并呼出（▶/设置/切换文稿/旋转）→ ▶ 继续滚动。
 * 顶栏标题栏与底栏工具栏均可按住拖动移窗。
 * 本 App 在前台时悬浮窗自动隐藏，切到相机等其他应用时自动恢复。
 */
class TeleprompterOverlayService : Service() {

    companion object {
        private const val TAG = "OvService"
        const val EXTRA_TITLE = "extra_title"
        const val EXTRA_ID = "extra_id"
        const val EXTRA_CONTENT = "extra_content"
        const val EXTRA_ACTION = "extra_action"
        const val ACTION_HIDE_OVERLAY = "action_hide_overlay"
        const val ACTION_SHOW_OVERLAY = "action_show_overlay"

        /** 服务是否在运行（供 Activity 判断是否需要发送显隐指令） */
        @Volatile
        var isRunning = false
            private set

        private const val CHANNEL_ID = "teleprompter_overlay"
        private const val NOTIFICATION_ID = 1001
        // 14dp：给点按容错空间，避免手指轻微漂移被误判为拖窗而吞掉按钮点击
        private const val TOUCH_SLOP_DP = 14f
    }

    private lateinit var windowManager: WindowManager
    private var overlayView: FrameLayout? = null
    /** 实际做视觉旋转的内层容器：窗口根不旋转，触摸分发才能按旋转变换正确命中 */
    private var rotateBox: FrameLayout? = null
    private var overlayParams: WindowManager.LayoutParams? = null
    private lateinit var teleprompterView: TeleprompterView
    private var startButton: View? = null
    private var countdownText: TextView? = null
    private var controlBar: LinearLayout? = null
    /** 顶栏（标题 + 回到开头 + 关闭），显隐与底栏工具栏联动 */
    private var titleBar: LinearLayout? = null
    private var titleText: TextView? = null
    /** 提词内容列（[顶栏, 提词文本, 底栏]），深浅色切换重建两根栏时用 */
    private var contentColumnRef: LinearLayout? = null
    /** 当前稿件标题（顶栏显示；切换文稿时同步更新） */
    private var currentTitle: String = ""
    /** 独立设置悬浮窗（点"设置"按钮开/关，不再局限于提词窗内部） */
    private var settingsWindowView: View? = null
    private var settingsContentView: OverlaySettingsContentView? = null
    private var settingsWindowParams: WindowManager.LayoutParams? = null
    private var settingsOpen = false
    /** 用户已用顶栏手动拖过设置窗位置：true 后不再自动贴回提词窗旁边 */
    private var settingsPanelUserMoved = false
    /** 条目列表悬浮窗（快速切换文稿） */
    private var scriptListWindowView: View? = null
    private var scriptListOpen = false
    private var currentScriptId = -1L
    private var countdownJob: Job? = null

    /** 断点续播：本次会话记住的进度（0–1），「继续上次位置」胶囊点击时跳转 */
    private var savedProgress = 0f
    /** 上次已写库的进度（避免定时器重复写相同值） */
    private var lastSavedProgress = -1f
    /** 进度写库定时器（滚动中每 2 秒存一次，断点续播用） */
    private var progressTickerJob: Job? = null
    /** 顶栏时长显示定时器（每秒刷新已滚/剩余估算） */
    private var statusTickerJob: Job? = null
    /** 顶栏滚动状态文字（已滚 x:xx · 剩 x:xx） */
    private var statusText: TextView? = null
    /** 「继续上次位置」胶囊按钮（有历史进度时显示在大开始按钮上方） */
    private var resumeChip: TextView? = null

    /** 整窗旋转角度 0/90/180/270（含工具栏一起旋转） */
    private var overlayRotation = 0f
    /** 竖向窗口尺寸（0°/180° 用）：null = 未拖拽过，用默认比例 */
    private var portraitSize: Pair<Int, Int>? = null
    /** 横向窗口尺寸（90°/270° 用）：null = 未拖拽过，用默认比例；旋转时在两套记忆尺寸间切换 */
    private var landscapeSize: Pair<Int, Int>? = null
    // 旋转方向菜单（替代原来的循环点击）
    private var rotationMenuOpen = false
    private var rotationMenuWindowView: View? = null
    // 旋转按钮引用：跟随系统时换「自动」图标
    private var rotateBtnRef: ImageView? = null
    /** 跟随系统状态：屏幕方向变化时悬浮窗自动转正并居中 */
    private var followSystem = false
    /** 最近一次屏幕方向（用于跟随系统相机/桌面横竖屏） */
    private var lastDisplayRotation = 0f

    /** 最小化贴边悬浮球控制器 */
    private lateinit var bubbleController: FloatingBubbleController
    /** 蓝牙遥控 / 音量键 / 媒体键控制器 */
    private lateinit var remoteController: OverlayRemoteController
    private var configLoaded = false

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val configRepo by lazy { OverlayConfigRepository(this) }
    private val scriptDao by lazy { AppDatabase.get(this).scriptDao() }
    private var latestConfig: OverlayConfig = OverlayConfig()
    /** 配置防抖保存：拖动过程只累计内存值，停止 300ms 后才写 DataStore，避免每个刻度全量写盘 */
    private var pendingConfig: OverlayConfig? = null
    private var configSaveJob: Job? = null

    /**
     * 防抖写配置：transform 基于「累计中的待存值」或最新配置计算新配置（连续拖动不丢字段），
     * 300ms 内无新改动才真正落盘。所有配置写入统一走这里，避免直接 save 用旧快照覆盖别的字段。
     */
    private fun saveConfigDebounced(transform: (OverlayConfig) -> OverlayConfig) {
        pendingConfig = transform(pendingConfig ?: latestConfig)
        configSaveJob?.cancel()
        configSaveJob = serviceScope.launch {
            delay(300)
            pendingConfig?.let { configRepo.save(it) }
            pendingConfig = null
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        bubbleController = FloatingBubbleController(this, windowManager) { restoreFromBubble() }
        remoteController = OverlayRemoteController(
            context = this,
            onTogglePlayback = { toggleOverlayPlayback() },
            onAdjustSpeed = { delta ->
                val next = (latestConfig.defaultSpeed + delta).coerceIn(0f, 200f)
                teleprompterView.setSpeed(next)
                saveConfigDebounced { it.copy(defaultSpeed = next) }
            },
            onResetToStart = { resetOverlayToStart() }
        )
        // 无障碍音量键监听：音量+ 开始/暂停，音量− 回到开头（与 MediaSession 音量路径同一映射）
        RemoteKeyAccessibilityService.onVolumeKey = { keyCode ->
            if (keyCode == KeyEvent.KEYCODE_VOLUME_UP) {
                toggleOverlayPlayback()
            } else {
                resetOverlayToStart()
            }
        }
        // 相机录像同步兜底：检测到系统相机开始/结束录像时联动提词器
        registerCameraRecordingWatchers()
        createNotificationChannel()
        startForegroundWithType()
        // 监听配置变化，实时应用到悬浮窗
        serviceScope.launch {
            configRepo.configFlow.collect { config ->
                latestConfig = config
                configLoaded = true
                rotateBox?.let { applyConfig(it, config) }
                settingsContentView?.bind(config)
            }
        }
        // 跟随系统屏幕方向（在系统相机等应用里横竖屏切换时，悬浮窗自动转正并重排）
        lastDisplayRotation = defaultDisplayRotation().toFloat()
        val dm = getSystemService(DISPLAY_SERVICE) as DisplayManager
        dm.registerDisplayListener(displayListener, Handler(Looper.getMainLooper()))
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.getStringExtra(EXTRA_ACTION)) {
            ACTION_HIDE_OVERLAY -> {
                closeSettingsPanel()
                closeScriptListPanel()
                closeRotationMenu()
                bubbleController.remove()
                overlayView?.visibility = View.GONE
            }
            ACTION_SHOW_OVERLAY -> {
                bubbleController.remove()
                overlayView?.visibility = View.VISIBLE
            }
            else -> {
                val content = intent?.getStringExtra(EXTRA_CONTENT).orEmpty()
                if (content.isBlank()) {
                    stopSelf()
                    return START_NOT_STICKY
                }
                currentScriptId = intent?.getLongExtra(EXTRA_ID, -1L) ?: -1L
                currentTitle = intent?.getStringExtra(EXTRA_TITLE).orEmpty()
                if (overlayView == null) {
                    if (configLoaded) {
                        setupOverlay(content)
                    } else {
                        serviceScope.launch {
                            latestConfig = configRepo.configFlow.first()
                            configLoaded = true
                            if (overlayView == null) setupOverlay(content)
                        }
                    }
                } else {
                    bubbleController.remove()
                    teleprompterView.setText(content)
                    teleprompterView.setSpeed(latestConfig.defaultSpeed)
                    // App 在前台时 onResume 会把悬浮窗设为 GONE，重开提词必须恢复显示
                    overlayView?.visibility = View.VISIBLE
                    resetToStartState()
                    lastSavedProgress = -1f
                    loadSavedProgress()
                }
            }
        }
        return START_NOT_STICKY
    }

    private fun startForegroundWithType() {
        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(
                NOTIFICATION_ID, notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    // ---------- 悬浮窗构建 ----------

    private fun setupOverlay(content: String) {
        val metrics = resources.displayMetrics
        val density = metrics.density
        val minW = (metrics.widthPixels * 0.45f).toInt()
        val minH = (metrics.heightPixels * 0.25f).toInt()
        val windowWidth = if (latestConfig.portraitWidth > 0) {
            latestConfig.portraitWidth.coerceIn(minW, metrics.widthPixels)
        } else {
            (metrics.widthPixels * 0.88f).toInt()
        }
        val windowHeight = if (latestConfig.portraitHeight > 0) {
            latestConfig.portraitHeight.coerceIn(minH, metrics.heightPixels)
        } else {
            (metrics.heightPixels * 0.42f).toInt()
        }
        if (latestConfig.portraitWidth > 0 && latestConfig.portraitHeight > 0) {
            portraitSize = windowWidth to windowHeight
        }
        if (latestConfig.landscapeWidth > 0 && latestConfig.landscapeHeight > 0) {
            landscapeSize = latestConfig.landscapeWidth.coerceIn(minW, metrics.widthPixels) to
                latestConfig.landscapeHeight.coerceIn(minH, metrics.heightPixels)
        }

        val container = FrameLayout(this).apply {
            background = GradientDrawable().apply {
                cornerRadius = 20f * density
                setColor(Color.argb((latestConfig.backgroundOpacity * 255).toInt(), 0, 0, 0))
                setStroke((1 * density).toInt().coerceAtLeast(1), 0x24FFFFFF)
            }
            setPadding(12, 12, 12, 12)
        }

        // 提词文本层（占据工具栏以外的全部空间，与工具栏彻底分层）
        val contentColumn = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
            )
        }
        contentColumnRef = contentColumn
        teleprompterView = TeleprompterView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
            )
            onFinished = {
                remoteController.setPlaying(false)
                clearProgress()
                showControlBar(true)
                startButton?.visibility = View.VISIBLE
            }
            // 从头到尾完整滚动一遍：给该稿件打上完成标记（首页标题前显示绿色 ✓）
            onScrollCompleted = {
                val id = currentScriptId
                if (id > 0) {
                    serviceScope.launch {
                        com.example.teleprompter_xw.data.AppDatabase.get(this@TeleprompterOverlayService)
                            .scriptDao().markCompleted(id, System.currentTimeMillis())
                    }
                }
            }
        }
        contentColumn.addView(teleprompterView)
        container.addView(contentColumn)

        // 3-2-1 倒计时层
        countdownText = TextView(this).apply {
            text = "3"
            setTextColor(0xFFFFD400.toInt())
            textSize = 96f
            typeface = Typeface.DEFAULT_BOLD
            setShadowLayer(12f, 0f, 6f, Color.BLACK)
            visibility = View.GONE
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER
            )
        }
        container.addView(countdownText)

        // 正中大开始按钮：黄色圆环 + 圆环内黄色三角（播放样式）
        startButton = FrameLayout(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.TRANSPARENT)
                setStroke((6 * density).toInt(), 0xFFFFD400.toInt())
            }
            val triangle = TriangleView(this@TeleprompterOverlayService, 0xFFFFD400.toInt())
            addView(
                triangle,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT,
                    Gravity.CENTER
                ).apply {
                    val inset = (28 * density).toInt()
                    setMargins(inset, inset, inset, inset)
                }
            )
            layoutParams = FrameLayout.LayoutParams(
                (140 * density).toInt(), (140 * density).toInt(),
                Gravity.CENTER
            )
            setOnClickListener { startCountdown() }
        }
        container.addView(startButton)

        // 「继续上次位置」胶囊：有历史进度（1%–99%）时显示在大开始按钮上方，
        // 单击跳到上次滚动位置再走倒计时；正常滚完或「回到开头」会清掉进度
        resumeChip = TextView(this).apply {
            setTextColor(0xFFFFD400.toInt())
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                cornerRadius = 20f * density
                setColor(0xD9141414.toInt())
                setStroke((1 * density).toInt(), 0xFFFFD400.toInt())
            }
            setPadding((18 * density).toInt(), (9 * density).toInt(), (18 * density).toInt(), (9 * density).toInt())
            visibility = View.GONE
            translationY = -(112 * density)
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER
            )
            setOnClickListener { resumeFromSaved() }
        }
        container.addView(resumeChip)

        // 滚动状态文字（已滚 / 剩余时长估算）：显示在大开始按钮正下方，与开始按钮同显隐
        statusText = TextView(this).apply {
            setTextColor(0xFFFFD400.toInt())
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setShadowLayer(6f, 0f, 3f, Color.BLACK)
            visibility = View.GONE
            translationY = 112 * density
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER
            )
        }
        container.addView(statusText)

        // 工具栏（独立条块，位于内容区下方，不再覆盖文字）
        controlBar = buildControlBar(density).also {
            it.layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = (6 * density).toInt()
                gravity = Gravity.CENTER_HORIZONTAL
            }
            contentColumn.addView(it)
        }

        // 顶栏（标题 + 回到开头 + 关闭）：与底栏工具栏同款显隐——滚动时隐藏，暂停/结束时呼出
        titleBar = buildTitleBar(density).also {
            it.layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (6 * density).toInt() }
            // 插到最上面：布局顺序 = [顶栏, 提词文本, 底栏]
            contentColumn.addView(it, 0)
        }

        // 设置面板改为独立悬浮窗，点"设置"按钮时按需创建，不再塞进提词窗内部
        // （原 settingsPanel 浮层已移除，见 openSettingsPanel/closeSettingsPanel）

        // 内容区：单击 = 暂停呼出工具栏；拖拽 = 改变文字滚动位置（手指上滑前进、下滑回退）；
        // 按住右侧拖拽手柄 = 上下拖动读行横线本身（调整读行标记位置，不滚动内容）；
        // 整窗旋转后拖拽轴向跟随旋转方向
        val gestureSlop = TOUCH_SLOP_DP * density
        var downRawX = 0f
        var downRawY = 0f
        var lastRawX = 0f
        var lastRawY = 0f
        var moved = false
        var scrubbing = false
        /** 按住了右侧拖拽手柄：此次手势用于拖动读行横线，而非滚动内容 */
        var markerDragging = false
        /** 本次手势开始时的读行标记位置（拖动过程中本地累计，避免依赖异步回流的配置） */
        var markerFractionOnDown = 0f
        container.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downRawX = event.rawX
                    downRawY = event.rawY
                    lastRawX = downRawX
                    lastRawY = downRawY
                    moved = false
                    scrubbing = false
                    markerDragging = false
                    // 抓住右侧拖拽手柄：跳过 slop 直接进入"拖横线"模式，松手也不算单击
                    if (teleprompterView.isOnDragHandle(event.x, event.y)) {
                        markerDragging = true
                        moved = true
                        markerFractionOnDown = latestConfig.markerFraction
                    }
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    if (markerDragging) {
                        // 手柄跟随手指：把触点 y 映射为读行标记位置（容器本地坐标，旋转后依旧成立）
                        val h = teleprompterView.height
                        if (h > 0) {
                            val frac = (event.y / h).coerceIn(0.05f, 0.8f)
                            if (frac != markerFractionOnDown) {
                                markerFractionOnDown = frac
                                teleprompterView.applyConfig(
                                    latestConfig.fontSizeSp, latestConfig.lineSpacingFactor, frac)
                                // 防抖落盘：拖动中即时生效（applyConfig），停止 300ms 后才写 DataStore
                                saveConfigDebounced { it.copy(markerFraction = frac) }
                            }
                        }
                    } else {
                        if (!scrubbing && (Math.abs(event.rawX - downRawX) > gestureSlop ||
                                    Math.abs(event.rawY - downRawY) > gestureSlop)) {
                            scrubbing = true
                            moved = true
                        }
                        if (scrubbing) {
                            // 用户手动拖动即自行选择位置，收起「继续上次位置」提示
                            if (resumeChip?.visibility == View.VISIBLE) {
                                resumeChip?.visibility = View.GONE
                            }
                            val delta = when (overlayRotation) {
                                90f -> event.rawX - lastRawX
                                180f -> event.rawY - lastRawY
                                270f -> lastRawX - event.rawX
                                else -> lastRawY - event.rawY
                            }
                            teleprompterView.scrubBy(delta)
                        }
                    }
                    lastRawX = event.rawX
                    lastRawY = event.rawY
                    true
                }
                MotionEvent.ACTION_UP -> {
                    markerDragging = false
                    if (!moved) onContentTap()
                    true
                }
                MotionEvent.ACTION_CANCEL -> {
                    markerDragging = false
                    scrubbing = false
                    moved = false
                    true
                }
                else -> false
            }
        }

        // 仅顶栏标题栏接拖拽移窗（底栏只放按钮，按住不移动窗口）
        wireBarDrag()

        val params = WindowManager.LayoutParams(
            windowWidth,
            windowHeight,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = if (latestConfig.windowX != Int.MIN_VALUE) {
                latestConfig.windowX.coerceIn(0, (metrics.widthPixels - windowWidth).coerceAtLeast(0))
            } else {
                ((metrics.widthPixels - windowWidth) / 2f).toInt()
            }
            y = if (latestConfig.windowY != Int.MIN_VALUE) {
                latestConfig.windowY.coerceIn(0, (metrics.heightPixels - windowHeight).coerceAtLeast(0))
            } else {
                (metrics.heightPixels * 0.16f).toInt()
            }
        }

        // 窗口根保持不旋转，旋转只作用在内层 rotateBox 上：
        // 根 View 若带 rotation，触摸事件仍按未旋转布局坐标分发，90°/270° 时按钮会点不准/点不到
        val windowRoot = FrameLayout(this)
        // rotateBox 用显式尺寸 + 居中（不用 MATCH_PARENT）：
        // 旋转 90/270 时窗口宽高会交换，若容器跟随窗口尺寸重排版，旋转后的视觉足迹会超出窗口被边缘裁切；
        // 显式尺寸配合 syncRotateBoxSize()（90/270 时用交换尺寸）保证旋转后正好填满窗口，内容不被裁切
        windowRoot.addView(
            container,
            FrameLayout.LayoutParams(
                windowWidth, windowHeight, Gravity.CENTER
            )
        )
        rotateBox = container
        overlayView = windowRoot
        overlayParams = params
        windowManager.addView(windowRoot, params)
        isRunning = true

        teleprompterView.setText(content)
        teleprompterView.setSpeed(latestConfig.defaultSpeed)
        applyConfig(container, latestConfig)
        // 初始为待开始状态：文本就位、大按钮 + 工具栏可见，不自动滚动
        // 启动进度写库与顶栏时长定时器，并读取该稿件的上次滚动位置（断点续播）
        startTickers()
        lastSavedProgress = -1f
        loadSavedProgress()
    }

    /** 回到"未开始"状态：文本复位、显示大开始按钮和工具栏 */
    private fun resetToStartState() {
        countdownJob?.cancel()
        countdownText?.visibility = View.GONE
        startButton?.visibility = View.VISIBLE
        showControlBar(true)
    }

    // ---------- 断点续播与顶栏滚动状态 ----------

    /** 从数据库读取当前稿件的上次滚动位置，1%–99% 时显示「继续上次位置」胶囊 */
    private fun loadSavedProgress() {
        val id = currentScriptId
        if (id <= 0) {
            hideResumeChip()
            return
        }
        serviceScope.launch {
            val saved = withContext(Dispatchers.IO) { scriptDao.getById(id)?.lastProgress ?: 0f }
            lastSavedProgress = saved
            showResumeChip(saved)
            updateStatusBar()
        }
    }

    private fun showResumeChip(progress: Float) {
        if (overlayView == null || progress < 0.01f || progress > 0.99f) {
            hideResumeChip()
            return
        }
        savedProgress = progress
        resumeChip?.apply {
            text = getString(R.string.resume_last_position, (progress * 100).roundToInt())
            visibility = View.VISIBLE
        }
    }

    private fun hideResumeChip() {
        savedProgress = 0f
        resumeChip?.visibility = View.GONE
    }

    /** 点击「继续上次位置」：跳到上次滚动位置，再走倒计时开始滚动 */
    private fun resumeFromSaved() {
        val target = savedProgress
        hideResumeChip()
        if (target > 0f) teleprompterView.seekToFraction(target)
        startCountdown()
    }

    /** 回到开头 / 滚完一遍：清除断点进度（写库归 0 + 收起提示胶囊） */
    private fun clearProgress() {
        hideResumeChip()
        val id = currentScriptId
        if (id > 0) {
            lastSavedProgress = 0f
            serviceScope.launch { withContext(Dispatchers.IO) { scriptDao.updateProgress(id, 0f) } }
        }
    }

    /** 立即把当前进度写库（切换稿件 / 最小化前调用，避免丢最近两秒的进度） */
    private fun saveProgressNow() {
        val id = currentScriptId
        if (id <= 0 || teleprompterView.isFinished || resumeChip?.visibility == View.VISIBLE) return
        val fraction = teleprompterView.progressFraction()
        if (Math.abs(fraction - lastSavedProgress) < 0.001f) return
        lastSavedProgress = fraction
        serviceScope.launch { withContext(Dispatchers.IO) { scriptDao.updateProgress(id, fraction) } }
    }

    /** 启动两个定时器：每 2 秒写滚动进度（断点续播）；每秒刷新顶栏时长显示 */
    private fun startTickers() {
        progressTickerJob?.cancel()
        statusTickerJob?.cancel()
        progressTickerJob = serviceScope.launch {
            while (true) {
                delay(2000)
                saveProgressIfNeeded()
            }
        }
        statusTickerJob = serviceScope.launch {
            while (true) {
                delay(1000)
                updateStatusBar()
            }
        }
    }

    private fun saveProgressIfNeeded() {
        val id = currentScriptId
        if (id <= 0 || resumeChip?.visibility == View.VISIBLE) return
        val fraction = if (teleprompterView.isFinished) 0f else teleprompterView.progressFraction()
        if (Math.abs(fraction - lastSavedProgress) < 0.001f) return
        lastSavedProgress = fraction
        serviceScope.launch { withContext(Dispatchers.IO) { scriptDao.updateProgress(id, fraction) } }
    }

    /** 顶栏滚动状态：按口播语速估算「已滚 / 剩余」时长，显示在开始按钮下方（与开始按钮同显隐） */
    private fun updateStatusBar() {
        val st = statusText ?: return
        val sb = startButton
        if (overlayView == null || sb == null || sb.visibility != View.VISIBLE) {
            st.visibility = View.GONE
            return
        }
        val chars = teleprompterView.currentText().count { !it.isWhitespace() }
        val totalSec = if (chars > 0) {
            Math.round(chars * 60.0 / latestConfig.speechRate.coerceAtLeast(1f))
        } else 0L
        if (totalSec <= 0) {
            st.visibility = View.GONE
            return
        }
        val fraction = teleprompterView.progressFraction().coerceIn(0f, 1f)
        val elapsed = (totalSec * fraction).toInt()
        st.text = getString(
            R.string.title_bar_progress,
            formatClock(elapsed),
            formatClock((totalSec - elapsed).coerceAtLeast(0).toInt())
        )
        st.visibility = View.VISIBLE
    }

    private fun formatClock(sec: Int): String =
        String.format(java.util.Locale.US, "%d:%02d", sec / 60, sec % 60)

    private fun startCountdown() {
        startButton?.visibility = View.GONE
        showControlBar(false)
        resumeChip?.visibility = View.GONE
        val seconds = latestConfig.startCountdownSec.roundToInt()
        if (seconds <= 0) {
            // 0 秒：不倒计时，直接开始滚动
            teleprompterView.play()
            remoteController.setPlaying(true)
            return
        }
        countdownJob = serviceScope.launch {
            countdownText?.visibility = View.VISIBLE
            for (n in seconds downTo 1) {
                countdownText?.text = "$n"
                delay(1000)
            }
            countdownText?.visibility = View.GONE
            teleprompterView.play()
            remoteController.setPlaying(true)
        }
    }

    /** 单击文本区：滚动中 → 暂停并呼出工具栏和大开始按钮 */
    private fun onContentTap() {
        if (teleprompterView.isRunning) {
            teleprompterView.pause()
            remoteController.setPlaying(false)
            showControlBar(true)
            startButton?.visibility = View.VISIBLE
        }
    }

    private fun showControlBar(show: Boolean) {
        controlBar?.visibility = if (show) View.VISIBLE else View.GONE
        // 顶栏（标题/回到开头/关闭）与底栏同款显隐：滚动时一起隐藏
        titleBar?.visibility = if (show) View.VISIBLE else View.GONE
        // 开始按钮下方的滚动状态文字与开始按钮同显隐：呼出工具栏时立即刷新
        if (show) updateStatusBar() else statusText?.visibility = View.GONE
    }

    /** 仅顶栏接拖拽移窗：按住标题栏任意位置（含按钮）拖动改变悬浮窗位置 */
    private fun wireBarDrag() {
        (titleBar as? DragLinearLayout)?.apply {
            paramsProvider = { overlayParams }
            onMove = { x, y ->
                overlayParams?.let { p ->
                    // 限定在屏内：参数一旦超界会被 WMS 静默 clamp，与真实几何脱节
                    val m = resources.displayMetrics
                    p.x = x.coerceIn(0, (m.widthPixels - p.width).coerceAtLeast(0))
                    p.y = y.coerceIn(0, (m.heightPixels - p.height).coerceAtLeast(0))
                    // 必须更新窗口视图（windowRoot），container 只是内层旋转容器
                    overlayView?.let { wv -> windowManager.updateViewLayout(wv, p) }
                    val savedX = p.x
                    val savedY = p.y
                    saveConfigDebounced { it.copy(windowX = savedX, windowY = savedY) }
                }
            }
        }
    }

    /** 系统深浅色切换：面板配色在构建时已固化，直接关掉（下次打开用新配色），两根栏重建换肤 */
    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        Log.d(TAG, "onConfigurationChanged uiMode=0x${newConfig.uiMode.toString(16)} overlay=${overlayView != null}")
        if (overlayView == null) return
        // 回调时 service 的 resources.configuration 可能还没更新（实测滞后一拍），
        // 以系统传入的 newConfig 为准，重建才不会用旧主题
        pendingUiConfig = Configuration(newConfig)
        closeSettingsPanel()
        closeScriptListPanel()
        closeRotationMenu()
        rebuildBars()
    }

    /** 深浅色切换后重建顶栏/底栏（图标染色、背景、文字颜色都按新主题取） */
    private fun rebuildBars() {
        val column = contentColumnRef ?: return
        val density = resources.displayMetrics.density
        val oldTitle = titleBar
        val oldControl = controlBar
        titleBar = buildTitleBar(density).also {
            it.layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (6 * density).toInt() }
            column.addView(it, 0)
        }
        controlBar = buildControlBar(density).also {
            it.layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = (6 * density).toInt()
                gravity = Gravity.CENTER_HORIZONTAL
            }
            column.addView(it)
        }
        // 新栏就位后再移除旧栏，最终顺序仍是 [顶栏, 提词文本, 底栏]
        oldTitle?.let { column.removeView(it) }
        oldControl?.let { column.removeView(it) }
        wireBarDrag()
    }

    // ---------- 悬浮窗 UI 调色板（跟随系统亮/暗主题；提词内容区恒为黑底，不算在内） ----------

    /** 最近一次系统下发的配置（onConfigurationChanged 时 resources 可能滞后，以此为准） */
    private var pendingUiConfig: Configuration? = null

    /** 当前系统是否亮色主题 */
    private val isLightUi: Boolean
        get() {
            val cfg = pendingUiConfig ?: resources.configuration
            return (cfg.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                Configuration.UI_MODE_NIGHT_NO
        }

    private val palette: OverlayPalette get() = OverlayPalette(isLightUi)
    private val uiAccent: Int get() = palette.accent
    private val uiTextPrimary: Int get() = palette.textPrimary
    private val uiTextSecondary: Int get() = palette.textSecondary
    private val uiToolbarBg: Int get() = palette.toolbarBg
    private val uiPanelStroke: Int get() = palette.panelStroke
    private val uiIconBtnBg: Int get() = palette.iconBtnBg
    private val uiIconBtnPressed: Int get() = palette.iconBtnPressed

    /** 图标按钮背景：圆角胶囊质感，带按下态变色和细描边，点按有可见反馈 */
    private fun iconButtonBackground(density: Float, baseColor: Int = uiIconBtnBg): StateListDrawable {
        fun shape(color: Int) = GradientDrawable().apply {
            cornerRadius = 14f * density
            setColor(color)
            setStroke(
                (1 * density).toInt().coerceAtLeast(1),
                uiPanelStroke
            )
        }
        return StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_pressed), shape(uiIconBtnPressed))
            addState(intArrayOf(), shape(baseColor))
        }
    }

    private fun buildControlBar(density: Float): LinearLayout {
        // 图标按钮：统一 24dp 矢量图标（Material 填充风格）居中在等宽按钮里
        fun button(iconRes: Int, desc: String, onClick: () -> Unit): View {
            return ImageView(this).apply {
                setImageResource(iconRes)
                // 图标矢量本身是品牌黄，亮色主题染成深琥珀保证可读
                setColorFilter(uiAccent, PorterDuff.Mode.SRC_IN)
                scaleType = ImageView.ScaleType.FIT_CENTER
                setPadding((9 * density).toInt(), (9 * density).toInt(),
                    (9 * density).toInt(), (9 * density).toInt())
                background = iconButtonBackground(density)
                contentDescription = desc
                setOnClickListener { onClick() }
                layoutParams = LinearLayout.LayoutParams(
                    0, (42 * density).toInt(), 1f
                ).apply { setMargins((3 * density).toInt(), 0, (3 * density).toInt(), 0) }
            }
        }

        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding((10 * density).toInt(), (8 * density).toInt(),
                (10 * density).toInt(), (8 * density).toInt())
            // 工具栏整体不透明背景（暗=深色/亮=白色）+ 圆角 + 细描边，和内容区拉开层次
            background = GradientDrawable().apply {
                cornerRadius = 18f * density
                setColor(uiToolbarBg)
                setStroke((1 * density).toInt().coerceAtLeast(1), uiPanelStroke)
            }
            addView(button(R.drawable.ic_ov_settings, getString(R.string.settings)) { toggleSettingsPanel() })
            addView(button(R.drawable.ic_ov_list, getString(R.string.switch_script)) { toggleScriptListPanel() })
            // 旋转按钮：单击弹出方向菜单（0/90/180/270/跟随系统）；跟随系统时图标换成「自动」
            val rotateBtn = button(R.drawable.ic_ov_rotate, getString(R.string.rotate)) { toggleRotationMenu() } as ImageView
            rotateBtnRef = rotateBtn
            syncRotateIcon()
            addView(rotateBtn)
            // 关闭按钮已移到顶栏最右侧（见 buildTitleBar）
            addView(buildResizeHandle(density))
        }
    }

    /** 顶栏标题栏：左侧稿件标题，右侧「回到开头」+「关闭」，样式与底栏工具栏一致；支持按住拖动移窗 */
    private fun buildTitleBar(density: Float): LinearLayout {
        fun button(iconRes: Int, desc: String, onClick: () -> Unit): View {
            return ImageView(this).apply {
                setImageResource(iconRes)
                setColorFilter(uiAccent, PorterDuff.Mode.SRC_IN)
                scaleType = ImageView.ScaleType.FIT_CENTER
                setPadding((9 * density).toInt(), (9 * density).toInt(),
                    (9 * density).toInt(), (9 * density).toInt())
                background = iconButtonBackground(density)
                contentDescription = desc
                setOnClickListener { onClick() }
                layoutParams = LinearLayout.LayoutParams(
                    (42 * density).toInt(), (42 * density).toInt()
                ).apply { setMargins((3 * density).toInt(), 0, (3 * density).toInt(), 0) }
            }
        }

        return DragLinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding((10 * density).toInt(), (8 * density).toInt(),
                (10 * density).toInt(), (8 * density).toInt())
            background = GradientDrawable().apply {
                cornerRadius = 18f * density
                setColor(uiToolbarBg)
                setStroke((1 * density).toInt().coerceAtLeast(1), uiPanelStroke)
            }
            // 左侧：当前稿件标题（无标题时显示「无标题」）
            titleText = TextView(this@TeleprompterOverlayService).apply {
                text = currentTitle.ifBlank { getString(R.string.untitled) }
                setTextColor(uiTextPrimary)
                textSize = 14f
                typeface = Typeface.DEFAULT_BOLD
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
            }
            addView(titleText, LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f
            ).apply { setMargins((6 * density).toInt(), 0, (6 * density).toInt(), 0) })
            // 右侧：最小化为贴边悬浮球
            addView(button(R.drawable.ic_ov_minimize, getString(R.string.minimize_overlay)) {
                minimizeToBubble()
            })
            // 回到开头（进度归零回到起点，同时清除断点续播进度）
            addView(button(R.drawable.ic_ov_restart, getString(R.string.back_to_start)) {
                teleprompterView.resetToStart()
                clearProgress()
                startButton?.visibility = View.VISIBLE
            })
            // 最右：关闭悬浮窗
            addView(button(R.drawable.ic_ov_close, getString(R.string.close)) { stopSelf() })
        }
    }

    /**
     * 最右侧缩放手柄：锚定对角缩放——手柄所在的视觉角是「活动角」，其对角固定不动，
     * 拖手柄 = 移动这个角的位置，宽高 = 活动角与固定角的距离。
     * 任意旋转角度下手柄的视觉角不同（0°右下 / 90°左下 / 180°左上 / 270°右上），
     * 固定角始终取其对角，拖哪个角、哪个角跟着手指走。
     */
    private fun buildResizeHandle(density: Float): View {
        val controller = OverlayResizeController(
            context = this,
            windowManager = windowManager,
            overlayViewProvider = { overlayView },
            rotateBoxProvider = { rotateBox },
            overlayParamsProvider = { overlayParams },
            rotationProvider = { overlayRotation },
            syncRotateBoxSize = { syncRotateBoxSize() },
            onResizeFinished = { w, h ->
                // 记住当前方向拖拽后的尺寸：旋转切换方向时会恢复这套记忆值并持久化
                if (overlayRotation == 90f || overlayRotation == 270f) {
                    landscapeSize = w to h
                    saveConfigDebounced { it.copy(landscapeWidth = w, landscapeHeight = h) }
                } else {
                    portraitSize = w to h
                    saveConfigDebounced { it.copy(portraitWidth = w, portraitHeight = h) }
                }
            }
        )
        return ImageView(this).apply {
            setImageResource(R.drawable.ic_ov_resize)
            setColorFilter(uiAccent, PorterDuff.Mode.SRC_IN)
            scaleType = ImageView.ScaleType.FIT_CENTER
            setPadding((9 * density).toInt(), (9 * density).toInt(),
                (9 * density).toInt(), (9 * density).toInt())
            background = iconButtonBackground(density)
            contentDescription = getString(R.string.resize_handle_desc)
            controller.attach(this)
            layoutParams = LinearLayout.LayoutParams(
                0, (42 * density).toInt(), 1f
            ).apply { setMargins((3 * density).toInt(), 0, (3 * density).toInt(), 0) }
        }
    }

    /** 显示/隐藏设置悬浮窗 */
    private fun toggleSettingsPanel() {
        if (settingsOpen) closeSettingsPanel() else openSettingsPanel()
    }

    /** 打开独立设置悬浮窗：贴着提词窗下方居中，放不下则放上方 */
    private fun openSettingsPanel() {
        if (settingsOpen) return
        val density = resources.displayMetrics.density
        val panel = buildSettingsPanel(density)
        val metrics = resources.displayMetrics
        val panelWidth = (metrics.widthPixels * 0.7f).toInt()
        val params = WindowManager.LayoutParams(
            panelWidth,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
        }
        settingsWindowView = panel
        settingsWindowParams = params
        settingsOpen = true
        settingsPanelUserMoved = false
        windowManager.addView(panel, params)
        // 等面板完成布局量出实际高度后，贴着提词窗下方居中摆放（放不下则放上方）
        panel.post { placePanelBesideTeleprompter(panel) }
    }

    /** 关闭并移除设置悬浮窗 */
    private fun closeSettingsPanel() {
        settingsContentView?.release()
        settingsContentView = null
        settingsWindowView?.let { windowManager.removeView(it) }
        settingsWindowView = null
        settingsWindowParams = null
        settingsOpen = false
    }

    /** 把独立面板贴着提词窗下方居中摆放（放不下则放上方），布局完成后调用 */
    private fun placePanelBesideTeleprompter(panel: View) {
        // 设置面板被用户手动拖过位置后不再自动贴位，尊重用户摆放
        if (panel == settingsWindowView && settingsPanelUserMoved) return
        val metrics = resources.displayMetrics
        val density = metrics.density
        val op = overlayParams ?: return
        val params = (panel.layoutParams as? WindowManager.LayoutParams) ?: return
        params.x = (op.x + (op.width - panel.width) / 2)
            .coerceIn(0, metrics.widthPixels - panel.width)
        val belowY = op.y + op.height + (12 * density).toInt()
        params.y = if (belowY + panel.height + 60 < metrics.heightPixels) belowY
        else (op.y - panel.height - 12 * density).toInt().coerceAtLeast(0)
        windowManager.updateViewLayout(panel, params)
    }

    // ---------- 条目列表悬浮窗（快速切换文稿） ----------

    /** 显示/隐藏条目列表悬浮窗 */
    private fun toggleScriptListPanel() {
        if (scriptListOpen) closeScriptListPanel() else openScriptListPanel()
    }

    private fun openScriptListPanel() {
        if (scriptListOpen || overlayView == null) return
        scriptListOpen = true
        val density = resources.displayMetrics.density
        val metrics = resources.displayMetrics
        serviceScope.launch {
            // 切换文稿列表只列未完成的稿件；已完整滚动过的稿件不进入快速切换列表
            val scripts = AppDatabase.get(this@TeleprompterOverlayService).scriptDao()
                .getAll().filter { it.completedAt == 0L }
            if (!scriptListOpen) return@launch
            val panel = buildScriptListPanel(density, scripts)
            val params = WindowManager.LayoutParams(
                (metrics.widthPixels * 0.62f).toInt(),
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                PixelFormat.TRANSLUCENT
            ).apply { gravity = Gravity.TOP or Gravity.START }
            scriptListWindowView = panel
            windowManager.addView(panel, params)
            panel.post { placePanelBesideTeleprompter(panel) }
        }
    }

    private fun closeScriptListPanel() {
        scriptListWindowView?.let { windowManager.removeView(it) }
        scriptListWindowView = null
        scriptListOpen = false
    }

    // ---------- 旋转方向菜单悬浮窗 ----------

    /** 显示/隐藏旋转方向菜单 */
    private fun toggleRotationMenu() {
        if (rotationMenuOpen) closeRotationMenu() else openRotationMenu()
    }

    private fun openRotationMenu() {
        if (rotationMenuOpen || overlayView == null) return
        rotationMenuOpen = true
        val density = resources.displayMetrics.density
        val metrics = resources.displayMetrics
        val panel = buildRotationMenuPanel(density)
        val params = WindowManager.LayoutParams(
            (metrics.widthPixels * 0.5f).toInt(),
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.TOP or Gravity.START }
        rotationMenuWindowView = panel
        windowManager.addView(panel, params)
        panel.post { placePanelBesideTeleprompter(panel) }
    }

    private fun closeRotationMenu() {
        rotationMenuWindowView?.let { windowManager.removeView(it) }
        rotationMenuWindowView = null
        rotationMenuOpen = false
    }

    /** 旋转按钮图标：跟随系统时用「自动」图标，手动模式用旋转图标 */
    private fun syncRotateIcon() {
        rotateBtnRef?.setImageResource(
            if (followSystem) R.drawable.ic_ov_autorenew else R.drawable.ic_ov_rotate
        )
    }

    /** 菜单里选固定角度：退出跟随系统，应用角度并关菜单 */
    private fun selectFixedRotation(deg: Float) {
        followSystem = false
        applyOverlayRotation(deg)
        syncRotateIcon()
        closeRotationMenu()
        Toast.makeText(this, getString(R.string.rotation_toast, overlayRotation.toInt()), Toast.LENGTH_SHORT).show()
    }

    /** 旋转方向菜单面板：0°/90°/180°/270°/跟随系统，当前项高亮 */
    private fun buildRotationMenuPanel(density: Float): View {
        val p = palette
        val header = buildOverlayPanelHeader(
            this, getString(R.string.rotation_menu_title), p, density
        ) { closeRotationMenu() }

        fun item(label: String, isCurrent: Boolean, onClick: () -> Unit): View {
            return LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(
                    (10 * density).toInt(), (12 * density).toInt(),
                    (10 * density).toInt(), (12 * density).toInt()
                )
                background = overlayListItemBackground(p, density, isCurrent)
                addView(TextView(this@TeleprompterOverlayService).apply {
                    text = (if (isCurrent) "▶ " else "") + label
                    setTextColor(if (isCurrent) p.accent else p.textPrimary)
                    textSize = 14f
                    typeface = if (isCurrent) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                    maxLines = 1
                })
                setOnClickListener { onClick() }
            }
        }

        val list = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(header, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (8 * density).toInt() })
            listOf(
                Triple("0°", !followSystem && overlayRotation == 0f) { selectFixedRotation(0f) },
                Triple("90°", !followSystem && overlayRotation == 90f) { selectFixedRotation(90f) },
                Triple("180°", !followSystem && overlayRotation == 180f) { selectFixedRotation(180f) },
                Triple("270°", !followSystem && overlayRotation == 270f) { selectFixedRotation(270f) },
                Triple(getString(R.string.rotation_follow_system), followSystem) {
                    closeRotationMenu(); enterFollowSystem(); syncRotateIcon()
                }
            ).forEach { (label, current, action) ->
                addView(item(label, current, action), LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ))
            }
        }

        return ScrollView(this).apply {
            addView(list, ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ))
            background = overlayPanelBackground(p, density)
            setPadding(
                (14 * density).toInt(), (12 * density).toInt(),
                (14 * density).toInt(), (12 * density).toInt()
            )
            setOnTouchListener { _, _ -> true }
        }
    }

    /** 条目列表面板：标题栏 + 稿件列表，当前稿件高亮，单击切换 */
    private fun buildScriptListPanel(density: Float, scripts: List<ScriptEntity>): View {
        val p = palette
        val header = buildOverlayPanelHeader(
            this, getString(R.string.switch_script), p, density
        ) { closeScriptListPanel() }

        fun item(script: ScriptEntity): View {
            val isCurrent = script.id == currentScriptId
            return LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(
                    (10 * density).toInt(), (12 * density).toInt(),
                    (10 * density).toInt(), (12 * density).toInt()
                )
                background = overlayListItemBackground(p, density, isCurrent)
                addView(TextView(this@TeleprompterOverlayService).apply {
                    text = (if (isCurrent) "▶ " else "") + script.title
                    setTextColor(if (isCurrent) p.accent else p.textPrimary)
                    textSize = 14f
                    typeface = if (isCurrent) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                    maxLines = 1
                }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                addView(TextView(this@TeleprompterOverlayService).apply {
                    text = getString(R.string.chars_suffix, script.content.length)
                    setTextColor(p.textSecondary)
                    textSize = 11f
                })
                setOnClickListener { switchToScript(script) }
            }
        }

        val list = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            if (scripts.isEmpty()) {
                addView(TextView(this@TeleprompterOverlayService).apply {
                    text = getString(R.string.overlay_empty_scripts)
                    setTextColor(p.textSecondary)
                    textSize = 13f
                    setPadding(0, (16 * density).toInt(), 0, (16 * density).toInt())
                })
            }
            scripts.forEach { s ->
                addView(item(s), LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ))
            }
        }

        // 限制列表最大高度为屏高的 42%，文稿多时内部滚动，标题栏固定在顶部不随内容滚走
        val maxListHeight = (resources.displayMetrics.heightPixels * 0.42f).toInt()
        val scroll = object : ScrollView(this) {
            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                super.onMeasure(
                    widthMeasureSpec,
                    MeasureSpec.makeMeasureSpec(maxListHeight, MeasureSpec.AT_MOST)
                )
            }
        }.apply {
            addView(list, ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ))
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(header, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (8 * density).toInt() })
            addView(scroll, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ))
            background = overlayPanelBackground(p, density)
            setPadding(
                (14 * density).toInt(), (12 * density).toInt(),
                (14 * density).toInt(), (12 * density).toInt()
            )
            setOnTouchListener { _, _ -> true }
        }
        attachPanelHeaderDrag(this, windowManager, header, root)
        return root
    }

    /** 快速切换文稿：先落盘旧稿进度；新稿复位到待开始状态，有历史进度则弹「继续上次位置」 */
    private fun switchToScript(script: ScriptEntity) {
        saveProgressNow()
        currentScriptId = script.id
        currentTitle = script.title
        titleText?.text = script.title.ifBlank { getString(R.string.untitled) }
        teleprompterView.setText(script.content)
        teleprompterView.setSpeed(latestConfig.defaultSpeed)
        resetToStartState()
        lastSavedProgress = script.lastProgress
        showResumeChip(script.lastProgress)
        updateStatusBar()
        closeScriptListPanel()
        Toast.makeText(this, getString(R.string.switched_toast, script.title), Toast.LENGTH_SHORT).show()
    }

    /**
     * 悬浮窗内的设置弹窗：5 个滑杆（字号/行距/背景不透明度/读行标记位置/速度）。
     * 改动写入 DataStore，configFlow 实时应用，保存即生效。
     * 拖动速度滑杆时，面板下方弹出临时预览区，按当前档位实时滚动，帮助用户直观感受速度；
     * 数值停止变化 3 秒后预览区自动隐藏。
     */
    private fun buildSettingsPanel(density: Float): View {
        var panelRoot: View? = null
        val p = palette

        val header = buildOverlayPanelHeader(
            this, getString(R.string.settings), p, density
        ) { closeSettingsPanel() }

        val content = OverlaySettingsContentView(
            context = this,
            isLightUi = isLightUi,
            initialConfig = latestConfig,
            previewTextProvider = {
                teleprompterView.currentText().ifBlank { getString(R.string.speed_preview_sample) }
            },
            onConfigChange = { transform -> saveConfigDebounced(transform) },
            onTabChanged = {
                panelRoot?.let { v ->
                    if (!settingsPanelUserMoved) v.post { placePanelBesideTeleprompter(v) }
                }
            },
            onPreviewVisibilityChanged = {
                panelRoot?.let { v ->
                    if (!settingsPanelUserMoved) v.post { placePanelBesideTeleprompter(v) }
                }
            }
        )
        settingsContentView = content

        val grid = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(header, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (10 * density).toInt() })
            addView(content, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ))
        }

        val root = ScrollView(this).apply {
            addView(grid, ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ))
            background = overlayPanelBackground(p, density)
            setPadding(
                (16 * density).toInt(), (14 * density).toInt(),
                (16 * density).toInt(), (14 * density).toInt()
            )
            setOnTouchListener { _, _ -> true }
        }
        panelRoot = root

        attachPanelHeaderDrag(this, windowManager, header, root) { settingsPanelUserMoved = true }
        return root
    }

    /** 把配置应用到悬浮窗外观 */
    private fun applyConfig(container: FrameLayout, config: OverlayConfig) {
        teleprompterView.applyConfig(config.fontSizeSp, config.lineSpacingFactor, config.markerFraction)
        teleprompterView.setTextColor(config.textColor)
        teleprompterView.setTextBold(config.textBold)
        teleprompterView.setMirrorHorizontal(config.mirrorHorizontal)
        teleprompterView.setTextCentered(config.textCentered)
        teleprompterView.setEdgeFade(config.edgeFade)
        teleprompterView.setSpeed(config.defaultSpeed)
        remoteController.sync(config.remoteControlEnabled && overlayView != null)
        // 无障碍音量键拦截仅在悬浮窗完整可见时生效（最小化成悬浮球后不拦截）
        RemoteKeyAccessibilityService.captureEnabled =
            config.remoteControlEnabled && overlayView != null && !bubbleController.isShowing
        val density = resources.displayMetrics.density
        val alpha = (config.backgroundOpacity.coerceIn(0f, 0.95f) * 255).toInt()
        container.background = GradientDrawable().apply {
            cornerRadius = 20f * density
            setColor(Color.argb(alpha, 0, 0, 0))
            setStroke((1 * density).toInt().coerceAtLeast(1), 0x24FFFFFF)
        }
    }

    // ---------- 贴边最小化悬浮球 ----------

    private fun minimizeToBubble() {
        val root = overlayView ?: return
        if (bubbleController.isShowing) return
        if (teleprompterView.isRunning) {
            teleprompterView.pause()
            remoteController.setPlaying(false)
        }
        // 最小化前落盘当前进度，保证断点续播不丢
        saveProgressNow()
        closeSettingsPanel()
        closeScriptListPanel()
        closeRotationMenu()
        root.visibility = View.GONE
        bubbleController.show(overlayParams, palette)
        RemoteKeyAccessibilityService.captureEnabled = false
    }

    private fun restoreFromBubble() {
        bubbleController.remove()
        overlayView?.visibility = View.VISIBLE
        RemoteKeyAccessibilityService.captureEnabled = latestConfig.remoteControlEnabled
        if (!teleprompterView.isRunning) {
            startButton?.visibility = View.VISIBLE
            showControlBar(true)
        }
    }

    // ---------- 蓝牙遥控 / 音量键 / 媒体键控制 ----------

    /** 回到开头（遥控音量− / 顶栏按钮共用） */
    private fun resetOverlayToStart() {
        teleprompterView.resetToStart()
        clearProgress()
        showControlBar(true)
        startButton?.visibility = View.VISIBLE
    }

    private fun toggleOverlayPlayback() {
        if (overlayView == null || bubbleController.isShowing) return
        if (teleprompterView.isRunning) {
            pauseOverlayPlayback()
        } else {
            startOverlayPlayback()
        }
    }

    /** 开始滚动（无倒计时），遥控与相机录像同步共用 */
    private fun startOverlayPlayback() {
        countdownJob?.cancel()
        countdownText?.visibility = View.GONE
        startButton?.visibility = View.GONE
        showControlBar(false)
        teleprompterView.play()
        remoteController.setPlaying(true)
    }

    /** 暂停滚动并呼出工具栏，遥控与相机录像同步共用 */
    private fun pauseOverlayPlayback() {
        teleprompterView.pause()
        remoteController.setPlaying(false)
        showControlBar(true)
        startButton?.visibility = View.VISIBLE
    }

    // ---------- 相机录像同步（蓝牙音量键失灵时的兜底） ----------

    // 判定逻辑：相机被占用（预览/录像都算）+ 麦克风在录音 = 正在录视频。
    // 两个信号都是公开 API，无需特殊权限；仅在「蓝牙遥控」开关开启且悬浮窗可见时联动。
    private val cameraManager by lazy { getSystemService(CAMERA_SERVICE) as CameraManager }
    private val audioManager by lazy { getSystemService(AUDIO_SERVICE) as AudioManager }
    private val mainHandler by lazy { Handler(Looper.getMainLooper()) }
    private var cameraBusyCount = 0
    private var micRecordingActive = false
    private var lastCameraRecording = false

    private val cameraAvailabilityCallback = object : CameraManager.AvailabilityCallback() {
        override fun onCameraAvailable(cameraId: String) {
            cameraBusyCount = (cameraBusyCount - 1).coerceAtLeast(0)
            syncCameraRecording()
        }

        override fun onCameraUnavailable(cameraId: String) {
            cameraBusyCount++
            syncCameraRecording()
        }
    }

    private val audioRecordingCallback = object : AudioManager.AudioRecordingCallback() {
        override fun onRecordingConfigChanged(configs: MutableList<AudioRecordingConfiguration>) {
            micRecordingActive = configs.isNotEmpty()
            syncCameraRecording()
        }
    }

    /** 注册相机占用与全局录音监听（onCreate 调用一次） */
    private fun registerCameraRecordingWatchers() {
        try {
            cameraManager.registerAvailabilityCallback(cameraAvailabilityCallback, mainHandler)
        } catch (e: Exception) {
            Log.w(TAG, "registerAvailabilityCallback failed", e)
        }
        try {
            audioManager.registerAudioRecordingCallback(audioRecordingCallback, mainHandler)
        } catch (e: Exception) {
            Log.w(TAG, "registerAudioRecordingCallback failed", e)
        }
    }

    private fun unregisterCameraRecordingWatchers() {
        try {
            cameraManager.unregisterAvailabilityCallback(cameraAvailabilityCallback)
        } catch (_: Exception) {
        }
        try {
            audioManager.unregisterAudioRecordingCallback(audioRecordingCallback)
        } catch (_: Exception) {
        }
    }

    /** 录像状态变化：开始录像→自动开始提词（仅未在滚动时）；结束录像→自动暂停 */
    private fun syncCameraRecording() {
        val recording = cameraBusyCount > 0 && micRecordingActive
        if (recording == lastCameraRecording) return
        lastCameraRecording = recording
        // 仅在悬浮窗完整可见 + 蓝牙遥控开关开启时联动（遥控关了说明用户不需要自动同步）
        if (overlayView == null || bubbleController.isShowing || !latestConfig.remoteControlEnabled) return
        if (recording) {
            if (!teleprompterView.isRunning) {
                startOverlayPlayback()
                Toast.makeText(this, R.string.camera_recording_started_toast, Toast.LENGTH_SHORT).show()
            }
        } else {
            if (teleprompterView.isRunning) {
                pauseOverlayPlayback()
                Toast.makeText(this, R.string.camera_recording_stopped_toast, Toast.LENGTH_SHORT).show()
            }
        }
    }

    // ---------- 穿透功能已移除 ----------

    // ---------- 通知 ----------

    private fun createNotificationChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID, getString(R.string.notification_channel_name), NotificationManager.IMPORTANCE_LOW
        ).apply { setShowBadge(false) }
        (getSystemService(NOTIFICATION_SERVICE) as NotificationManager)
            .createNotificationChannel(channel)
    }

    private fun buildNotification(): Notification {
        val contentIntent = PendingIntent.getActivity(
            this, 0,
            packageManager.getLaunchIntentForPackage(packageName)
                ?.apply { flags = Intent.FLAG_ACTIVITY_NEW_TASK },
            PendingIntent.FLAG_IMMUTABLE
        )
        // 通知栏不放任何操作按钮：关闭提词窗用悬浮窗顶栏的 ✕
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_view)
            .setContentTitle(getString(R.string.notification_title))
            .setContentText(getString(R.string.notification_text))
            .setContentIntent(contentIntent)
            .setOngoing(true)
            .build()
    }

    // ---------- 生命周期 ----------

    override fun attachBaseContext(base: android.content.Context) {
        // 悬浮窗文案与应用内语言设置保持一致（低版本系统需手动包装）
        super.attachBaseContext(com.example.teleprompter_xw.AppLanguage.wrap(base))
    }

    override fun onDestroy() {
        val id = currentScriptId
        if (id > 0 && ::teleprompterView.isInitialized &&
            resumeChip?.visibility != View.VISIBLE && !teleprompterView.isFinished
        ) {
            val fraction = teleprompterView.progressFraction()
            if (Math.abs(fraction - lastSavedProgress) >= 0.001f) {
                CoroutineScope(Dispatchers.IO + kotlinx.coroutines.NonCancellable).launch {
                    scriptDao.updateProgress(id, fraction)
                }
            }
        }
        serviceScope.cancel()
        val dm = getSystemService(DISPLAY_SERVICE) as DisplayManager
        dm.unregisterDisplayListener(displayListener)
        closeSettingsPanel()
        closeScriptListPanel()
        closeRotationMenu()
        bubbleController.remove()
        remoteController.release()
        RemoteKeyAccessibilityService.captureEnabled = false
        RemoteKeyAccessibilityService.onVolumeKey = null
        unregisterCameraRecordingWatchers()
        overlayView?.let { windowManager.removeView(it) }
        overlayView = null
        rotateBox = null
        isRunning = false
        super.onDestroy()
    }

    // ---------- 整窗旋转与屏幕方向跟随 ----------

    /** 默认窗口尺寸：竖向（0°/180°）与横向（90°/270°，宽高互换） */
    private fun defaultWindowSizes(): Pair<Pair<Int, Int>, Pair<Int, Int>> {
        val metrics = resources.displayMetrics
        val w = (metrics.widthPixels * 0.88f).toInt()
        val h = (metrics.heightPixels * 0.42f).toInt()
        return (w to h) to (h to w)
    }

    /** 旋转整个悬浮窗（含工具栏）；尺寸在「竖向/横向」两套记忆间切换：用户拖拽过就记住，没拖过用默认比例 */
    private fun applyOverlayRotation(deg: Float) {
        val box = rotateBox ?: return
        val p = overlayParams ?: return
        if (deg == overlayRotation) return
        val (defPortrait, defLandscape) = defaultWindowSizes()
        // 记住当前方向的窗口尺寸（保留用户拖拽过的值；跟随系统过渡态 -1 不记录）
        when (overlayRotation) {
            90f, 270f -> landscapeSize = p.width to p.height
            0f, 180f -> portraitSize = p.width to p.height
        }
        overlayRotation = deg
        box.rotation = deg
        // 载入目标方向的尺寸：该方向拖拽过用记住的，否则用默认比例
        val (nw, nh) = if (deg == 90f || deg == 270f) {
            landscapeSize ?: defLandscape
        } else {
            portraitSize ?: defPortrait
        }
        p.width = nw
        p.height = nh
        val metrics = resources.displayMetrics
        p.x = p.x.coerceIn(0, (metrics.widthPixels - p.width).coerceAtLeast(0))
        p.y = p.y.coerceIn(0, (metrics.heightPixels - p.height).coerceAtLeast(0))
        overlayView?.let { windowManager.updateViewLayout(it, p) }
        // 容器布局尺寸跟随窗口换算：90/270 用交换尺寸，旋转后视觉足迹正好填满窗口
        syncRotateBoxSize()
    }

    /** 同步 rotateBox 的布局尺寸：0/180 与窗口同尺寸；90/270 用交换尺寸（配合居中 + 旋转正好铺满窗口） */
    private fun syncRotateBoxSize() {
        val box = rotateBox ?: return
        val p = overlayParams ?: return
        val lp = box.layoutParams as? FrameLayout.LayoutParams ?: return
        val (w, h) = if (overlayRotation == 90f || overlayRotation == 270f) {
            p.height to p.width
        } else {
            p.width to p.height
        }
        if (lp.width != w || lp.height != h) {
            lp.width = w
            lp.height = h
            box.requestLayout()
        }
    }

    private fun defaultDisplayRotation(): Int {
        val dm = getSystemService(DISPLAY_SERVICE) as DisplayManager
        return dm.getDisplay(Display.DEFAULT_DISPLAY)?.rotation ?: Surface.ROTATION_0
    }

    /** 屏幕方向变化：悬浮窗转正、按新方向重算尺寸并居中，保证随系统相机横竖屏走 */
    /** 进入跟随系统状态：立即转正居中，此后屏幕方向变化时自动跟随 */
    private fun enterFollowSystem() {
        followSystem = true
        val view = overlayView ?: return
        val p = overlayParams ?: return
        lastDisplayRotation = defaultDisplayRotation().toFloat()
        overlayRotation = -1f
        applyOverlayRotation(0f)
        p.x = ((resources.displayMetrics.widthPixels - p.width) / 2f).toInt()
        p.y = (resources.displayMetrics.heightPixels * 0.16f).toInt()
        windowManager.updateViewLayout(view, p)
        syncRotateIcon()
        Toast.makeText(this, getString(R.string.follow_system_toast), Toast.LENGTH_SHORT).show()
    }

    private fun followDisplayRotation() {
        val rot = when (defaultDisplayRotation()) {
            Surface.ROTATION_90 -> 90f
            Surface.ROTATION_180 -> 180f
            Surface.ROTATION_270 -> 270f
            else -> 0f
        }
        if (rot == lastDisplayRotation) return
        lastDisplayRotation = rot
        // 手动模式下屏幕转向不打扰用户设置的角度
        if (!followSystem) return
        val view = overlayView ?: return
        val p = overlayParams ?: return
        // 回到 0 度基准，按新屏幕比例重算尺寸并重新居中
        overlayRotation = -1f
        applyOverlayRotation(0f)
        p.x = ((resources.displayMetrics.widthPixels - p.width) / 2f).toInt()
        p.y = (resources.displayMetrics.heightPixels * 0.16f).toInt()
        windowManager.updateViewLayout(view, p)
    }

    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) {}
        override fun onDisplayRemoved(displayId: Int) {}
        override fun onDisplayChanged(displayId: Int) { followDisplayRotation() }
    }
}
