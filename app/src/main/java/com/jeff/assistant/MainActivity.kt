package com.jeff.assistant

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.webkit.CookieManager
import android.webkit.PermissionRequest
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

class MainActivity : AppCompatActivity() {

    private var homeScrollView: ScrollView? = null
    private var settingsScrollView: ScrollView? = null
    private var webContainer: LinearLayout? = null
    private var webView: WebView? = null

    private var appsListContainer: LinearLayout? = null
    private var accessibilityStatusText: TextView? = null
    private var homeMicStatus: TextView? = null
    private var homeOverlayStatus: TextView? = null
    private var homeAccStatus: TextView? = null
    private var serverStatusText: TextView? = null
    private var serverActionBtn: Button? = null

    private var searchInput: EditText? = null
    private var homeTabBtn: Button? = null
    private var appsTabBtn: Button? = null
    private var overlayBtn: Button? = null

    private var activeTab = "home"
    private var installedApps: List<InstalledAppInfo> = emptyList()
    private var webLoadedOnce = false

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .followRedirects(false)
        .build()

    private val permissionsLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { results ->
            if (results[Manifest.permission.RECORD_AUDIO] == true &&
                JeffPrefs.isBackgroundWakeEnabled(this)
            ) {
                startBackgroundWakeService()
            }
            refreshStatusIndicators()
        }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // If summoned as device assistant, show the floating orb over current screen and return
        if (intent?.action == Intent.ACTION_ASSIST) {
            if (Settings.canDrawOverlays(this)) {
                try {
                    ContextCompat.startForegroundService(
                        this,
                        Intent(this, JeffOverlayService::class.java)
                    )
                } catch (_: Exception) {
                    // ignore
                }
            }
            finish()
            return
        }

