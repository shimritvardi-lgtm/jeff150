package com.jeff.assistant

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.SweepGradient
import android.graphics.drawable.GradientDrawable
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.NoiseSuppressor
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.util.Base64
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.webkit.CookieManager
import android.webkit.WebSettings
import android.widget.FrameLayout
import android.widget.TextView
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import okhttp3.Call
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.util.Locale
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

class JeffOrbWaveView(context: Context) : View(context) {

    @Volatile private var orbState = "connecting"
    @Volatile private var targetLevel = 0f
    private var smoothLevel = 0.14f
    private var phase = 0f
    @Volatile private var speakerDecayMs = 0L
    private var running = false

    private val auraPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val corePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
    }
    private val ribbonPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        xfermode = PorterDuffXfermode(PorterDuff.Mode.ADD)
    }
    private val bloomPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        xfermode = PorterDuffXfermode(PorterDuff.Mode.ADD)
    }
    private val glossPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ripplePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
    }
    private val clipPath = Path()
    private val ribbonPath = Path()
    private val rotMatrix = Matrix()

    init {
        setLayerType(LAYER_TYPE_SOFTWARE, null)
    }

    fun setState(state: String) {
        orbState = state
        if (state == "muted") targetLevel = 0f
        postInvalidateOnAnimation()
    }

    fun setMicLevel(level: Float) {
        if (orbState == "listening") {
            targetLevel = level.coerceIn(0f, 1f)
        }
    }

    fun setSpeakerLevel(level: Float) {
        orbState = "speaking"
        targetLevel = level.coerceIn(0.22f, 1f)
        speakerDecayMs = System.currentTimeMillis() + 360L
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        running = true
        tick()
    }

    override fun onDetachedFromWindow() {
        running = false
        super.onDetachedFromWindow()
    }

    private fun tick() {
        if (!running) return
        if (orbState == "speaking" && System.currentTimeMillis() > speakerDecayMs) {
            targetLevel = 0.16f
        }
        smoothLevel += (targetLevel - smoothLevel) * 0.22f
        val speed = when (orbState) {
            "speaking" -> 0.11f
            "connecting" -> 0.085f
            "listening" -> 0.058f
            else -> 0.018f
        }
        phase += speed
        invalidate()
        postOnAnimation { tick() }
    }

    private data class SiriRibbon(
        val startColor: Int,
        val endColor: Int,
        val freq1: Float,
        val freq2: Float,
        val speed: Float,
        val offset: Float,
        val tiltDeg: Float,
        val thickness: Float
    )

    private val activeRibbons = listOf(
        SiriRibbon(Color.argb(210, 34, 211, 238), Color.argb(165, 56, 189, 248), 1.7f, 2.9f, 1.0f, 0.0f, -14f, 0.35f),
        SiriRibbon(Color.argb(210, 99, 102, 241), Color.argb(165, 129, 140, 248), 2.2f, 3.3f, -1.25f, 1.5f, 18f, 0.33f),
        SiriRibbon(Color.argb(205, 232, 121, 249), Color.argb(165, 244, 114, 182), 1.9f, 3.6f, 1.45f, 3.1f, 6f, 0.29f),
        SiriRibbon(Color.argb(180, 103, 232, 249), Color.argb(150, 192, 132, 252), 2.5f, 1.8f, -0.9f, 4.4f, -9f, 0.25f)
    )

    private val connectingRibbons = listOf(
        SiriRibbon(Color.argb(200, 251, 191, 36), Color.argb(165, 56, 189, 248), 1.8f, 2.6f, 1.15f, 0f, 10f, 0.31f),
        SiriRibbon(Color.argb(190, 56, 189, 248), Color.argb(155, 129, 140, 248), 2.1f, 3.1f, -1.1f, 2.1f, -12f, 0.29f)
    )

    private val mutedRibbons = listOf(
        SiriRibbon(Color.argb(120, 100, 116, 139), Color.argb(85, 148, 163, 184), 1.4f, 2.1f, 0.3f, 0f, 4f, 0.22f),
        SiriRibbon(Color.argb(105, 71, 85, 105), Color.argb(75, 100, 116, 139), 1.6f, 2.3f, -0.25f, 2.0f, -6f, 0.20f)
    )

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width / 2f
        val cy = height / 2f
        val minDim = width.coerceAtMost(height).toFloat()
        if (minDim <= 0f) return

        val isMuted = orbState == "muted"
        val energy = if (isMuted) 0.04f else smoothLevel.coerceIn(0.08f, 1f)
        val r = minDim * 0.34f * (1f + if (isMuted) 0f else energy * 0.055f)

        // 1. Soft Siri iridescent outer aura
        val auraR = r * (1.46f + energy * 0.26f)
        val auraInner = when (orbState) {
            "speaking" -> Color.argb(135, 232, 121, 249)
            "connecting" -> Color.argb(115, 251, 191, 36)
            "muted" -> Color.argb(65, 100, 116, 139)
            else -> Color.argb(125, 56, 189, 248)
        }
        auraPaint.shader = RadialGradient(
            cx,
            cy,
            auraR,
            intArrayOf(auraInner, Color.TRANSPARENT),
            floatArrayOf(0.26f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, cy, auraR, auraPaint)

        // 2. Subtle expanding sonar ripples when active
        if (!isMuted && (orbState == "speaking" || orbState == "listening")) {
            for (rIdx in 0..1) {
                val t = ((phase * 0.18f + rIdx * 0.5f) % 1f)
                val rippleR = r * (1.02f + t * (0.42f + energy * 0.24f))
                val alpha = ((1f - t) * (if (orbState == "speaking") 115f else 80f)).toInt().coerceIn(0, 255)
                ripplePaint.color = if (orbState == "speaking") {
                    Color.argb(alpha, 232, 121, 249)
                } else {
                    Color.argb(alpha, 56, 189, 248)
                }
                ripplePaint.strokeWidth = (minDim * 0.011f).coerceAtLeast(1.5f)
                canvas.drawCircle(cx, cy, rippleR, ripplePaint)
            }
        }

        // 3. Clipped Siri translucent dark-glass sphere + intertwined plasma ribbons
        canvas.save()
        clipPath.reset()
        clipPath.addCircle(cx, cy, r, Path.Direction.CW)
        canvas.clipPath(clipPath)

        corePaint.shader = RadialGradient(
            cx - r * 0.24f,
            cy - r * 0.28f,
            r * 1.15f,
            intArrayOf(Color.parseColor("#141E36"), Color.parseColor("#04060D")),
            floatArrayOf(0f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, cy, r, corePaint)

        val ribbons = when (orbState) {
            "muted" -> mutedRibbons
            "connecting" -> connectingRibbons
            else -> activeRibbons
        }
        val amp = r * when {
            isMuted -> 0.08f
            orbState == "speaking" -> 0.36f + energy * 0.24f
            orbState == "listening" -> 0.22f + energy * 0.32f
            else -> 0.22f
        }
        val steps = 36
        for (rib in ribbons) {
            canvas.save()
            val tilt = rib.tiltDeg + (sin(phase * 0.35f + rib.offset) * 9f)
            canvas.rotate(tilt, cx, cy)
            ribbonPaint.shader = LinearGradient(
                cx - r,
                cy - amp,
                cx + r,
                cy + amp,
                rib.startColor,
                rib.endColor,
                Shader.TileMode.CLAMP
            )
            ribbonPath.reset()
            for (i in 0..steps) {
                val u = i.toFloat() / steps
                val px = cx + (u * 2f - 1f) * r * 1.15f
                val env = sin(u * PI.toFloat())
                val w = sin(u * PI.toFloat() * rib.freq1 + phase * rib.speed + rib.offset) * 0.65f +
                    cos(u * PI.toFloat() * rib.freq2 - phase * rib.speed * 1.3f + rib.offset) * 0.35f
                val py = cy + w * amp * env - r * rib.thickness * (0.45f + 0.55f * env)
                if (i == 0) ribbonPath.moveTo(px, py) else ribbonPath.lineTo(px, py)
            }
            for (i in steps downTo 0) {
                val u = i.toFloat() / steps
                val px = cx + (u * 2f - 1f) * r * 1.15f
                val env = sin(u * PI.toFloat())
                val w = sin(u * PI.toFloat() * rib.freq1 + phase * rib.speed + rib.offset + 0.7f) * 0.55f +
                    cos(u * PI.toFloat() * rib.freq2 - phase * rib.speed * 1.1f + rib.offset) * 0.45f
                val py = cy + w * amp * env + r * rib.thickness * (0.45f + 0.55f * env)
                ribbonPath.lineTo(px, py)
            }
            ribbonPath.close()
            canvas.drawPath(ribbonPath, ribbonPaint)
            canvas.restore()
        }

        // Luminous center core bloom
        val bloomColor = when {
            isMuted -> Color.argb(45, 148, 163, 184)
            orbState == "speaking" -> Color.argb(105, 255, 255, 255)
            else -> Color.argb(72, 186, 230, 253)
        }
        bloomPaint.shader = RadialGradient(
            cx,
            cy,
            r * 0.72f,
            intArrayOf(bloomColor, Color.TRANSPARENT),
            floatArrayOf(0f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, cy, r * 0.72f, bloomPaint)

        // Top-left glossy curved glass highlight
        glossPaint.shader = RadialGradient(
            cx - r * 0.34f,
            cy - r * 0.38f,
            r * 0.78f,
            intArrayOf(Color.argb(92, 255, 255, 255), Color.argb(18, 255, 255, 255), Color.TRANSPARENT),
            floatArrayOf(0f, 0.45f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, cy, r, glossPaint)
        canvas.restore()

        // 4. Rotating Siri iridescent glass rim
        val sweepColors = when (orbState) {
            "connecting" -> intArrayOf(
                Color.parseColor("#FBBF24"),
                Color.parseColor("#38BDF8"),
                Color.parseColor("#FBBF24")
            )
            "muted" -> intArrayOf(
                Color.parseColor("#475569"),
                Color.parseColor("#94A3B8"),
                Color.parseColor("#475569")
            )
            else -> intArrayOf(
                Color.parseColor("#22D3EE"),
                Color.parseColor("#818CF8"),
                Color.parseColor("#E879F9"),
                Color.parseColor("#F472B6"),
                Color.parseColor("#22D3EE")
            )
        }
        val sweep = SweepGradient(cx, cy, sweepColors, null)
        rotMatrix.setRotate((phase * 38f) % 360f, cx, cy)
        sweep.setLocalMatrix(rotMatrix)
        rimPaint.shader = sweep
        rimPaint.strokeWidth = (minDim * 0.015f).coerceAtLeast(2f)
        canvas.drawCircle(cx, cy, r, rimPaint)
    }
}

class JeffOverlayService : Service() {

    private var windowManager: WindowManager? = null
    private var containerView: FrameLayout? = null
    private var orbWaveView: JeffOrbWaveView? = null
    private var layoutParams: WindowManager.LayoutParams? = null
    private val mainHandler = Handler(Looper.getMainLooper())

    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .pingInterval(20, TimeUnit.SECONDS)
        .followRedirects(false)
        .protocols(listOf(Protocol.HTTP_1_1))
        .build()

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .followRedirects(false)
        .build()

    private val streamClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .followRedirects(false)
        .build()

    private var webSocket: WebSocket? = null
    @Volatile private var wsConnectedBeforeFailure = false
    @Volatile private var httpSessionId: String? = null
    private val isHttpActive = AtomicBoolean(false)
    private val httpOutQueue = ConcurrentLinkedQueue<String>()
    private var httpSenderThread: Thread? = null
    private var httpStreamThread: Thread? = null
    @Volatile private var httpStreamCall: Call? = null
    @Volatile private var isServiceDestroyed = false

    private var audioRecord: AudioRecord? = null
    private var audioTrack: AudioTrack? = null
    private var acousticEchoCanceler: AcousticEchoCanceler? = null
    private var noiseSuppressor: NoiseSuppressor? = null
    private var recordThread: Thread? = null
    private val isRecording = AtomicBoolean(false)
    private val isMuted = AtomicBoolean(false)
    private var tts: TextToSpeech? = null
    private var ttsReady = false

    private var currentPackage = "com.android.launcher"
    private var isCapturingFrame = false
    @Volatile private var lastSpeakerOutputMs = 0L

    private val contextRefreshReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            sendCurrentContextUpdate()
        }
    }

    private fun isLiveConnected(): Boolean {
        return webSocket != null || (httpSessionId != null && isHttpActive.get())
    }

    private fun sendLiveJson(jsonStr: String) {
        if (httpSessionId != null && isHttpActive.get()) {
            if (httpOutQueue.size > 48) {
                httpOutQueue.poll()
            }
            httpOutQueue.offer(jsonStr)
        } else {
            webSocket?.send(jsonStr)
        }
    }

    private fun getBrowserUserAgent(): String {
        return try {
            WebSettings.getDefaultUserAgent(this).replace("; wv", "")
        } catch (_: Exception) {
            "Mozilla/5.0 (Linux; Android 13; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"
        }
    }

    private fun getCookieHeader(): String? {
        return try {
            val cm = CookieManager.getInstance()
            cm.flush()
            val c1 = cm.getCookie(BuildConfig.JEFF_WEB_URL)
            val c2 = cm.getCookie(BuildConfig.JEFF_WEB_URL + "/ws/jeff")
            val merged = listOfNotNull(c1, c2)
                .flatMap { it.split(";") }
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .distinct()
                .joinToString("; ")
            merged.ifBlank { null }
        } catch (_: Exception) {
            null
        }
    }

    private val frameRunnable = object : Runnable {
        override fun run() {
            if (isLiveConnected()) {
                val pkg = resolveActivePackage()
                if (!JeffPrefs.isScreenPrivacyLocked(this@JeffOverlayService) &&
                    JeffPrefs.isAppAllowed(this@JeffOverlayService, pkg) &&
                    !isCapturingFrame
                ) {
                    val acc = JeffAccessibilityService.instance
                    if (acc != null) {
                        isCapturingFrame = true
                        acc.captureScreenBase64 { b64 ->
                            isCapturingFrame = false
                            if (!b64.isNullOrEmpty() &&
                                !JeffPrefs.isScreenPrivacyLocked(this@JeffOverlayService) &&
                                JeffPrefs.isAppAllowed(this@JeffOverlayService, resolveActivePackage())
                            ) {
                                val frameJson = JSONObject().apply {
                                    put("type", "video")
                                    put("data", "data:image/jpeg;base64," + b64)
                                }.toString()
                                sendLiveJson(frameJson)
                            }
                        }
                    }
                }
                mainHandler.postDelayed(this, 1200L)
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        if (!startOverlayForeground()) {
            stopSelf()
            return
        }
        sendBroadcast(Intent(JeffWakeWordService.ACTION_OVERLAY_OPENED).setPackage(packageName))
        ContextCompat.registerReceiver(
            this,
            contextRefreshReceiver,
            IntentFilter(ACTION_CONTEXT_REFRESH),
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        initTts()
        createOrbWindow()
        connectAndStartVoice()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        intent?.getStringExtra("active_package")?.let {
            if (it.isNotBlank()) currentPackage = it
        }
        sendCurrentContextUpdate()
        return START_NOT_STICKY
    }

    private fun resolveActivePackage(): String {
        val accPkg = JeffAccessibilityService.currentPackage
        return if (accPkg.isNotBlank()) accPkg else currentPackage
    }

    private fun sendCurrentContextUpdate() {
        if (!isLiveConnected()) return
        val pkg = resolveActivePackage()
        val label = JeffPrefs.getAppLabel(this, pkg)
        val locked = JeffPrefs.isScreenPrivacyLocked(this)
        val canSee = !locked && JeffPrefs.isAppAllowed(this, pkg)
        val callsAllowed = JeffPrefs.isCallsAllowed(this)
        val ctxJson = JSONObject().apply {
            put("type", "context")
            put("activeApp", pkg)
            put("appLabel", label)
            put("canSeeScreen", canSee)
            put("screenLocked", locked)
            put("callsAllowed", callsAllowed)
            put("screenSource", if (canSee) "external-screen" else "none")
        }.toString()
        sendLiveJson(ctxJson)
    }

    private fun startOverlayForeground(): Boolean {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED
        ) {
            return false
        }
        val channelId = "jeff_overlay_channel"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                channelId,
                "שיחה קולית עם ג'ף",
                NotificationManager.IMPORTANCE_LOW
            )
            getSystemService(NotificationManager::class.java)
                .createNotificationChannel(channel)
        }
        val notification: Notification = NotificationCompat.Builder(this, channelId)
            .setContentTitle("ג'ף — שיחה פרטית")
            .setContentText("המיקרופון פעיל רק בזמן שהעיגול פתוח")
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setOngoing(true)
            .build()
        return try {
            ServiceCompat.startForeground(
                this,
                102,
                notification,
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
                } else {
                    0
                }
            )
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun initTts() {
        tts = TextToSpeech(this) { status ->
            if (status == TextToSpeech.SUCCESS) {
                tts?.language = Locale("he", "IL")
                ttsReady = true
            }
        }
    }

    private fun speakFallback(text: String) {
        mainHandler.post {
            if (ttsReady) {
                tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "jeff_msg")
            }
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun createOrbWindow() {
        if (containerView != null) return
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        val density = resources.displayMetrics.density
        val boxPx = (108 * density).toInt()
        val closePx = (22 * density).toInt()

        val root = FrameLayout(this)

        val orb = JeffOrbWaveView(this).apply {
            setState("connecting")
            setSpeakerLevel(0.58f)
        }
        orbWaveView = orb
        root.addView(
            orb,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )

        val closeBtn = TextView(this).apply {
            text = "×"
            setTextColor(Color.WHITE)
            textSize = 13f
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#D90F172A"))
                setStroke(2, Color.parseColor("#64748B"))
            }
            setOnClickListener { stopSelf() }
        }
        val closeLp = FrameLayout.LayoutParams(closePx, closePx, Gravity.TOP or Gravity.END).apply {
            topMargin = (6 * density).toInt()
            marginEnd = (6 * density).toInt()
        }
        root.addView(closeBtn, closeLp)

        val params = WindowManager.LayoutParams(
            boxPx,
            boxPx,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            x = 0
            y = (72 * density).toInt()
        }
        layoutParams = params

        var startX = 0
        var startY = 0
        var touchX = 0f
        var touchY = 0f
        var moved = false

        orb.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    startX = params.x
                    startY = params.y
                    touchX = event.rawX
                    touchY = event.rawY
                    moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - touchX).toInt()
                    val dy = (event.rawY - touchY).toInt()
                    if (abs(dx) > 12 || abs(dy) > 12) moved = true
                    if (moved) {
                        params.x = startX + dx
                        params.y = startY - dy
                        windowManager?.updateViewLayout(root, params)
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved) {
                        onOrbTapped()
                    }
                    true
                }
                else -> false
            }
        }

        containerView = root
        windowManager?.addView(root, params)
    }

    private fun onOrbTapped() {
        if (!isLiveConnected()) {
            connectAndStartVoice()
            return
        }
        val nextMute = !isMuted.get()
        isMuted.set(nextMute)
        orbWaveView?.setState(if (nextMute) "muted" else "listening")
    }

    private fun computePcmRms(buf: ByteArray, length: Int): Float {
        if (length < 2) return 0f
        var sumSq = 0.0
        var i = 0
        while (i + 1 < length) {
            val lo = buf[i].toInt() and 0xFF
            val hi = buf[i + 1].toInt()
            val sample = (hi shl 8) or lo
            val norm = sample / 32768.0
            sumSq += norm * norm
            i += 2
        }
        val count = (length / 2).coerceAtLeast(1)
        return sqrt(sumSq / count).toFloat()
    }

    private fun buildStartPayloadJson(): JSONObject {
        val pkg = resolveActivePackage()
        val label = JeffPrefs.getAppLabel(this@JeffOverlayService, pkg)
        val locked = JeffPrefs.isScreenPrivacyLocked(this@JeffOverlayService)
        val canSee = !locked && JeffPrefs.isAppAllowed(this@JeffOverlayService, pkg)
        val callsAllowed = JeffPrefs.isCallsAllowed(this@JeffOverlayService)
        return JSONObject().apply {
            put("type", "start")
            put("activeApp", pkg)
            put("appLabel", label)
            put("canSeeScreen", canSee)
            put("screenLocked", locked)
            put("callsAllowed", callsAllowed)
            put("screenSource", if (canSee) "external-screen" else "none")
            put("voiceName", JeffPrefs.getVoiceName(this@JeffOverlayService))
        }
    }

    private fun handleServerMessage(text: String) {
        try {
            val msg = JSONObject(text)
            when (msg.optString("type")) {
                "ping" -> Unit
                "ready" -> {
                    wsConnectedBeforeFailure = true
                    orbWaveView?.setState("listening")
                    startMicCapture()
                    mainHandler.removeCallbacks(frameRunnable)
                    mainHandler.postDelayed(frameRunnable, 600L)
                }
                "audio" -> {
                    val b64 = msg.optString("data")
                    if (b64.isNotEmpty()) {
                        val pcm = Base64.decode(b64, Base64.DEFAULT)
                        val evenLen = pcm.size - (pcm.size % 2)
                        if (evenLen > 0) {
                            lastSpeakerOutputMs = System.currentTimeMillis()
                            audioTrack?.write(pcm, 0, evenLen)
                            val rms = computePcmRms(pcm, evenLen)
                            orbWaveView?.setSpeakerLevel((rms * 4.8f).coerceIn(0.22f, 1f))
                        }
                    }
                }
                "visionCommand" -> {
                    val allowed = msg.optBoolean("canSeeScreen", false)
                    if (!JeffPrefs.isScreenPrivacyLocked(this@JeffOverlayService)) {
                        val pkg = resolveActivePackage()
                        JeffPrefs.setAppAllowed(this@JeffOverlayService, pkg, allowed)
                    }
                    sendCurrentContextUpdate()
                }
                "openApp" -> {
                    val appName = msg.optString("appName", "")
                    if (appName.isNotBlank()) {
                        mainHandler.post {
                            val launched = JeffPrefs.findAndLaunchApp(this@JeffOverlayService, appName)
                            if (!launched) {
                                speakFallback("לא מצאתי את האפליקציה " + appName + " במכשיר")
                            }
                        }
                    }
                }
                "goHome" -> {
                    mainHandler.post {
                        JeffPrefs.goHome(this@JeffOverlayService)
                    }
                }
                "setAlarm" -> {
                    val hour = msg.optInt("hour", -1)
                    val minute = msg.optInt("minute", 0)
                    val label = msg.optString("label", "")
                    if (hour in 0..23 && minute in 0..59) {
                        mainHandler.post {
                            val ok = JeffPrefs.setAlarm(this@JeffOverlayService, hour, minute, label)
                            if (!ok) {
                                speakFallback("לא הצלחתי לפתוח את אפליקציית השעון במכשיר")
                            }
                        }
                    }
                }
                "callContact" -> {
                    val contactName = msg.optString("contactName", "")
                    if (contactName.isNotBlank()) {
                        mainHandler.post {
                            val res = JeffPrefs.callContact(this@JeffOverlayService, contactName)
                            if (res == "DENIED_SETTING") {
                                speakFallback("הרשאת שיחות כבויה בהגדרות של ג'ף")
                            } else if (res == "NO_CONTACTS_PERMISSION") {
                                speakFallback("חסרה הרשאת אנשי קשר בהגדרות הטלפון")
                            } else if (res == "NOT_FOUND") {
                                speakFallback("לא מצאתי את " + contactName + " באנשי הקשר")
                            }
                        }
                    }
                }
                "openWebsite" -> {
                    val targetUrl = msg.optString("url", "").trim()
                    if (targetUrl.isNotEmpty()) {
                        mainHandler.post {
                            val opened = JeffPrefs.openWebsite(this@JeffOverlayService, targetUrl)
                            if (!opened) {
                                speakFallback("לא הצלחתי לפתוח את הדפדפן במכשיר")
                            }
                        }
                    }
                }
                "interrupted", "turnComplete" -> {
                    if (msg.optString("type") == "interrupted") {
                        try {
                            audioTrack?.pause()
                            audioTrack?.flush()
                            audioTrack?.play()
                        } catch (_: Exception) {
                            // ignore
                        }
                    }
                    orbWaveView?.setState(if (isMuted.get()) "muted" else "listening")
                }
                "error" -> {
                    speakFallback(msg.optString("message", "אירעה שגיאה בחיבור לג'ף"))
                    orbWaveView?.setState("muted")
                }
            }
        } catch (_: Exception) {
            // ignore malformed message
        }
    }

    private fun connectAndStartVoice() {
        stopVoiceStreaming()
        wsConnectedBeforeFailure = false
        orbWaveView?.setState("connecting")
        initAudioTrack()

        val ua = getBrowserUserAgent()
        val cookie = getCookieHeader()
        val reqBuilder = Request.Builder()
            .url(BuildConfig.JEFF_WS_URL)
            .addHeader("Origin", BuildConfig.JEFF_WEB_URL)
            .addHeader("User-Agent", ua)

        if (!cookie.isNullOrBlank()) {
            reqBuilder.addHeader("Cookie", cookie)
        }

        webSocket = client.newWebSocket(reqBuilder.build(), object : WebSocketListener() {
            override fun onOpen(ws: WebSocket, response: Response) {
                if (ws !== webSocket) return
                ws.send(buildStartPayloadJson().toString())
            }

            override fun onMessage(ws: WebSocket, text: String) {
                if (ws !== webSocket) return
                handleServerMessage(text)
            }

            override fun onFailure(ws: WebSocket, t: Throwable, response: Response?) {
                if (ws !== webSocket) return
                webSocket = null
                if (!wsConnectedBeforeFailure && !isServiceDestroyed) {
                    connectViaHttpsFallback()
                    return
                }
                stopMicOnly()
                orbWaveView?.setState("muted")
                if (!isServiceDestroyed) {
                    val code = response?.code ?: 0
                    if (code == 302 || code == 401 || code == 403) {
                        speakFallback("יש לפתוח את אפליקציית ג'ף פעם אחת ולהתחבר לחשבון")
                    } else {
                        speakFallback("חיבור השמע נקטע, הקש על העיגול להתחברות מחדש")
                    }
                }
            }

            override fun onClosed(ws: WebSocket, code: Int, reason: String) {
                if (ws !== webSocket) return
                webSocket = null
                stopMicOnly()
            }
        })
    }

    private fun connectViaHttpsFallback() {
        if (isServiceDestroyed) return
        Thread {
            val jsonMedia = "application/json; charset=utf-8".toMediaType()
            val ua = getBrowserUserAgent()
            val cookie = getCookieHeader()
            try {
                val startBody = buildStartPayloadJson().toString().toRequestBody(jsonMedia)
                val openReq = Request.Builder()
                    .url(BuildConfig.JEFF_WEB_URL + "/api/jeff/live/open")
                    .post(startBody)
                    .addHeader("Origin", BuildConfig.JEFF_WEB_URL)
                    .addHeader("User-Agent", ua)
                if (!cookie.isNullOrBlank()) {
                    openReq.addHeader("Cookie", cookie)
                }

                var openedSessionId: String? = null
                var openCode = 0
                httpClient.newCall(openReq.build()).execute().use { resp ->
                    openCode = resp.code
                    if (resp.code in 200..299) {
                        val bodyStr = resp.body?.string().orEmpty()
                        val obj = JSONObject(bodyStr)
                        if (obj.optBoolean("ok", false)) {
                            openedSessionId = obj.optString("sessionId", "").ifBlank { null }
                        }
                    }
                }

                if (isServiceDestroyed) return@Thread

                if (openedSessionId == null) {
                    mainHandler.post {
                        stopMicOnly()
                        orbWaveView?.setState("muted")
                        if (openCode in 300..399 || openCode == 401 || openCode == 403) {
                            speakFallback("יש לפתוח את אפליקציית ג'ף פעם אחת ולהתחבר לחשבון")
                        } else {
                            speakFallback("אין חיבור יציב לשרת כרגע, נסה שוב")
                        }
                    }
                    return@Thread
                }

                val sid = openedSessionId!!
                httpSessionId = sid
                isHttpActive.set(true)

                // Start HTTP batch sender thread for audio/video/context frames
                httpSenderThread = Thread {
                    while (isHttpActive.get() && !isServiceDestroyed) {
                        if (httpOutQueue.isEmpty()) {
                            try {
                                Thread.sleep(45L)
                            } catch (_: InterruptedException) {
                                break
                            }
                            continue
                        }
                        val batch = JSONArray()
                        var count = 0
                        while (count < 16) {
                            val item = httpOutQueue.poll() ?: break
                            try {
                                batch.put(JSONObject(item))
                                count++
                            } catch (_: Exception) {
                                // ignore invalid queued frame
                            }
                        }
                        if (batch.length() > 0) {
                            try {
                                val sendPayload = JSONObject().apply {
                                    put("sessionId", sid)
                                    put("messages", batch)
                                }.toString().toRequestBody(jsonMedia)
                                val sendReq = Request.Builder()
                                    .url(BuildConfig.JEFF_WEB_URL + "/api/jeff/live/send")
                                    .post(sendPayload)
                                    .addHeader("User-Agent", ua)
                                if (!cookie.isNullOrBlank()) {
                                    sendReq.addHeader("Cookie", cookie)
                                }
                                httpClient.newCall(sendReq.build()).execute().close()
                            } catch (_: Exception) {
                                // transient send failure ignored while stream active
                            }
                        }
                    }
                }.apply { start() }

                // Open persistent HTTPS NDJSON stream for server events & audio
                val streamReq = Request.Builder()
                    .url(BuildConfig.JEFF_WEB_URL + "/api/jeff/live/stream?sessionId=" + sid)
                    .get()
                    .addHeader("User-Agent", ua)
                if (!cookie.isNullOrBlank()) {
                    streamReq.addHeader("Cookie", cookie)
                }
                val call = streamClient.newCall(streamReq.build())
                httpStreamCall = call
                call.execute().use { resp ->
                    if (!resp.isSuccessful || resp.body == null) {
                        if (!isServiceDestroyed && isHttpActive.get()) {
                            mainHandler.post {
                                orbWaveView?.setState("muted")
                                if (resp.code in 300..399 || resp.code == 401 || resp.code == 403) {
                                    speakFallback("יש לפתוח את אפליקציית ג'ף פעם אחת ולהתחבר לחשבון")
                                } else {
                                    speakFallback("חיבור השמע נקטע, הקש על העיגול להתחברות מחדש")
                                }
                            }
                        }
                        return@use
                    }
                    val reader = BufferedReader(InputStreamReader(resp.body!!.byteStream()))
                    while (isHttpActive.get() && !isServiceDestroyed) {
                        val line = reader.readLine() ?: break
                        if (line.isNotBlank()) {
                            handleServerMessage(line)
                        }
                    }
                }
            } catch (_: Exception) {
                if (!isServiceDestroyed && isHttpActive.get()) {
                    mainHandler.post {
                        orbWaveView?.setState("muted")
                        speakFallback("חיבור השמע נקטע, הקש על העיגול להתחברות מחדש")
                    }
                }
            } finally {
                isHttpActive.set(false)
                httpSessionId = null
                stopMicOnly()
            }
        }.also {
            httpStreamThread = it
            it.start()
        }
    }

    private fun initAudioTrack() {
        val sampleRate = 24000
        val minBuf = AudioTrack.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(4096)

        audioTrack = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(sampleRate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setBufferSizeInBytes(minBuf * 4)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build().apply {
                play()
            }
    }

    @SuppressLint("MissingPermission")
    private fun startMicCapture() {
        if (isRecording.get()) return
        val sampleRate = 16000
        val minBuf = AudioRecord.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(4096)

        var recorder = AudioRecord(
            MediaRecorder.AudioSource.VOICE_RECOGNITION,
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            minBuf * 2
        )
        if (recorder.state != AudioRecord.STATE_INITIALIZED) {
            recorder.release()
            recorder = AudioRecord(
                MediaRecorder.AudioSource.MIC,
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                minBuf * 2
            )
            if (recorder.state != AudioRecord.STATE_INITIALIZED) {
                recorder.release()
                return
            }
        }

        audioRecord = recorder
        try {
            if (NoiseSuppressor.isAvailable()) {
                noiseSuppressor = NoiseSuppressor.create(recorder.audioSessionId)?.apply {
                    enabled = true
                }
            }
        } catch (_: Exception) {
            // ignore optional audiofx
        }
        try {
            if (AcousticEchoCanceler.isAvailable()) {
                acousticEchoCanceler = AcousticEchoCanceler.create(recorder.audioSessionId)?.apply {
                    enabled = true
                }
            }
        } catch (_: Exception) {
            // ignore optional audiofx
        }

        isRecording.set(true)
        recorder.startRecording()

        recordThread = Thread {
            val buf = ByteArray(1024)
            val filteredBuf = ByteArray(1024)
            val silentBuf = ByteArray(1024)
            val silentB64 = Base64.encodeToString(silentBuf, 0, silentBuf.size, Base64.NO_WRAP)

            var prevIn = 0f
            var prevHp = 0f
            var noiseFloor = 0.008f
            var primaryVoiceRms = 0.055f
            var consecutiveSpeechFrames = 0
            var hangoverFrames = 0
            var pendingPre1: String? = null
            var pendingPre2: String? = null

            while (isRecording.get()) {
                val read = recorder.read(buf, 0, buf.size)
                if (read > 1 && !isMuted.get()) {
                    val evenLen = read - (read % 2)
                    var sumSq = 0.0
                    var i = 0
                    while (i < evenLen) {
                        val lo = buf[i].toInt() and 0xFF
                        val hi = buf[i + 1].toInt()
                        val rawSample = ((hi shl 8) or lo).toFloat() / 32768f

                        // Gentle sub-80Hz rumble/DC filter preserving full human voice warmth
                        val hp = 0.97f * (prevHp + rawSample - prevIn)
                        prevIn = rawSample
                        prevHp = hp

                        sumSq += hp * hp
                        val outInt = (hp * 32767f).toInt().coerceIn(-32768, 32767)
                        filteredBuf[i] = (outInt and 0xFF).toByte()
                        filteredBuf[i + 1] = ((outInt shr 8) and 0xFF).toByte()
                        i += 2
                    }

                    val count = (evenLen / 2).coerceAtLeast(1)
                    val rms = sqrt(sumSq / count).toFloat()

                    val isJeffSpeakingRecently = (System.currentTimeMillis() - lastSpeakerOutputMs) < 750L
                    if (hangoverFrames == 0 && consecutiveSpeechFrames < 3 && rms < 0.045f) {
                        val nfAlpha = if (rms > noiseFloor) 0.06f else 0.03f
                        noiseFloor = (noiseFloor * (1f - nfAlpha) + rms * nfAlpha).coerceIn(0.004f, 0.032f)
                    }

                    val baseThreshold = maxOf(0.018f, noiseFloor * 2.35f, primaryVoiceRms * 0.36f)
                        .coerceIn(0.018f, 0.068f)
                    val enterThreshold = if (isJeffSpeakingRecently) baseThreshold * 1.45f else baseThreshold
                    val activeThreshold = if (hangoverFrames > 0) enterThreshold * 0.72f else enterThreshold
                    val requiredFrames = if (isJeffSpeakingRecently) 4 else 3

                    val frameB64 = Base64.encodeToString(filteredBuf, 0, evenLen, Base64.NO_WRAP)

                    if (rms >= activeThreshold) {
                        consecutiveSpeechFrames++
                        if (hangoverFrames > 0 || consecutiveSpeechFrames >= requiredFrames) {
                            hangoverFrames = 15
                            if (rms > enterThreshold * 1.25f) {
                                primaryVoiceRms = (primaryVoiceRms * 0.92f + rms * 0.08f).coerceIn(0.040f, 0.18f)
                            }
                            pendingPre1?.let { pre ->
                                val prePayload = JSONObject().apply {
                                    put("type", "audio")
                                    put("data", pre)
                                }.toString()
                                sendLiveJson(prePayload)
                                pendingPre1 = null
                            }
                            pendingPre2?.let { pre ->
                                val prePayload = JSONObject().apply {
                                    put("type", "audio")
                                    put("data", pre)
                                }.toString()
                                sendLiveJson(prePayload)
                                pendingPre2 = null
                            }
                            orbWaveView?.setMicLevel((rms * 7.5f).coerceIn(0f, 1f))
                            val payload = JSONObject().apply {
                                put("type", "audio")
                                put("data", frameB64)
                            }.toString()
                            sendLiveJson(payload)
                        } else {
                            // Hold brief pre-speech frames to filter distant background chatter & clicks
                            pendingPre1 = pendingPre2
                            pendingPre2 = frameB64
                            orbWaveView?.setMicLevel(0f)
                            val payload = JSONObject().apply {
                                put("type", "audio")
                                put("data", silentB64)
                            }.toString()
                            sendLiveJson(payload)
                        }
                    } else {
                        consecutiveSpeechFrames = 0
                        pendingPre1 = null
                        pendingPre2 = null
                        if (hangoverFrames > 0) {
                            hangoverFrames--
                            orbWaveView?.setMicLevel((rms * 6.0f).coerceIn(0f, 1f))
                            val payload = JSONObject().apply {
                                put("type", "audio")
                                put("data", frameB64)
                            }.toString()
                            sendLiveJson(payload)
                        } else {
                            orbWaveView?.setMicLevel(0f)
                            val payload = JSONObject().apply {
                                put("type", "audio")
                                put("data", silentB64)
                            }.toString()
                            sendLiveJson(payload)
                        }
                    }
                } else if (isMuted.get()) {
                    consecutiveSpeechFrames = 0
                    hangoverFrames = 0
                    pendingPre1 = null
                    pendingPre2 = null
                    orbWaveView?.setMicLevel(0f)
                }
            }
        }.apply { start() }
    }

    private fun stopMicOnly() {
        isRecording.set(false)
        try {
            recordThread?.join(250)
        } catch (_: Exception) {
            // ignore
        }
        recordThread = null
        try {
            noiseSuppressor?.release()
        } catch (_: Exception) {
            // ignore
        }
        noiseSuppressor = null
        try {
            acousticEchoCanceler?.release()
        } catch (_: Exception) {
            // ignore
        }
        acousticEchoCanceler = null
        try {
            audioRecord?.stop()
        } catch (_: Exception) {
            // ignore
        }
        audioRecord?.release()
        audioRecord = null
    }

    private fun stopVoiceStreaming() {
        mainHandler.removeCallbacks(frameRunnable)
        stopMicOnly()
        val prevWs = webSocket
        webSocket = null
        try {
            prevWs?.close(1000, "closed")
        } catch (_: Exception) {
            // ignore
        }

        val closingSid = httpSessionId
        isHttpActive.set(false)
        httpSessionId = null
        httpOutQueue.clear()
        try {
            httpStreamCall?.cancel()
        } catch (_: Exception) {
            // ignore
        }
        httpStreamCall = null
        if (!closingSid.isNullOrBlank()) {
            val ua = getBrowserUserAgent()
            val cookie = getCookieHeader()
            Thread {
                try {
                    val body = JSONObject().apply { put("sessionId", closingSid) }
                        .toString()
                        .toRequestBody("application/json; charset=utf-8".toMediaType())
                    val req = Request.Builder()
                        .url(BuildConfig.JEFF_WEB_URL + "/api/jeff/live/close")
                        .post(body)
                        .addHeader("User-Agent", ua)
                    if (!cookie.isNullOrBlank()) {
                        req.addHeader("Cookie", cookie)
                    }
                    httpClient.newCall(req.build()).execute().close()
                } catch (_: Exception) {
                    // ignore
                }
            }.start()
        }

        try {
            audioTrack?.stop()
        } catch (_: Exception) {
            // ignore
        }
        audioTrack?.release()
        audioTrack = null
    }

    override fun onDestroy() {
        isServiceDestroyed = true
        stopVoiceStreaming()
        try {
            unregisterReceiver(contextRefreshReceiver)
        } catch (_: Exception) {
            // ignore
        }
        tts?.stop()
        tts?.shutdown()
        tts = null
        containerView?.let {
            try {
                windowManager?.removeView(it)
            } catch (_: Exception) {
                // ignore
            }
        }
        containerView = null
        orbWaveView = null
        sendBroadcast(Intent(JeffWakeWordService.ACTION_OVERLAY_CLOSED).setPackage(packageName))
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val ACTION_CONTEXT_REFRESH = "com.jeff.assistant.CONTEXT_REFRESH"
    }
}
