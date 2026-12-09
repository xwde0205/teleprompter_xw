package com.example.teleprompter_xw.overlay

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.Context
import android.content.pm.ServiceInfo
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.Surface
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.teleprompter_xw.data.AppDatabase
import com.example.teleprompter_xw.data.OverlayConfig
import com.example.teleprompter_xw.data.OverlayConfigRepository
import com.example.teleprompter_xw.data.ScriptEntity
import com.example.teleprompter_xw.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 悬浮提词窗服务。
 *
 * 交互流程：进入悬浮窗 → 正中大「开始」按钮 → 单击后 3-2-1 倒计时 → 自动滚动（隐藏工具栏）
 * → 单击文本区暂停并呼出工具栏（▶/－/＋/设置/穿透/✕）→ ▶ 继续滚动。
 * 本 App 在前台时悬浮窗自动隐藏，切到相机等其他应用时自动恢复。
 */
class TeleprompterOverlayService : Service() {

    companion object {
        const val EXTRA_TITLE = "extra_title"
        const val EXTRA_ID = "extra_id"
        const val EXTRA_CONTENT = "extra_content"
        const val EXTRA_ACTION = "extra_action"
        const val ACTION_RESUME = "action_resume"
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
    /** 独立设置悬浮窗（点"设置"按钮开/关，不再局限于提词窗内部） */
    private var settingsWindowView: View? = null
    private var settingsWindowParams: WindowManager.LayoutParams? = null
    private var settingsOpen = false
    /** 条目列表悬浮窗（快速切换文稿） */
    private var scriptListWindowView: View? = null
    private var scriptListOpen = false
    private var currentScriptId = -1L
    private var countdownJob: Job? = null

    /** 整窗旋转角度 0/90/180/270（含工具栏一起旋转） */
    private var overlayRotation = 0f
    /** 跟随系统状态：屏幕方向变化时悬浮窗自动转正并居中 */
    private var followSystem = false
    /** 最近一次屏幕方向（用于跟随系统相机/桌面横竖屏） */
    private var lastDisplayRotation = 0f

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val configRepo by lazy { OverlayConfigRepository(this) }
    private var latestConfig: OverlayConfig = OverlayConfig()

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        createNotificationChannel()
        startForegroundWithType()
        // 监听配置变化，实时应用到悬浮窗
        serviceScope.launch {
            configRepo.configFlow.collect { config ->
                latestConfig = config
                rotateBox?.let { applyConfig(it, config) }
            }
        }
        // 跟随系统屏幕方向（在系统相机等应用里横竖屏切换时，悬浮窗自动转正并重排）
        lastDisplayRotation = (windowManager.defaultDisplay?.rotation ?: Surface.ROTATION_0).toFloat()
        val dm = getSystemService(DISPLAY_SERVICE) as DisplayManager
        dm.registerDisplayListener(displayListener, Handler(Looper.getMainLooper()))
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.getStringExtra(EXTRA_ACTION)) {
            ACTION_RESUME -> setPassthrough(false)
            ACTION_HIDE_OVERLAY -> {
                closeSettingsPanel()
                closeScriptListPanel()
                overlayView?.visibility = View.GONE
            }
            ACTION_SHOW_OVERLAY -> overlayView?.visibility = View.VISIBLE
            else -> {
                val content = intent?.getStringExtra(EXTRA_CONTENT).orEmpty()
                if (content.isBlank()) {
                    stopSelf()
                    return START_NOT_STICKY
                }
                currentScriptId = intent?.getLongExtra(EXTRA_ID, -1L) ?: -1L
                if (overlayView == null) {
                    setupOverlay(content)
                } else {
                    teleprompterView.setText(content)
                    teleprompterView.setSpeed(latestConfig.defaultSpeed)
                    resetToStartState()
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
        val windowWidth = (metrics.widthPixels * 0.88f).toInt()
        val windowHeight = (metrics.heightPixels * 0.42f).toInt()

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
        teleprompterView = TeleprompterView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
            )
            onFinished = {
                showControlBar(true)
                startButton?.visibility = View.VISIBLE
                updatePlayLabel()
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

        // 设置面板改为独立悬浮窗，点"设置"按钮时按需创建，不再塞进提词窗内部
        // （原 settingsPanel 浮层已移除，见 openSettingsPanel/closeSettingsPanel）

        // 内容区：单击 = 暂停呼出工具栏；拖拽 = 改变文字滚动位置（手指上滑前进、下滑回退；
        // 整窗旋转后拖拽轴向跟随旋转方向）
        val gestureSlop = TOUCH_SLOP_DP * density
        var downRawX = 0f
        var downRawY = 0f
        var lastRawX = 0f
        var lastRawY = 0f
        var moved = false
        var scrubbing = false
        container.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    downRawX = event.rawX
                    downRawY = event.rawY
                    lastRawX = downRawX
                    lastRawY = downRawY
                    moved = false
                    scrubbing = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    if (!scrubbing && (Math.abs(event.rawX - downRawX) > gestureSlop ||
                                Math.abs(event.rawY - downRawY) > gestureSlop)) {
                        scrubbing = true
                        moved = true
                    }
                    if (scrubbing) {
                        val delta = when (overlayRotation) {
                            90f -> event.rawX - lastRawX
                            180f -> event.rawY - lastRawY
                            270f -> lastRawX - event.rawX
                            else -> lastRawY - event.rawY
                        }
                        teleprompterView.scrubBy(delta)
                    }
                    lastRawX = event.rawX
                    lastRawY = event.rawY
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved) onContentTap()
                    true
                }
                else -> false
            }
        }

        // 工具栏：按住任意位置（含按钮）拖动改变悬浮窗位置（工具栏隐藏时自然无法拖动）
        (controlBar as? DragLinearLayout)?.apply {
            paramsProvider = { overlayParams }
            onMove = { x, y ->
                overlayParams?.let { p ->
                    p.x = x; p.y = y
                    // 必须更新窗口视图（windowRoot），container 只是内层旋转容器
                    overlayView?.let { wv -> windowManager.updateViewLayout(wv, p) }
                }
            }
        }

        val params = WindowManager.LayoutParams(
            windowWidth,
            windowHeight,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = ((metrics.widthPixels - windowWidth) / 2f).toInt()
            y = (metrics.heightPixels * 0.16f).toInt()
        }

        // 窗口根保持不旋转，旋转只作用在内层 rotateBox 上：
        // 根 View 若带 rotation，触摸事件仍按未旋转布局坐标分发，90°/270° 时按钮会点不准/点不到
        val windowRoot = FrameLayout(this)
        windowRoot.addView(
            container,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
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
    }

    /** 回到"未开始"状态：文本复位、显示大开始按钮和工具栏 */
    private fun resetToStartState() {
        countdownJob?.cancel()
        countdownText?.visibility = View.GONE
        startButton?.visibility = View.VISIBLE
        showControlBar(true)
        updatePlayLabel()
    }

    private fun startCountdown() {
        startButton?.visibility = View.GONE
        showControlBar(false)
        countdownJob = serviceScope.launch {
            countdownText?.visibility = View.VISIBLE
            for (n in 3 downTo 1) {
                countdownText?.text = "$n"
                delay(1000)
            }
            countdownText?.visibility = View.GONE
            teleprompterView.play()
            updatePlayLabel()
        }
    }

    /** 单击文本区：滚动中 → 暂停并呼出工具栏和大开始按钮 */
    private fun onContentTap() {
        if (teleprompterView.isRunning) {
            teleprompterView.pause()
            showControlBar(true)
            startButton?.visibility = View.VISIBLE
            updatePlayLabel()
        }
    }

    private fun showControlBar(show: Boolean) {
        controlBar?.visibility = if (show) View.VISIBLE else View.GONE
    }

    private fun updatePlayLabel() {
        controlBar?.findViewWithTag<TextView>("play")?.text =
            if (teleprompterView.isRunning) "⏸" else "▶"
    }

    /** 图标按钮背景：圆角胶囊质感，带按下态变色和细描边，点按有可见反馈 */
    private fun iconButtonBackground(density: Float, baseColor: Int = 0xFF32333B.toInt()): StateListDrawable {
        fun shape(color: Int) = GradientDrawable().apply {
            cornerRadius = 14f * density
            setColor(color)
            setStroke(
                (1 * density).toInt().coerceAtLeast(1),
                0x2EFFFFFF
            )
        }
        return StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_pressed), shape(0xFF4A4C55.toInt()))
            addState(intArrayOf(), shape(baseColor))
        }
    }

    private fun buildControlBar(density: Float): LinearLayout {
        // 图标按钮：统一 24dp 矢量图标（Material 填充风格）居中在等宽按钮里
        fun button(iconRes: Int, desc: String, onClick: () -> Unit): View {
            return ImageView(this).apply {
                setImageResource(iconRes)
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

        return DragLinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding((10 * density).toInt(), (8 * density).toInt(),
                (10 * density).toInt(), (8 * density).toInt())
            // 工具栏整体不透明深色背景 + 圆角 + 细描边，和内容区拉开层次
            background = GradientDrawable().apply {
                cornerRadius = 18f * density
                setColor(0xEE121217.toInt())
                setStroke((1 * density).toInt().coerceAtLeast(1), 0x2EFFFFFF)
            }
            addView(button(R.drawable.ic_ov_settings, getString(R.string.settings)) { toggleSettingsPanel() })
            addView(button(R.drawable.ic_ov_list, getString(R.string.switch_script)) { toggleScriptListPanel() })
            addView(button(R.drawable.ic_ov_hand, getString(R.string.passthrough)) { setPassthrough(true) })
            addView(button(R.drawable.ic_ov_rotate, getString(R.string.rotate)) {
                // 循环：0° → 90° → 180° → 270° → 跟随系统 → 0°
                if (followSystem) {
                    followSystem = false
                    applyOverlayRotation(0f)
                    Toast.makeText(this@TeleprompterOverlayService, getString(R.string.rotation_toast, 0), Toast.LENGTH_SHORT).show()
                } else if (overlayRotation == 270f) {
                    enterFollowSystem()
                } else {
                    applyOverlayRotation((overlayRotation + 90f) % 360f)
                    Toast.makeText(
                        this@TeleprompterOverlayService,
                        getString(R.string.rotation_toast, overlayRotation.toInt()),
                        Toast.LENGTH_SHORT
                    ).show()
                }
            })
            addView(button(R.drawable.ic_ov_close, getString(R.string.close)) { stopSelf() })
            addView(buildResizeHandle(density))
        }
    }

    /** 最右侧缩放手柄：按住拖拽改变悬浮窗宽高（向右下拖 = 放大，向左上拖 = 缩小） */
    private fun buildResizeHandle(density: Float): View {
        val metrics = resources.displayMetrics
        val minW = (metrics.widthPixels * 0.45f).toInt()
        val maxW = metrics.widthPixels
        val minH = (metrics.heightPixels * 0.25f).toInt()
        val maxH = metrics.heightPixels

        var downRawX = 0f
        var downRawY = 0f
        var startW = 0
        var startH = 0

        return ImageView(this).apply {
            setImageResource(R.drawable.ic_ov_resize)
            scaleType = ImageView.ScaleType.FIT_CENTER
            setPadding((9 * density).toInt(), (9 * density).toInt(),
                (9 * density).toInt(), (9 * density).toInt())
            background = iconButtonBackground(density)
            contentDescription = getString(R.string.resize_handle_desc)
            setOnTouchListener { _, ev ->
                when (ev.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        // 阻止工具栏拦截拖拽事件，把本次触摸留给缩放手柄
                        (parent as? ViewGroup)?.requestDisallowInterceptTouchEvent(true)
                        downRawX = ev.rawX
                        downRawY = ev.rawY
                        startW = overlayParams?.width ?: 0
                        startH = overlayParams?.height ?: 0
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val p = overlayParams ?: return@setOnTouchListener true
                        // 屏幕位移 → 逻辑宽高位移（跟随整窗旋转角度换轴）
                        val rdx = ev.rawX - downRawX
                        val rdy = ev.rawY - downRawY
                        val ldx: Float
                        val ldy: Float
                        when (overlayRotation) {
                            90f -> { ldx = rdy; ldy = -rdx }
                            180f -> { ldx = -rdx; ldy = -rdy }
                            270f -> { ldx = -rdy; ldy = rdx }
                            else -> { ldx = rdx; ldy = rdy }
                        }
                        p.width = (startW + ldx).toInt().coerceIn(minW, maxW)
                        p.height = (startH + ldy).toInt().coerceIn(minH, maxH)
                        overlayView?.let { windowManager.updateViewLayout(it, p) }
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { /* 无点击行为 */ }
                }
                true
            }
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
        windowManager.addView(panel, params)
        // 等面板完成布局量出实际高度后，贴着提词窗下方居中摆放（放不下则放上方）
        panel.post { placePanelBesideTeleprompter(panel) }
    }

    /** 关闭并移除设置悬浮窗 */
    private fun closeSettingsPanel() {
        settingsWindowView?.let { windowManager.removeView(it) }
        settingsWindowView = null
        settingsWindowParams = null
        settingsOpen = false
    }

    /** 把独立面板贴着提词窗下方居中摆放（放不下则放上方），布局完成后调用 */
    private fun placePanelBesideTeleprompter(panel: View) {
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
            val scripts = AppDatabase.get(this@TeleprompterOverlayService).scriptDao().getAll()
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

    /** 条目列表面板：标题栏 + 稿件列表，当前稿件高亮，单击切换 */
    private fun buildScriptListPanel(density: Float, scripts: List<ScriptEntity>): View {
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(TextView(this@TeleprompterOverlayService).apply {
                text = getString(R.string.switch_script)
                setTextColor(Color.WHITE)
                textSize = 15f
                typeface = Typeface.DEFAULT_BOLD
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(TextView(this@TeleprompterOverlayService).apply {
                text = "✕"
                setTextColor(Color.WHITE)
                textSize = 16f
                typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
                setPadding((10 * density).toInt(), (4 * density).toInt(),
                    (10 * density).toInt(), (4 * density).toInt())
                setOnClickListener { closeScriptListPanel() }
            })
        }

        fun item(script: ScriptEntity): View {
            val isCurrent = script.id == currentScriptId
            return LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding((10 * density).toInt(), (12 * density).toInt(),
                    (10 * density).toInt(), (12 * density).toInt())
                background = StateListDrawable().apply {
                    fun shape(color: Int) = GradientDrawable().apply {
                        cornerRadius = 10f * density
                        setColor(color)
                    }
                    addState(intArrayOf(android.R.attr.state_pressed), shape(0xFF3A3A3A.toInt()))
                    addState(intArrayOf(), shape(if (isCurrent) 0xFF2E2A10.toInt() else 0x00000000))
                }
                addView(TextView(this@TeleprompterOverlayService).apply {
                    text = (if (isCurrent) "▶ " else "") + script.title
                    setTextColor(if (isCurrent) 0xFFFFD400.toInt() else Color.WHITE)
                    textSize = 14f
                    typeface = if (isCurrent) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                    maxLines = 1
                }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                addView(TextView(this@TeleprompterOverlayService).apply {
                    text = getString(R.string.chars_suffix, script.content.length)
                    setTextColor(0xFF9E9E9E.toInt())
                    textSize = 11f
                })
                setOnClickListener { switchToScript(script) }
            }
        }

        val list = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(header, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (8 * density).toInt() })
            if (scripts.isEmpty()) {
                addView(TextView(this@TeleprompterOverlayService).apply {
                    text = getString(R.string.overlay_empty_scripts)
                    setTextColor(0xFF9E9E9E.toInt())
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

        return ScrollView(this).apply {
            addView(list, ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ))
            background = GradientDrawable().apply {
                cornerRadius = 16f * density
                setColor(0xF2151515.toInt())
            }
            setPadding((14 * density).toInt(), (12 * density).toInt(),
                (14 * density).toInt(), (12 * density).toInt())
            setOnTouchListener { _, _ -> true }
        }
    }

    /** 快速切换文稿：载入新稿复位到待开始状态，并关闭条目面板 */
    private fun switchToScript(script: ScriptEntity) {
        currentScriptId = script.id
        teleprompterView.setText(script.content)
        teleprompterView.setSpeed(latestConfig.defaultSpeed)
        resetToStartState()
        closeScriptListPanel()
        Toast.makeText(this, getString(R.string.switched_toast, script.title), Toast.LENGTH_SHORT).show()
    }

    /**
     * 悬浮窗内的设置弹窗：5 个滑杆（字号/行距/背景不透明度/读行标记位置/速度）。
     * 改动写入 DataStore，configFlow 实时应用，保存即生效。
     */
    private fun buildSettingsPanel(density: Float): View {
        fun row(
            label: String,
            initProgress: Int,
            max: Int,
            format: (Int) -> String,
            apply: (Int) -> OverlayConfig
        ): LinearLayout {
            val valueText = TextView(this).apply {
                text = format(initProgress)
                setTextColor(0xFFFFD400.toInt())
                textSize = 12f
            }
            val seek = SeekBar(this).apply {
                setMax(max)
                progress = initProgress
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(sb: SeekBar, progress: Int, fromUser: Boolean) {
                        if (!fromUser) return
                        valueText.text = format(progress)
                        val config = apply(progress)
                        serviceScope.launch { configRepo.save(config) }
                    }
                    override fun onStartTrackingTouch(sb: SeekBar) {}
                    override fun onStopTrackingTouch(sb: SeekBar) {}
                })
            }
            return LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                addView(TextView(this@TeleprompterOverlayService).apply {
                    text = label
                    setTextColor(Color.WHITE)
                    textSize = 13f
                })
                addView(valueText)
                addView(seek, LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ))
            }
        }

        val c = latestConfig
        val rows = listOf(
            row(getString(R.string.label_font_size), (c.fontSizeSp - 14).toInt(), 30,
                { p -> "${14 + p} sp" },
                { p -> c.copy(fontSizeSp = 14 + p.toFloat()) }),
            row(getString(R.string.label_line_spacing), (c.lineSpacingFactor * 100).toInt(), 100,
                { p -> "+${p}%" },
                { p -> c.copy(lineSpacingFactor = p / 100f) }),
            row(getString(R.string.label_bg_opacity), (c.backgroundOpacity * 100).toInt().coerceIn(0, 95), 95,
                { p -> "${p}%" },
                { p -> c.copy(backgroundOpacity = p / 100f) }),
            row(getString(R.string.label_marker_pos), (c.markerFraction * 100 - 5).toInt(), 55,
                { p -> "${5 + p}%" },
                { p -> c.copy(markerFraction = (5 + p) / 100f) }),
            row(getString(R.string.label_speed), (c.defaultSpeed / 0.05f).toInt().coerceIn(0, 40), 40,
                { p -> "${String.format("%.2f", p * 0.05f)}×" },
                { p -> c.copy(defaultSpeed = p * 0.05f) })
        )

        // 标题栏：标题 + 关闭按钮（独立悬浮窗自带关闭入口）
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(TextView(this@TeleprompterOverlayService).apply {
                text = getString(R.string.settings)
                setTextColor(Color.WHITE)
                textSize = 15f
                typeface = Typeface.DEFAULT_BOLD
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(TextView(this@TeleprompterOverlayService).apply {
                text = "✕"
                setTextColor(Color.WHITE)
                textSize = 16f
                typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
                setPadding((10 * density).toInt(), (4 * density).toInt(),
                    (10 * density).toInt(), (4 * density).toInt())
                setOnClickListener { closeSettingsPanel() }
            })
        }

        // 两列网格排布滑杆，压低面板高度，便于贴在提词窗下方完整显示
        val grid = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(header, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (12 * density).toInt() })
            var i = 0
            while (i < rows.size) {
                val n = minOf(2, rows.size - i)
                if (n == 1) {
                    // 单出的最后一行（默认滚动速度）独占全宽，滑杆更长更好细调
                    addView(rows[i], LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply { topMargin = (14 * density).toInt() })
                    i += 1
                    continue
                }
                val line = LinearLayout(this@TeleprompterOverlayService).apply {
                    orientation = LinearLayout.HORIZONTAL
                    for (j in 0 until n) {
                        addView(rows[i + j], LinearLayout.LayoutParams(
                            0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f
                        ).apply { if (j == 0) rightMargin = (14 * density).toInt() })
                    }
                }
                addView(line, LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = (14 * density).toInt() })
                i += 2
            }
        }

        return ScrollView(this).apply {
            addView(grid, ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ))
            // 实色深色背景 + 圆角；吞掉触摸，避免透传到底下应用
            background = GradientDrawable().apply {
                cornerRadius = 16f * density
                setColor(0xF2151515.toInt())
            }
            setPadding((16 * density).toInt(), (14 * density).toInt(),
                (16 * density).toInt(), (14 * density).toInt())
            setOnTouchListener { _, _ -> true }
        }
    }

    /** 把配置应用到悬浮窗外观 */
    private fun applyConfig(container: FrameLayout, config: OverlayConfig) {
        teleprompterView.applyConfig(config.fontSizeSp, config.lineSpacingFactor, config.markerFraction)
        val density = resources.displayMetrics.density
        val alpha = (config.backgroundOpacity.coerceIn(0.1f, 0.95f) * 255).toInt()
        container.background = GradientDrawable().apply {
            cornerRadius = 16f * density
            setColor(Color.argb(alpha, 0, 0, 0))
        }
    }

    // ---------- 穿透切换 ----------

    private fun setPassthrough(enable: Boolean) {
        val view = overlayView ?: return
        val params = overlayParams ?: return
        params.flags = if (enable) {
            params.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        } else {
            params.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
        }
        windowManager.updateViewLayout(view, params)
        if (enable) {
            Toast.makeText(this, getString(R.string.passthrough_toast), Toast.LENGTH_LONG).show()
        }
    }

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
        val resumeIntent = PendingIntent.getService(
            this, 1,
            Intent(this, TeleprompterOverlayService::class.java)
                .putExtra(EXTRA_ACTION, ACTION_RESUME),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val stopIntent = PendingIntent.getService(
            this, 2,
            Intent(this, TeleprompterOverlayService::class.java)
                .putExtra(EXTRA_ACTION, "action_stop"),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_view)
            .setContentTitle(getString(R.string.notification_title))
            .setContentText(getString(R.string.notification_text))
            .setContentIntent(contentIntent)
            .addAction(0, getString(R.string.notification_resume), resumeIntent)
            .addAction(0, getString(R.string.close), stopIntent)
            .setOngoing(true)
            .build()
    }

    // ---------- 生命周期 ----------

    override fun attachBaseContext(base: android.content.Context) {
        // 悬浮窗文案与应用内语言设置保持一致（低版本系统需手动包装）
        super.attachBaseContext(com.example.teleprompter_xw.AppLanguage.wrap(base))
    }

    override fun onDestroy() {
        serviceScope.cancel()
        val dm = getSystemService(DISPLAY_SERVICE) as DisplayManager
        dm.unregisterDisplayListener(displayListener)
        closeSettingsPanel()
        closeScriptListPanel()
        overlayView?.let { windowManager.removeView(it) }
        overlayView = null
        rotateBox = null
        isRunning = false
        super.onDestroy()
    }

    // ---------- 整窗旋转与屏幕方向跟随 ----------

    /** 旋转整个悬浮窗（含工具栏），0/90/180/270；按当前屏幕比例重算逻辑宽高并互换 */
    private fun applyOverlayRotation(deg: Float) {
        val box = rotateBox ?: return
        val p = overlayParams ?: return
        if (deg == overlayRotation) return
        overlayRotation = deg
        box.rotation = deg
        val metrics = resources.displayMetrics
        val w = (metrics.widthPixels * 0.88f).toInt()
        val h = (metrics.heightPixels * 0.42f).toInt()
        if (deg == 90f || deg == 270f) { p.width = h; p.height = w } else { p.width = w; p.height = h }
        overlayView?.let { windowManager.updateViewLayout(it, p) }
    }

    /** 屏幕方向变化：悬浮窗转正、按新方向重算尺寸并居中，保证随系统相机横竖屏走 */
    /** 进入跟随系统状态：立即转正居中，此后屏幕方向变化时自动跟随 */
    private fun enterFollowSystem() {
        followSystem = true
        val view = overlayView ?: return
        val p = overlayParams ?: return
        val display = windowManager.defaultDisplay
        lastDisplayRotation = (display?.rotation ?: Surface.ROTATION_0).toFloat()
        overlayRotation = -1f
        applyOverlayRotation(0f)
        p.x = ((resources.displayMetrics.widthPixels - p.width) / 2f).toInt()
        p.y = (resources.displayMetrics.heightPixels * 0.16f).toInt()
        windowManager.updateViewLayout(view, p)
        Toast.makeText(this, getString(R.string.follow_system_toast), Toast.LENGTH_SHORT).show()
    }

    private fun followDisplayRotation() {
        val display = windowManager.defaultDisplay ?: return
        val rot = when (display.rotation) {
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

/** 可拖拽的工具栏容器：按住任意位置滑动即拦截为拖动，静止点击仍触发子按钮 */
private class DragLinearLayout(context: Context) : LinearLayout(context) {

    private val slop = 8f * resources.displayMetrics.density
    private var downRawX = 0f
    private var downRawY = 0f
    private var dragging = false
    private var startParamX = 0
    private var startParamY = 0

    /** 提供当前悬浮窗 LayoutParams */
    var paramsProvider: (() -> WindowManager.LayoutParams?)? = null

    /** 拖动时回调新的窗口位置 */
    var onMove: ((Int, Int) -> Unit)? = null

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downRawX = ev.rawX
                downRawY = ev.rawY
                val p = paramsProvider?.invoke()
                startParamX = p?.x ?: 0
                startParamY = p?.y ?: 0
                dragging = false
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = ev.rawX - downRawX
                val dy = ev.rawY - downRawY
                if (!dragging && dx * dx + dy * dy > slop * slop) {
                    dragging = true
                }
                return dragging
            }
        }
        return dragging
    }

    override fun onTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            // 空白区域触摸不经过 onInterceptTouchEvent，DOWN 直接落到这里，需自行记录起点
            MotionEvent.ACTION_DOWN -> {
                downRawX = ev.rawX
                downRawY = ev.rawY
                val p = paramsProvider?.invoke()
                startParamX = p?.x ?: 0
                startParamY = p?.y ?: 0
                dragging = false
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = ev.rawX - downRawX
                val dy = ev.rawY - downRawY
                if (!dragging && dx * dx + dy * dy > slop * slop) {
                    dragging = true
                }
                if (dragging) {
                    onMove?.invoke(
                        startParamX + dx.toInt(),
                        startParamY + dy.toInt()
                    )
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> dragging = false
        }
        return true
    }
}

/** 黑色播放三角形（配合黄色圆圈背景构成开始按钮） */
private class TriangleView(context: Context, triangleColor: Int) : View(context) {

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = triangleColor
    }
    private val path = Path()

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width / 2f
        val cy = height / 2f
        val r = minOf(width, height) / 2f
        path.reset()
        path.moveTo(cx - r * 0.55f, cy - r * 0.8f)
        path.lineTo(cx - r * 0.55f, cy + r * 0.8f)
        path.lineTo(cx + r * 0.85f, cy)
        path.close()
        canvas.drawPath(path, paint)
    }
}
