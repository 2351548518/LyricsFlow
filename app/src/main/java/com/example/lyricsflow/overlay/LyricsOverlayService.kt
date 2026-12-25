package com.example.lyricsflow.overlay

import android.app.*
import android.content.*
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.*
import android.provider.Settings
import android.text.TextUtils
import android.view.*
import android.widget.*
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import com.example.lyricsflow.MainActivity
import com.example.lyricsflow.R
import com.example.lyricsflow.core.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlin.math.abs

class LyricsOverlayService : Service() {
    companion object {
        const val STOP = "stop"
        const val LOCK = "lock"
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var wm: WindowManager
    private lateinit var graph: AppGraph
    private var panel: LinearLayout? = null
    private var text: TextView? = null
    private var translation: TextView? = null
    private var moveHandle: ImageView? = null
    private var rightControls: LinearLayout? = null
    private var locked = false
    private var pausedAt = 0L
    private var styleRaw = ""
    private var theme: ThemeSpec? = null
    private var rendered: OverlayRenderKey? = null
    private val screenChanges = MutableStateFlow(0)
    private val permissionWatcher = AppOpsManager.OnOpChangedListener { op, packageName ->
        if (op == AppOpsManager.OPSTR_SYSTEM_ALERT_WINDOW && packageName == this.packageName)
            screenChanges.update { it + 1 }
    }
    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            screenChanges.update { it + 1 }
        }
    }
    private lateinit var params: WindowManager.LayoutParams

    override fun onBind(intent: Intent?) = null

    override fun onCreate() {
        super.onCreate()
        graph = (application as LyricsFlowApp).graph
        wm = getSystemService(WindowManager::class.java)
        getSystemService(AppOpsManager::class.java).startWatchingMode(
            AppOpsManager.OPSTR_SYSTEM_ALERT_WINDOW, packageName, permissionWatcher,
        )
        ContextCompat.registerReceiver(
            this,
            screenReceiver,
            IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_SCREEN_OFF)
                addAction(Intent.ACTION_USER_PRESENT)
            },
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        if (Build.VERSION.SDK_INT >= 26)
            getSystemService(NotificationManager::class.java)
                .createNotificationChannel(
                    NotificationChannel("overlay", "悬浮歌词", NotificationManager.IMPORTANCE_LOW)
                )
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (!Settings.canDrawOverlays(this)) {
            graph.message("请先授权显示在其他应用上层")
            stopSelf()
            return START_NOT_STICKY
        }
        if (intent?.action == LOCK) {
            setLocked(!locked)
            return START_NOT_STICKY
        }
        startForeground(41, notification())
        if (panel == null) {
            createWindow()
            graph.overlay(true, false)
            scope.launch {
                combine(graph.state, screenChanges) { _, _ -> Unit }.collectLatest {
                    while (isActive && render()) {
                        val pause = if (graph.state.value.playback.playing) 80L else
                            (pausedAt + OverlayPolicy.PAUSE_GRACE_MS - SystemClock.elapsedRealtime()).coerceAtLeast(1)
                        delay(pause)
                    }
                }
            }
        }
        return START_NOT_STICKY
    }

    private fun dp(n: Int) = (n * resources.displayMetrics.density).toInt()

    private fun notification(): Notification {
        val open =
            PendingIntent.getActivity(
                this,
                0,
                Intent(this, MainActivity::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        fun action(a: String, id: Int) =
            PendingIntent.getService(
                this,
                id,
                Intent(this, LyricsOverlayService::class.java).setAction(a),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        return NotificationCompat.Builder(this, "overlay")
            .setSmallIcon(R.drawable.ic_flow)
            .setContentTitle("LyricsFlow 悬浮歌词")
            .setContentText(if (locked) "已锁定穿透 · 点击解锁后调整位置" else "拖动左侧移动，横拖右下角调宽")
            .setContentIntent(open)
            .setOngoing(true)
            .setSilent(true)
            .addAction(0, if (locked) "解锁" else "锁定穿透", action(LOCK, 1))
            .addAction(0, "关闭悬浮窗", action(STOP, 2))
            .build()
    }

    private fun notifyState() {
        getSystemService(NotificationManager::class.java).notify(41, notification())
    }

    private fun createWindow() {
        val prefs = getSharedPreferences("overlay-position", 0)
        val maxW = resources.displayMetrics.widthPixels
        params =
            WindowManager.LayoutParams(
                    prefs.getInt("w", dp(310)).coerceIn(minOf(dp(200), maxW), maxW),
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    if (Build.VERSION.SDK_INT >= 26)
                        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                    else @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                        WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                    PixelFormat.TRANSLUCENT,
                )
                .apply {
                    gravity = Gravity.TOP or Gravity.START
                    x = prefs.getInt("x", dp(20)).coerceIn(0, maxW - width)
                    y = constrainY(prefs.getInt("y", dp(180)), 0)
                }
        val move = dragHandle(R.drawable.ic_overlay_move, "拖动悬浮窗", resize = false)
        val actions = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(
                controlIcon(R.drawable.ic_overlay_lock, "锁定并穿透悬浮窗").apply {
                    setOnClickListener { setLocked(true) }
                },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f),
            )
            addView(
                dragHandle(R.drawable.ic_overlay_resize, "调整悬浮窗宽度", resize = true),
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f),
            )
        }
        val original = lyricView(4)
        val translated = lyricView(3).apply { visibility = View.GONE }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(4), dp(6), dp(4), dp(6))
            addView(original, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            addView(
                translated,
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                    .apply { topMargin = dp(2) },
            )
        }
        val window = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            isBaselineAligned = false
            visibility = View.GONE
            setPadding(dp(4), 0, dp(4), 0)
            background = GradientDrawable().apply {
                setColor(OverlayColors.defaultBackground)
                cornerRadius = dp(14).toFloat()
            }
            addView(move, dp(24), ViewGroup.LayoutParams.MATCH_PARENT)
            addView(content, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(actions, dp(32), ViewGroup.LayoutParams.MATCH_PARENT)
            addOnLayoutChangeListener { _, _, top, _, bottom, _, _, _, _ ->
                val y = constrainY(params.y, bottom - top)
                if (y != params.y) {
                    params.y = y
                    updateWindow()
                }
            }
        }
        panel = window
        moveHandle = move
        rightControls = actions
        text = original
        translation = translated
        try {
            wm.addView(window, params)
        } catch (e: Exception) {
            graph.message("悬浮窗创建失败，请检查系统权限")
            stopSelf()
        }
    }

    private fun lyricView(lines: Int) = TextView(this).apply {
        setTextColor(Color.WHITE)
        includeFontPadding = false
        maxLines = lines
        ellipsize = TextUtils.TruncateAt.END
    }

    private fun controlIcon(resId: Int, label: String) = ImageView(this).apply {
        setImageResource(resId)
        scaleType = ImageView.ScaleType.CENTER_INSIDE
        contentDescription = label
        alpha = .75f
    }

    private fun constrainY(y: Int, height: Int) =
        y.coerceIn(0, (resources.displayMetrics.heightPixels - height).coerceAtLeast(0))

    // A drag has no single tap equivalent. Expose each direction as a separate TalkBack action.
    @android.annotation.SuppressLint("ClickableViewAccessibility")
    private fun dragHandle(icon: Int, label: String, resize: Boolean) = controlIcon(icon, label).apply {
        val step = dp(24)
        fun action(name: String, dx: Int = 0, dy: Int = 0) {
            ViewCompat.addAccessibilityAction(this, name) { _, _ ->
                val direction = if (layoutDirection == View.LAYOUT_DIRECTION_RTL && !resize) -1 else 1
                adjustWindow(resize, params.x, params.y, params.width, dx * direction, dy)
                savePosition()
                true
            }
        }
        if (resize) {
            action("加宽", step)
            action("缩窄", -step)
        } else {
            action("左移", -step)
            action("右移", step)
            action("上移", dy = -step)
            action("下移", dy = step)
            ViewCompat.addAccessibilityAction(this, "复位悬浮窗") { _, _ ->
                params.width = minOf(dp(310), resources.displayMetrics.widthPixels)
                adjustWindow(false, dp(20), dp(180), params.width, 0, 0)
                savePosition()
                true
            }
        }

        val slop = ViewConfiguration.get(context).scaledTouchSlop
        var startX = 0f
        var startY = 0f
        var startLeft = 0
        var startTop = 0
        var startWidth = 0
        var dragging = false
        setOnTouchListener { view, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    startX = event.rawX
                    startY = event.rawY
                    startLeft = params.x
                    startTop = params.y
                    startWidth = params.width
                    dragging = false
                }
                MotionEvent.ACTION_MOVE -> {
                    val direction = if (view.layoutDirection == View.LAYOUT_DIRECTION_RTL) -1 else 1
                    val dx = ((event.rawX - startX) * direction).toInt()
                    val dy = (event.rawY - startY).toInt()
                    dragging = dragging || abs(dx) > slop || (!resize && abs(dy) > slop)
                    if (dragging) adjustWindow(resize, startLeft, startTop, startWidth, dx, dy)
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> if (dragging) savePosition()
            }
            true
        }
    }

    private fun adjustWindow(resize: Boolean, left: Int, top: Int, width: Int, dx: Int, dy: Int) {
        val screenWidth = resources.displayMetrics.widthPixels
        if (resize) {
            val maxWidth = (screenWidth - params.x).coerceAtLeast(0)
            params.width = (width + dx).coerceIn(minOf(dp(200), maxWidth), maxWidth)
        } else {
            params.x = (left + dx).coerceIn(0, (screenWidth - params.width).coerceAtLeast(0))
            params.y = constrainY(top + dy, panel?.height ?: 0)
        }
        updateWindow()
    }

    private fun updateWindow() {
        panel?.let { runCatching { wm.updateViewLayout(it, params) } }
    }

    private fun savePosition() {
        getSharedPreferences("overlay-position", 0)
            .edit()
            .putInt("x", params.x)
            .putInt("y", params.y)
            .putInt("w", params.width)
            .apply()
    }

    private fun setLocked(value: Boolean) {
        locked = value
        updateLock()
        graph.overlay(true, locked)
        notifyState()
    }

    private fun updateLock() {
        if (panel == null) return
        val controlVisibility = if (locked) View.GONE else View.VISIBLE
        moveHandle?.visibility = controlVisibility
        rightControls?.visibility = controlVisibility
        params.flags =
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                if (locked) WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE else 0
        val maximum =
            if (Build.VERSION.SDK_INT >= 31)
                getSystemService(android.hardware.input.InputManager::class.java)
                    .maximumObscuringOpacityForTouch
            else .8f
        params.alpha = if (locked) minOf(.75f, maximum) else 1f
        updateWindow()
    }

    private fun render(): Boolean {
        if (!Settings.canDrawOverlays(this)) {
            stopSelf()
            return false
        }
        val s = graph.state.value
        val p = s.playback
        val now = SystemClock.elapsedRealtime()
        if (p.playing) pausedAt = 0 else if (pausedAt == 0L) pausedAt = now
        val hidden =
            !OverlayPolicy.visible(
                p.track != null,
                getSystemService(PowerManager::class.java).isInteractive,
                getSystemService(KeyguardManager::class.java).isKeyguardLocked,
                p.playing,
                pausedAt,
                now,
            )
        if (hidden) {
            panel?.visibility = View.GONE
            return false
        }
        val lyrics = if (p.positionKnown) s.lyrics else null
        val position = p.at(now) - s.delay
        val line = lyrics?.overlayLine(position, s.prefs.overlayTranslation)
        if (line == null) {
            panel?.visibility = View.GONE
            // The next timed line can arrive through the clock alone, without a playback update.
            return p.playing && lyrics?.hasTimedLineAfter(position) == true
        }
        if (styleRaw != s.overlayStyleRaw) {
            styleRaw = s.overlayStyleRaw
            theme =
                styleRaw
                    .takeIf { it.isNotBlank() }
                    ?.let { runCatching { ThemeSpec.from(it, "overlay") }.getOrNull() }
            rendered = null
        }
        val content = line.text
        val signature = OverlayRenderKey(line, line.words.indexOfLast { position >= it.start }, s.prefs, styleRaw)
        if (signature != rendered) {
            rendered = signature
            val lyricColor = OverlayColors.resolve(s.prefs.overlayColor, theme?.original?.color)
            if (moveHandle?.imageTintList?.defaultColor != lyricColor) {
                val tint = ColorStateList.valueOf(lyricColor)
                moveHandle?.imageTintList = tint
                rightControls?.let { controls ->
                    for (i in 0 until controls.childCount) {
                        (controls.getChildAt(i) as ImageView).imageTintList = tint
                    }
                }
            }
            text?.apply {
                visibility = if (content.isBlank()) View.GONE else View.VISIBLE
                val color = lyricColor
                setTextColor(color)
                textSize =
                    if (s.prefs.overlaySizeExplicit) s.prefs.overlaySize
                    else theme?.original?.size ?: s.prefs.overlaySize
                typeface =
                    android.graphics.Typeface.create(
                        theme?.font ?: "sans-serif",
                        android.graphics.Typeface.BOLD,
                    )
                text =
                    if (
                        line.words.isNotEmpty() &&
                            line.words.joinToString("") { it.text } == content
                    ) {
                        android.text.SpannableString(content).apply {
                            var offset = 0
                            line.words.forEach { w ->
                                val end = offset + w.text.length
                                if (position < w.start)
                                    setSpan(
                                        android.text.style.ForegroundColorSpan(
                                            (color and 0x00ffffff) or 0x66000000
                                        ),
                                        offset,
                                        end,
                                        android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE,
                                    )
                                offset = end
                            }
                        }
                    } else content
            }
            translation?.apply {
                text = line.translation
                setTextColor(lyricColor)
                textSize =
                    theme?.translation?.size ?: (s.prefs.overlaySize * .65f).coerceAtLeast(12f)
                visibility =
                    if (s.prefs.overlayTranslation && line.translation.isNotBlank())
                        View.VISIBLE
                    else View.GONE
            }
            (panel?.background as? GradientDrawable)?.setColor(
                theme?.backgroundColor?.toInt() ?: OverlayColors.defaultBackground
            )
        }
        val motion =
            if (!s.prefs.reduced)
                theme?.motion(
                    (position - (line.start ?: position)).coerceAtLeast(0),
                    (line.end ?: position) - (line.start ?: 0),
                ) ?: Motion()
            else Motion()
        text?.apply {
            alpha = motion.opacity
            scaleX = motion.scale
            scaleY = motion.scale
            rotation = motion.rotation
            translationX = motion.x * width
            translationY = motion.y * height
        }
        translation?.alpha = motion.opacity
        panel?.background?.alpha =
            ((s.prefs.overlayAlpha.takeIf { it.isFinite() } ?: .85f).coerceIn(0f, 1f) * 255).toInt()
        panel?.visibility = View.VISIBLE
        return true
    }

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        if (panel != null) {
            val w = resources.displayMetrics.widthPixels
            params.width = params.width.coerceIn(minOf(dp(200), w), w)
            params.x = params.x.coerceIn(0, w - params.width)
            params.y = constrainY(params.y, panel?.height ?: 0)
            updateWindow()
        }
    }

    override fun onDestroy() {
        scope.cancel()
        unregisterReceiver(screenReceiver)
        getSystemService(AppOpsManager::class.java).stopWatchingMode(permissionWatcher)
        panel?.let { runCatching { wm.removeView(it) } }
        panel = null
        graph.overlay(false, false)
        super.onDestroy()
    }
}