        val density = resources.displayMetrics.density
        val pad = (12 * density).toInt()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            fitsSystemWindows = true
            setBackgroundColor(Color.parseColor("#05070C"))
        }

        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Color.parseColor("#0B0F1A"))
            setPadding(pad, (10 * density).toInt(), pad, (10 * density).toInt())
        }

        val title = TextView(this).apply {
            text = "ג'ף"
            setTextColor(Color.WHITE)
            textSize = 20f
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }

        val btnHomeTab = Button(this).apply {
            text = "ראשי"
            textSize = 12f
            isAllCaps = false
            setPadding((12 * density).toInt(), 0, (12 * density).toInt(), 0)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                (36 * density).toInt()
            ).apply {
                marginEnd = (6 * density).toInt()
            }
            setOnClickListener { switchTab("home") }
        }
        homeTabBtn = btnHomeTab

        val btnAppsTab = Button(this).apply {
            text = "אפליקציות"
            textSize = 12f
            isAllCaps = false
            setPadding((12 * density).toInt(), 0, (12 * density).toInt(), 0)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                (36 * density).toInt()
            ).apply {
                marginEnd = (6 * density).toInt()
            }
            setOnClickListener { switchTab("apps") }
        }
        appsTabBtn = btnAppsTab

        val btnLaunchOrb = Button(this).apply {
            setTextColor(Color.parseColor("#05070C"))
            textSize = 12f
            isAllCaps = false
            background = GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(
                    Color.parseColor("#22D3EE"),
                    Color.parseColor("#818CF8"),
                    Color.parseColor("#E879F9")
                )
            ).apply {
                cornerRadius = 24 * density
            }
            setPadding((14 * density).toInt(), 0, (14 * density).toInt(), 0)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                (36 * density).toInt()
            )
            setOnClickListener { onOverlayButtonClicked() }
        }
        overlayBtn = btnLaunchOrb

        topBar.addView(title)
        topBar.addView(btnHomeTab)
        topBar.addView(btnAppsTab)
        topBar.addView(btnLaunchOrb)
        root.addView(topBar)

        val contentHost = FrameLayout(this).apply {
            setBackgroundColor(Color.parseColor("#05070C"))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        }

        val homeView = buildHomeView(density)
        homeScrollView = homeView
        contentHost.addView(
            homeView,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )

        val settingsView = buildSettingsView(density)
        settingsScrollView = settingsView
        settingsView.visibility = View.GONE
        contentHost.addView(
            settingsView,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )

        val webBox = buildWebViewBox(density)
        webContainer = webBox
        webBox.visibility = View.GONE
        contentHost.addView(
            webBox,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )

        root.addView(contentHost)
        setContentView(root)

        switchTab("home")
        refreshStatusIndicators()
        checkServerConnection()

        if (JeffPrefs.isBackgroundWakeEnabled(this)) {
            val needed = mutableListOf(Manifest.permission.RECORD_AUDIO)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                needed.add(Manifest.permission.POST_NOTIFICATIONS)
            }
            val missing = needed.filter {
                ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
            }
            if (missing.isEmpty()) {
                startBackgroundWakeService()
            } else {
                permissionsLauncher.launch(missing.toTypedArray())
            }
        } else {
            stopService(Intent(this, JeffWakeWordService::class.java))
        }
    }

    private fun makeCard(density: Float, strokeColor: String = "#1F293D"): LinearLayout {
        val pad = (16 * density).toInt()
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
            background = GradientDrawable().apply {
                cornerRadius = 24 * density
                setColor(Color.parseColor("#0F1524"))
                setStroke(2, Color.parseColor(strokeColor))
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = (14 * density).toInt()
            }
        }
    }

    @SuppressLint("UseSwitchCompatOrMaterialCode")
    private fun buildHomeView(density: Float): ScrollView {
        val pad = (16 * density).toInt()
        val scroll = ScrollView(this).apply {
            setBackgroundColor(Color.parseColor("#05070C"))
        }
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
        }

        // 1. Siri-inspired Hero Launch Card with interactive fluid orb
        val hero = makeCard(density, "#3B4A70").apply {
            gravity = Gravity.CENTER_HORIZONTAL
        }
        val heroOrbSize = (98 * density).toInt()
        val heroOrb = JeffOrbWaveView(this).apply {
            setState("listening")
            setSpeakerLevel(0.28f)
            layoutParams = LinearLayout.LayoutParams(heroOrbSize, heroOrbSize).apply {
                bottomMargin = (6 * density).toInt()
            }
            setOnClickListener { onOverlayButtonClicked() }
        }
        val heroTitle = TextView(this).apply {
            text = "ג'ף"
            setTextColor(Color.WHITE)
            textSize = 23f
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, (4 * density).toInt())
        }
        val heroDesc = TextView(this).apply {
            text = "אמור \"היי ג'ף\" ממסך הבית או מכל אפליקציה כדי לפתוח את העיגול. צילום והקלטת המסך חסומים לפרטיות."
            setTextColor(Color.parseColor("#94A3B8"))
            textSize = 13f
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, (14 * density).toInt())
        }
        val talkBtn = Button(this).apply {
            text = "דבר עם ג'ף עכשיו"
            setTextColor(Color.parseColor("#05070C"))
            textSize = 14f
            isAllCaps = false
            background = GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(
                    Color.parseColor("#22D3EE"),
                    Color.parseColor("#818CF8"),
                    Color.parseColor("#E879F9")
                )
            ).apply {
                cornerRadius = 24 * density
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (46 * density).toInt()
            )
            setOnClickListener { onOverlayButtonClicked() }
        }
        hero.addView(heroOrb)
        hero.addView(heroTitle)
        hero.addView(heroDesc)
        hero.addView(talkBtn)
        container.addView(hero)

        // 1b. Male / Female Voice Selector Card
        val voiceCard = makeCard(density)
        val voiceTitle = TextView(this).apply {
            text = "קול של ג'ף (בן / בת)"
            setTextColor(Color.WHITE)
            textSize = 15f
            setPadding(0, 0, 0, (8 * density).toInt())
        }
        voiceCard.addView(voiceTitle)

        val genderRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = (8 * density).toInt()
            }
        }
        val styleRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }

        val maleBtn = Button(this).apply {
            text = "קול של בן"
            textSize = 13f
            isAllCaps = false
            layoutParams = LinearLayout.LayoutParams(0, (40 * density).toInt(), 1f).apply {
                marginEnd = (6 * density).toInt()
            }
        }
        val femaleBtn = Button(this).apply {
            text = "קול של בת"
            textSize = 13f
            isAllCaps = false
            layoutParams = LinearLayout.LayoutParams(0, (40 * density).toInt(), 1f)
        }
        val styleBtn1 = Button(this).apply {
            textSize = 12f
            isAllCaps = false
            layoutParams = LinearLayout.LayoutParams(0, (36 * density).toInt(), 1f).apply {
                marginEnd = (6 * density).toInt()
            }
        }
        val styleBtn2 = Button(this).apply {
            textSize = 12f
            isAllCaps = false
            layoutParams = LinearLayout.LayoutParams(0, (36 * density).toInt(), 1f)
        }

        fun refreshVoiceUi() {
            val currentVoice = JeffPrefs.getVoiceName(this)
            val isFemale = currentVoice == "Sulafat" || currentVoice == "Despina"

            maleBtn.apply {
                setTextColor(if (!isFemale) Color.parseColor("#05070C") else Color.parseColor("#CBD5E1"))
                background = GradientDrawable().apply {
                    cornerRadius = 14 * density
                    setColor(Color.parseColor(if (!isFemale) "#38BDF8" else "#161E31"))
                }
            }
            femaleBtn.apply {
                setTextColor(if (isFemale) Color.parseColor("#05070C") else Color.parseColor("#CBD5E1"))
                background = GradientDrawable().apply {
                    cornerRadius = 14 * density
                    setColor(Color.parseColor(if (isFemale) "#E879F9" else "#161E31"))
                }
            }

            val opt1 = if (isFemale) Pair("Sulafat", "רכה ומזמינה") else Pair("Algieba", "חלק ומלוטש")
            val opt2 = if (isFemale) Pair("Despina", "חלקה וצלולה") else Pair("Achird", "חמים וידידותי")
            val activeOpt1 = currentVoice == opt1.first || (currentVoice != opt2.first)

            styleBtn1.apply {
                text = opt1.second
                setTextColor(if (activeOpt1) Color.WHITE else Color.parseColor("#94A3B8"))
                background = GradientDrawable().apply {
                    cornerRadius = 12 * density
                    setColor(Color.parseColor(if (activeOpt1) "#1E293B" else "#0F1524"))
                    setStroke(1, Color.parseColor(if (activeOpt1) "#38BDF8" else "#1F293D"))
                }
                setOnClickListener {
                    JeffPrefs.setVoiceName(this@MainActivity, opt1.first)
                    refreshVoiceUi()
                }
            }
            styleBtn2.apply {
                text = opt2.second
                setTextColor(if (!activeOpt1) Color.WHITE else Color.parseColor("#94A3B8"))
                background = GradientDrawable().apply {
                    cornerRadius = 12 * density
                    setColor(Color.parseColor(if (!activeOpt1) "#1E293B" else "#0F1524"))
                    setStroke(1, Color.parseColor(if (!activeOpt1) "#38BDF8" else "#1F293D"))
                }
                setOnClickListener {
                    JeffPrefs.setVoiceName(this@MainActivity, opt2.first)
                    refreshVoiceUi()
                }
            }
        }

        maleBtn.setOnClickListener {
            val cur = JeffPrefs.getVoiceName(this)
            if (cur == "Sulafat" || cur == "Despina") {
                JeffPrefs.setVoiceName(this, "Algieba")
            }
            refreshVoiceUi()
        }
        femaleBtn.setOnClickListener {
            val cur = JeffPrefs.getVoiceName(this)
            if (cur != "Sulafat" && cur != "Despina") {
                JeffPrefs.setVoiceName(this, "Sulafat")
            }
            refreshVoiceUi()
        }

        refreshVoiceUi()
        genderRow.addView(maleBtn)
        genderRow.addView(femaleBtn)
        styleRow.addView(styleBtn1)
        styleRow.addView(styleBtn2)
        voiceCard.addView(genderRow)
        voiceCard.addView(styleRow)
        container.addView(voiceCard)

        // 1c. Full Privacy Mode Card (Active by default)
        val privacyCard = makeCard(density, "#10B981")
        val privacyTitle = TextView(this).apply {
            text = "פרטיות מלאה (מופעל כברירת מחדל)"
            setTextColor(Color.parseColor("#34D399"))
            textSize = 15f
            setPadding(0, 0, 0, (6 * density).toInt())
        }
        privacyCard.addView(privacyTitle)

        // Row 1: Screen recording / vision lock
        val screenLockRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, (4 * density).toInt(), 0, (8 * density).toInt())
        }
        val screenLockInfo = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val screenLockLabel = TextView(this).apply {
            text = "חסום צפייה וצילום מסך (ללא ריקורד)"
            setTextColor(Color.WHITE)
            textSize = 13f
        }
        val screenLockSub = TextView(this).apply {
            textSize = 11f
        }
        fun refreshScreenLockText(locked: Boolean) {
            screenLockSub.text = if (locked) {
                "חסום — ג'ף לא יכול לצלם, להקליט או לראות את המסך"
            } else {
                "פתוח לפי בחירתך (רק באפליקציות מאושרות)"
            }
            screenLockSub.setTextColor(Color.parseColor(if (locked) "#34D399" else "#FBBF24"))
        }
        refreshScreenLockText(JeffPrefs.isScreenPrivacyLocked(this))
        screenLockInfo.addView(screenLockLabel)
        screenLockInfo.addView(screenLockSub)
        val screenLockSwitch = Switch(this).apply {
            isChecked = JeffPrefs.isScreenPrivacyLocked(this@MainActivity)
            setOnCheckedChangeListener { _, checked ->
                JeffPrefs.setScreenPrivacyLocked(this@MainActivity, checked)
                refreshScreenLockText(checked)
            }
        }
        screenLockRow.addView(screenLockInfo)
        screenLockRow.addView(screenLockSwitch)
        privacyCard.addView(screenLockRow)

        // Row 2: Background listening (Off by default)
        val wakeRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, (4 * density).toInt(), 0, 0)
        }
        val wakeInfo = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val wakeLabel = TextView(this).apply {
            text = "זיהוי \"היי ג'ף\" ממסך הבית ומכל אפליקציה"
            setTextColor(Color.WHITE)
            textSize = 13f
        }
        val wakeSub = TextView(this).apply {
            textSize = 11f
        }
        fun refreshWakeText(enabled: Boolean) {
            wakeSub.text = if (enabled) {
                "פעיל — אמור \"היי ג'ף\" מכל מסך כדי לפתוח את העיגול"
            } else {
                "כבוי — פתיחה ידנית בלבד"
            }
            wakeSub.setTextColor(Color.parseColor(if (enabled) "#38BDF8" else "#94A3B8"))
        }
        refreshWakeText(JeffPrefs.isBackgroundWakeEnabled(this))
        wakeInfo.addView(wakeLabel)
        wakeInfo.addView(wakeSub)
        val wakeSwitch = Switch(this).apply {
            isChecked = JeffPrefs.isBackgroundWakeEnabled(this@MainActivity)
            setOnCheckedChangeListener { _, checked ->
                JeffPrefs.setBackgroundWakeEnabled(this@MainActivity, checked)
                refreshWakeText(checked)
                if (checked) {
                    if (ContextCompat.checkSelfPermission(
                            this@MainActivity,
                            Manifest.permission.RECORD_AUDIO
                        ) == PackageManager.PERMISSION_GRANTED
                    ) {
                        startBackgroundWakeService()
                    } else {
                        permissionsLauncher.launch(arrayOf(Manifest.permission.RECORD_AUDIO))
                    }
                } else {
                    stopService(Intent(this@MainActivity, JeffWakeWordService::class.java))
                }
            }
        }
        wakeRow.addView(wakeInfo)
        wakeRow.addView(wakeSwitch)
        privacyCard.addView(wakeRow)

        // Row 3: Phone calling permission (Off by default)
        val callsRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, (8 * density).toInt(), 0, 0)
        }
        val callsInfo = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val callsLabel = TextView(this).apply {
            text = "אפשר לג'ף להתקשר לאנשי קשר"
            setTextColor(Color.WHITE)
            textSize = 13f
        }
        val callsSub = TextView(this).apply {
            textSize = 11f
        }
        fun refreshCallsText(allowed: Boolean) {
            callsSub.text = if (allowed) {
                "מותר — אמור \"תתקשר אל...\" כדי לחייג מהרשימה"
            } else {
                "חסום — ג'ף לא יבצע שיחות טלפון"
            }
            callsSub.setTextColor(Color.parseColor(if (allowed) "#38BDF8" else "#94A3B8"))
        }
        refreshCallsText(JeffPrefs.isCallsAllowed(this))
        callsInfo.addView(callsLabel)
        callsInfo.addView(callsSub)
        val callsSwitch = Switch(this).apply {
            isChecked = JeffPrefs.isCallsAllowed(this@MainActivity)
            setOnCheckedChangeListener { _, checked ->
                JeffPrefs.setCallsAllowed(this@MainActivity, checked)
                refreshCallsText(checked)
                if (checked) {
                    val missing = listOf(
                        Manifest.permission.READ_CONTACTS,
                        Manifest.permission.CALL_PHONE
                    ).filter {
                        ContextCompat.checkSelfPermission(this@MainActivity, it) != PackageManager.PERMISSION_GRANTED
                    }
                    if (missing.isNotEmpty()) {
                        permissionsLauncher.launch(missing.toTypedArray())
                    }
                }
            }
        }
        callsRow.addView(callsInfo)
        callsRow.addView(callsSwitch)
        privacyCard.addView(callsRow)
        container.addView(privacyCard)

        // 2. Server Connection Card
        val srvCard = makeCard(density)
        val srvTitle = TextView(this).apply {
            text = "חיבור לעוזר הקולי"
            setTextColor(Color.WHITE)
            textSize = 15f
            setPadding(0, 0, 0, (4 * density).toInt())
        }
        val srvStatus = TextView(this).apply {
            text = "בודק חיבור לשרת..."
            setTextColor(Color.parseColor("#94A3B8"))
            textSize = 13f
            setPadding(0, 0, 0, (10 * density).toInt())
        }
        serverStatusText = srvStatus
        val srvBtn = Button(this).apply {
            text = "פתח ממשק אינטרנט / התחבר"
            setTextColor(Color.WHITE)
            textSize = 12f
            isAllCaps = false
            background = GradientDrawable().apply {
                cornerRadius = 12 * density
                setColor(Color.parseColor("#1E293B"))
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (38 * density).toInt()
            )
            setOnClickListener { switchTab("web") }
        }
        serverActionBtn = srvBtn
        srvCard.addView(srvTitle)
        srvCard.addView(srvStatus)
        srvCard.addView(srvBtn)
        container.addView(srvCard)

        // 3. Permissions Checklist Card
        val permCard = makeCard(density)
        val permTitle = TextView(this).apply {
            text = "הגדרות והרשאות מערכת"
            setTextColor(Color.WHITE)
            textSize = 15f
            setPadding(0, 0, 0, (8 * density).toInt())
        }
        permCard.addView(permTitle)

        val micStatus = TextView(this).apply {
            textSize = 13f
            setPadding(0, 0, 0, (6 * density).toInt())
        }
        homeMicStatus = micStatus
        val micBtn = Button(this).apply {
            text = "אשר מיקרופון"
            setTextColor(Color.WHITE)
            textSize = 12f
            isAllCaps = false
            background = GradientDrawable().apply {
                cornerRadius = 12 * density
                setColor(Color.parseColor("#1E293B"))
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (36 * density).toInt()
            ).apply { bottomMargin = (10 * density).toInt() }
            setOnClickListener {
                permissionsLauncher.launch(arrayOf(Manifest.permission.RECORD_AUDIO))
            }
        }

        val ovStatus = TextView(this).apply {
            textSize = 13f
            setPadding(0, 0, 0, (6 * density).toInt())
        }
        homeOverlayStatus = ovStatus
        val ovBtn = Button(this).apply {
            text = "הרשאת הופעה מעל אפליקציות"
            setTextColor(Color.WHITE)
            textSize = 12f
            isAllCaps = false
            background = GradientDrawable().apply {
                cornerRadius = 12 * density
                setColor(Color.parseColor("#1E293B"))
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (36 * density).toInt()
            ).apply { bottomMargin = (10 * density).toInt() }
            setOnClickListener { openOverlayPermission() }
        }

        val accStatus = TextView(this).apply {
            textSize = 13f
            setPadding(0, 0, 0, (6 * density).toInt())
        }
        homeAccStatus = accStatus
        val accBtn = Button(this).apply {
            text = "פתח הגדרות נגישות (זיהוי אפליקציות וראיית מסך)"
            setTextColor(Color.parseColor("#081018"))
            textSize = 12f
            isAllCaps = false
            background = GradientDrawable().apply {
                cornerRadius = 12 * density
                setColor(Color.parseColor("#38BDF8"))
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (38 * density).toInt()
            )
            setOnClickListener { openAccessibilitySettings() }
        }

        permCard.addView(micStatus)
        permCard.addView(micBtn)
        permCard.addView(ovStatus)
        permCard.addView(ovBtn)
        permCard.addView(accStatus)
        permCard.addView(accBtn)
        container.addView(permCard)

        // 4. Voice Commands Card
        val cmdCard = makeCard(density)
        val cmdTitle = TextView(this).apply {
            text = "פקודות קוליות מהירות"
            setTextColor(Color.WHITE)
            textSize = 15f
            setPadding(0, 0, 0, (6 * density).toInt())
        }
        val cmdList = TextView(this).apply {
            text = "• \"היי ג'ף\" — פותח את ג'ף מיידית מעל מסך הבית ומעל כל אפליקציה\n" +
                "• \"ג'ף, תפתח אתר עם מתכון לפנקייק\" — חיפוש ופתיחת אתרים בדפדפן\n" +
                "• \"ג'ף, מה מזג האוויר היום?\" / \"חפש באינטרנט...\" — חיפוש מידע עדכני מהרשת\n" +
                "• \"ג'ף, תתקשר לאמא\" — חיוג לאיש קשר (בהתאם להרשאת השיחות למעלה)\n" +
                "• \"ג'ף, שים לי שעון מעורר לשבע וחצי\" — קביעת שעון מעורר\n" +
                "• \"ג'ף, תפתח את וואטסאפ / כרום / הגדרות...\" — פתיחת אפליקציות\n" +
                "• \"ג'ף, תחזור למסך הבית\" — חזרה למסך הבית\n" +
                "• צילום והקלטת המסך חסומים כברירת מחדל במצב הפרטי"
            setTextColor(Color.parseColor("#CBD5E1"))
            textSize = 13f
            setLineSpacing(6f, 1.15f)
        }
        cmdCard.addView(cmdTitle)
        cmdCard.addView(cmdList)
        container.addView(cmdCard)

        scroll.addView(container)
        return scroll
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun buildWebViewBox(density: Float): LinearLayout {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#090B10"))
        }

        val subBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Color.parseColor("#0F172A"))
            setPadding((12 * density).toInt(), (8 * density).toInt(), (12 * density).toInt(), (8 * density).toInt())
        }
        val closeWebBtn = Button(this).apply {
            text = "חזור למסך הראשי"
            setTextColor(Color.WHITE)
            textSize = 12f
            isAllCaps = false
            background = GradientDrawable().apply {
                cornerRadius = 12 * density
                setColor(Color.parseColor("#1E293B"))
            }
            setOnClickListener {
                checkServerConnection()
                switchTab("home")
            }
        }
        val reloadWebBtn = Button(this).apply {
            text = "רענן"
            setTextColor(Color.parseColor("#38BDF8"))
            textSize = 12f
            isAllCaps = false
            background = GradientDrawable().apply {
                cornerRadius = 12 * density
                setColor(Color.parseColor("#1E293B"))
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { marginStart = (8 * density).toInt() }
            setOnClickListener { webView?.loadUrl(BuildConfig.JEFF_WEB_URL) }
        }
        subBar.addView(closeWebBtn)
        subBar.addView(reloadWebBtn)
        box.addView(subBar)

        val wv = WebView(this).apply {
            setBackgroundColor(Color.parseColor("#090B10"))
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.databaseEnabled = true
            settings.mediaPlaybackRequiresUserGesture = false
            settings.javaScriptCanOpenWindowsAutomatically = true
            settings.userAgentString = settings.userAgentString.replace("; wv", "")
            try {
                val cm = CookieManager.getInstance()
                cm.setAcceptCookie(true)
                cm.setAcceptThirdPartyCookies(this, true)
            } catch (_: Exception) {
                // ignore
            }
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(
                    view: WebView?,
                    request: WebResourceRequest?
                ): Boolean {
                    return false
                }

                override fun onPageFinished(view: WebView?, url: String?) {
                    super.onPageFinished(view, url)
                    try {
                        CookieManager.getInstance().flush()
                    } catch (_: Exception) {
                        // ignore
                    }
                    checkServerConnection()
                }

                override fun onReceivedError(
                    view: WebView?,
                    request: WebResourceRequest?,
                    error: WebResourceError?
                ) {
                    if (request?.isForMainFrame == true) {
                        val fallbackHtml = "<html><body dir='rtl' style='background:#090B10;color:#E2E8F0;font-family:sans-serif;padding:24px;text-align:center;'>" +
                            "<h3>לא הצלחנו לטעון את דף האינטרנט כרגע</h3>" +
                            "<p style='color:#94A3B8'>אפשר להשתמש בעיגול הקולי ובהגדרות האפליקציות ישירות מהמסך הראשי.</p>" +
                            "</body></html>"
                        view?.loadDataWithBaseURL(null, fallbackHtml, "text/html", "UTF-8", null)
                    }
                }
            }
            webChromeClient = object : WebChromeClient() {
                override fun onPermissionRequest(request: PermissionRequest) {
                    runOnUiThread {
                        try {
                            request.grant(request.resources)
                        } catch (_: Exception) {
                            // ignore
                        }
                    }
                }
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        }
        webView = wv
        box.addView(wv)
        return box
    }

    private fun buildSettingsView(density: Float): ScrollView {
        val pad = (16 * density).toInt()
        val scroll = ScrollView(this).apply {
            setBackgroundColor(Color.parseColor("#090B10"))
        }

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
        }

        val heading = TextView(this).apply {
            text = "אפליקציות מותקנות — הרשאות צפייה במסך"
            setTextColor(Color.WHITE)
            textSize = 17f
            setPadding(0, 0, 0, (4 * density).toInt())
        }
        val subheading = TextView(this).apply {
            text = "בחר באילו אפליקציות במכשיר מותר לג'ף לראות את המסך. אפשר לשנות בכל רגע גם בקול: \"ג'ף, אתה יכול לראות\" או \"ג'ף, אתה לא יכול לראות\"."
            setTextColor(Color.parseColor("#94A3B8"))
            textSize = 13f
            setPadding(0, 0, 0, (12 * density).toInt())
        }
        container.addView(heading)
        container.addView(subheading)

        val accCard = makeCard(density, "#334155")
        val statusTxt = TextView(this).apply {
            textSize = 13f
            setPadding(0, 0, 0, (8 * density).toInt())
        }
        accessibilityStatusText = statusTxt

        val accBtn = Button(this).apply {
            text = "פתח הגדרות נגישות (זיהוי אפליקציות וצפייה במסך)"
            setTextColor(Color.parseColor("#081018"))
            textSize = 12f
            isAllCaps = false
            background = GradientDrawable().apply {
                cornerRadius = 12 * density
                setColor(Color.parseColor("#38BDF8"))
            }
            setOnClickListener { openAccessibilitySettings() }
        }
        accCard.addView(statusTxt)
        accCard.addView(accBtn)
        container.addView(accCard)

        val searchBox = EditText(this).apply {
            hint = "חפש אפליקציה במכשיר..."
            setHintTextColor(Color.parseColor("#64748B"))
            setTextColor(Color.WHITE)
            textSize = 14f
            setPadding((14 * density).toInt(), (10 * density).toInt(), (14 * density).toInt(), (10 * density).toInt())
            background = GradientDrawable().apply {
                cornerRadius = 14 * density
                setColor(Color.parseColor("#111622"))
                setStroke(2, Color.parseColor("#1E293B"))
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = (10 * density).toInt()
            }
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
                override fun afterTextChanged(s: Editable?) {
                    renderInstalledApps(s?.toString().orEmpty())
                }
            })
        }
        searchInput = searchBox
        container.addView(searchBox)

        val bulkRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = (12 * density).toInt()
            }
        }
        val allowAllBtn = Button(this).apply {
            text = "אפשר לכולם"
            setTextColor(Color.parseColor("#38BDF8"))
            textSize = 12f
            isAllCaps = false
            background = GradientDrawable().apply {
                cornerRadius = 12 * density
                setColor(Color.parseColor("#0F172A"))
                setStroke(2, Color.parseColor("#0284C7"))
            }
            layoutParams = LinearLayout.LayoutParams(0, (38 * density).toInt(), 1f).apply {
                marginEnd = (6 * density).toInt()
            }
            setOnClickListener {
                JeffPrefs.setAllAppsAllowed(this@MainActivity, installedApps.map { it.packageName }, true)
                renderInstalledApps(searchInput?.text?.toString().orEmpty())
            }
        }
        val denyAllBtn = Button(this).apply {
            text = "חסום לכולם"
            setTextColor(Color.parseColor("#F87171"))
            textSize = 12f
            isAllCaps = false
            background = GradientDrawable().apply {
                cornerRadius = 12 * density
                setColor(Color.parseColor("#0F172A"))
                setStroke(2, Color.parseColor("#DC2626"))
            }
            layoutParams = LinearLayout.LayoutParams(0, (38 * density).toInt(), 1f).apply {
                marginStart = (6 * density).toInt()
            }
            setOnClickListener {
                JeffPrefs.setAllAppsAllowed(this@MainActivity, installedApps.map { it.packageName }, false)
                renderInstalledApps(searchInput?.text?.toString().orEmpty())
            }
        }
        bulkRow.addView(allowAllBtn)
        bulkRow.addView(denyAllBtn)
        container.addView(bulkRow)

        val listBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        appsListContainer = listBox
        container.addView(listBox)

        scroll.addView(container)
        return scroll
    }

    private fun switchTab(tab: String) {
        activeTab = tab
        val density = resources.displayMetrics.density
        homeScrollView?.visibility = if (tab == "home") View.VISIBLE else View.GONE
        settingsScrollView?.visibility = if (tab == "apps") View.VISIBLE else View.GONE
        webContainer?.visibility = if (tab == "web") View.VISIBLE else View.GONE

        homeTabBtn?.apply {
            setTextColor(Color.WHITE)
            background = GradientDrawable().apply {
                cornerRadius = 20 * density
                setColor(Color.parseColor(if (tab == "home") "#0284C7" else "#1E293B"))
            }
        }
        appsTabBtn?.apply {
            setTextColor(Color.WHITE)
            background = GradientDrawable().apply {
                cornerRadius = 20 * density
                setColor(Color.parseColor(if (tab == "apps") "#0284C7" else "#1E293B"))
            }
        }

        if (tab == "apps") {
            refreshStatusIndicators()
            loadAndRenderInstalledApps()
        } else if (tab == "web" && !webLoadedOnce) {
            webLoadedOnce = true
            webView?.loadUrl(BuildConfig.JEFF_WEB_URL)
        }
    }

    private fun checkServerConnection() {
        Thread {
            val statusMsg: Pair<String, String> = try {
                val cookie = try {
                    val cm = CookieManager.getInstance()
                    cm.flush()
                    cm.getCookie(BuildConfig.JEFF_WEB_URL)
                } catch (_: Exception) {
                    null
                }
                val ua = try {
                    WebSettings.getDefaultUserAgent(this).replace("; wv", "")
                } catch (_: Exception) {
                    ""
                }
                val reqBuilder = Request.Builder().url(BuildConfig.JEFF_WEB_URL + "/api/app-info")
                if (ua.isNotBlank()) {
                    reqBuilder.addHeader("User-Agent", ua)
                }
                if (!cookie.isNullOrBlank()) {
                    reqBuilder.addHeader("Cookie", cookie)
                }
                httpClient.newCall(reqBuilder.build()).execute().use { resp ->
                    when {
                        resp.code in 200..299 -> Pair("מחובר לשרת הקולי של ג'ף", "#34D399")
                        resp.code in 300..399 -> Pair("נדרשת התחברות חד-פעמית לחשבון Google כדי להפעיל את הקול", "#FBBF24")
                        else -> Pair("קוד שרת " + resp.code + " — נסה לפתוח ממשק אינטרנט", "#FBBF24")
                    }
                }
            } catch (_: Exception) {
                Pair("אין חיבור לשרת כרגע — בדוק אינטרנט", "#F87171")
            }
            runOnUiThread {
                serverStatusText?.text = statusMsg.first
                serverStatusText?.setTextColor(Color.parseColor(statusMsg.second))
            }
        }.start()
    }

    private fun isAccessibilityEnabled(): Boolean {
        return try {
            val enabled = Settings.Secure.getString(
                contentResolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            ) ?: return false
            enabled.contains(packageName)
        } catch (_: Exception) {
            false
        }
    }

    private fun refreshStatusIndicators() {
        val hasMic = ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        val hasOverlay = Settings.canDrawOverlays(this)
        val hasAcc = isAccessibilityEnabled()

        overlayBtn?.text = if (hasOverlay) "הפעל עיגול" else "אשר הופעה"

        homeMicStatus?.apply {
            text = if (hasMic) "מיקרופון: פעיל" else "מיקרופון: נדרש אישור"
            setTextColor(Color.parseColor(if (hasMic) "#34D399" else "#FBBF24"))
        }
        homeOverlayStatus?.apply {
            text = if (hasOverlay) "הופעה מעל אפליקציות: פעיל" else "הופעה מעל אפליקציות: נדרש אישור"
            setTextColor(Color.parseColor(if (hasOverlay) "#34D399" else "#FBBF24"))
        }
        homeAccStatus?.apply {
            text = if (hasAcc) "שירות נגישות: פעיל (מזהה אפליקציות)" else "שירות נגישות: כבוי"
            setTextColor(Color.parseColor(if (hasAcc) "#34D399" else "#FBBF24"))
        }

        accessibilityStatusText?.apply {
            if (hasAcc) {
                text = "שירות הנגישות של ג'ף פעיל — מזהה אפליקציות ורואה מסך לפי ההרשאות."
                setTextColor(Color.parseColor("#34D399"))
            } else {
                text = "שירות הנגישות כבוי — הפעל את 'ג'ף' בנגישות כדי שיוכל לזהות אפליקציות ולראות מסכים מאושרים."
                setTextColor(Color.parseColor("#FBBF24"))
            }
        }
    }

    private fun loadAndRenderInstalledApps() {
        Thread {
            val apps = JeffPrefs.getInstalledApps(this)
            runOnUiThread {
                installedApps = apps
                renderInstalledApps(searchInput?.text?.toString().orEmpty())
            }
        }.start()
    }

    @SuppressLint("UseSwitchCompatOrMaterialCode")
    private fun renderInstalledApps(filterQuery: String) {
        val listBox = appsListContainer ?: return
        listBox.removeAllViews()
        val density = resources.displayMetrics.density
        val q = filterQuery.trim().lowercase()
        val filtered = if (q.isEmpty()) {
            installedApps
        } else {
            installedApps.filter {
                it.label.lowercase().contains(q) || it.packageName.lowercase().contains(q)
            }
        }

        if (filtered.isEmpty()) {
            val emptyTv = TextView(this).apply {
                text = if (installedApps.isEmpty()) "טוען את רשימת האפליקציות מהמכשיר..." else "לא נמצאו אפליקציות תואמות."
                setTextColor(Color.parseColor("#94A3B8"))
                textSize = 14f
                setPadding(0, (16 * density).toInt(), 0, (16 * density).toInt())
            }
            listBox.addView(emptyTv)
            return
        }

        val countTv = TextView(this).apply {
            text = "זוהו " + filtered.size + " אפליקציות במכשיר:"
            setTextColor(Color.parseColor("#94A3B8"))
            textSize = 12f
            setPadding(0, 0, 0, (8 * density).toInt())
        }
        listBox.addView(countTv)

        for (app in filtered) {
            val allowed = JeffPrefs.isAppAllowed(this, app.packageName)
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding((12 * density).toInt(), (10 * density).toInt(), (12 * density).toInt(), (10 * density).toInt())
                background = GradientDrawable().apply {
                    cornerRadius = 14 * density
                    setColor(Color.parseColor("#111622"))
                    setStroke(1, Color.parseColor(if (allowed) "#0284C7" else "#1E293B"))
                }
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    bottomMargin = (8 * density).toInt()
                }
            }

            val iconView = ImageView(this).apply {
                setImageDrawable(app.icon)
                layoutParams = LinearLayout.LayoutParams((40 * density).toInt(), (40 * density).toInt()).apply {
                    marginEnd = (12 * density).toInt()
                }
            }

            val infoCol = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            val labelTv = TextView(this).apply {
                text = app.label
                setTextColor(Color.WHITE)
                textSize = 15f
            }
            val statusSubTv = TextView(this).apply {
                text = (if (allowed) "יכול לראות • " else "מוסתר • ") + app.packageName
                setTextColor(Color.parseColor(if (allowed) "#38BDF8" else "#64748B"))
                textSize = 11f
            }
            infoCol.addView(labelTv)
            infoCol.addView(statusSubTv)

            val toggle = Switch(this).apply {
                isChecked = allowed
                setOnCheckedChangeListener { _, checked ->
                    JeffPrefs.setAppAllowed(this@MainActivity, app.packageName, checked)
                    statusSubTv.text = (if (checked) "יכול לראות • " else "מוסתר • ") + app.packageName
                    statusSubTv.setTextColor(Color.parseColor(if (checked) "#38BDF8" else "#64748B"))
                    (row.background as? GradientDrawable)?.setStroke(
                        1,
                        Color.parseColor(if (checked) "#0284C7" else "#1E293B")
                    )
                }
            }

            row.addView(iconView)
            row.addView(infoCol)
            row.addView(toggle)
            listBox.addView(row)
        }
    }

    override fun onResume() {
        super.onResume()
        refreshStatusIndicators()
        checkServerConnection()
        if (activeTab == "apps") {
            renderInstalledApps(searchInput?.text?.toString().orEmpty())
        }
    }

    private fun openOverlayPermission() {
        try {
            val intent = Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:" + packageName)
            )
            startActivity(intent)
        } catch (_: Exception) {
            Toast.makeText(this, "פתח הגדרות -> אפליקציות -> הצג מעל אפליקציות אחרות", Toast.LENGTH_LONG).show()
        }
    }

    private fun openAccessibilitySettings() {
        try {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        } catch (_: Exception) {
            Toast.makeText(this, "פתח הגדרות -> נגישות -> שירותים מותקנים -> ג'ף", Toast.LENGTH_LONG).show()
        }
    }

    private fun onOverlayButtonClicked() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED
        ) {
            permissionsLauncher.launch(arrayOf(Manifest.permission.RECORD_AUDIO))
            return
        }
        if (!Settings.canDrawOverlays(this)) {
            openOverlayPermission()
            return
        }
        try {
            ContextCompat.startForegroundService(
                this,
                Intent(this, JeffOverlayService::class.java)
            )
            moveTaskToBack(true)
        } catch (_: Exception) {
            Toast.makeText(this, "נדרש אישור מיקרופון והופעה מעל אפליקציות", Toast.LENGTH_SHORT).show()
        }
    }

    private fun startBackgroundWakeService() {
        try {
            val svc = Intent(this, JeffWakeWordService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                ContextCompat.startForegroundService(this, svc)
            } else {
                startService(svc)
            }
        } catch (_: Exception) {
            // Do not crash MainActivity if FGS start is restricted
        }
    }
}
