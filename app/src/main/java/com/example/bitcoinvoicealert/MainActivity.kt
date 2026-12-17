package com.example.bitcoinvoicealert

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Rect
import android.graphics.Typeface
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.*
import org.json.JSONArray
import org.json.JSONObject
import android.speech.tts.TextToSpeech
import android.text.TextUtils
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AlertDialog
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentUris
import android.content.ContentValues
import android.net.Uri
import android.provider.MediaStore
import android.view.inputmethod.EditorInfo
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.*
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID
import kotlin.math.abs
import kotlin.math.roundToInt

class MainActivity : AppCompatActivity(), TextToSpeech.OnInitListener {

    private data class TimeframeOption(
        val key: String,
        val labelKo: String,
        val labelEn: String,
        val refreshSeconds: Long
    )

    private val timeframeOptions = listOf(
        TimeframeOption("realtime", "실시간", "Real-time", 5L),
        TimeframeOption("1m", "1분", "1m", 60L),
        TimeframeOption("3m", "3분", "3m", 180L),
        TimeframeOption("5m", "5분", "5m", 300L),
        TimeframeOption("15m", "15분", "15m", 900L),
        TimeframeOption("30m", "30분", "30m", 1800L),
        TimeframeOption("1h", "1시간", "1h", 60L),
        TimeframeOption("2h", "2시간", "2h", 120L),
        TimeframeOption("4h", "4시간", "4h", 180L),
        TimeframeOption("6h", "6시간", "6h", 300L),
        TimeframeOption("1d", "1일", "1d", 300L),
        TimeframeOption("1y", "1년", "1y", 600L)
    )

    private var tts: TextToSpeech? = null
    private var speechRate: Float = 1.0f
    private var isAlertRunning = false
    private var isScreenActive = false

    private var currentTheme = "PINK"
    private var currentLang = "KO"
    private var marqueeLayoutMode = "DUAL"
    private val prevPrices = mutableMapOf<String, Double>()
    private var isTargetAlertEnabled = true
    private var readIndexFirst = false
    private var editorKind = "STOCK"
    private var chartCandleMode = false
    private var selectedTimeframeKey = "realtime"
    private var selectedChartTargetKey = "BINANCE_BTC"

    private var customApiUrl = ""
    private var customApiKey = ""
    private lateinit var etKisAppKey: EditText
    private lateinit var etKisAppSecret: EditText
    private lateinit var cbKisEnabled: CheckBox
    private lateinit var btnKisTest: TextView
    private lateinit var btnKisGuide: TextView
    private lateinit var tvKisStatus: TextView
    private lateinit var tvKisTitle: TextView
    private lateinit var tvKisDesc: TextView
    private var lastKisTest: MarketRepository.KisTestResult? = null

    private var isReorderMode = false
    private var selectedReorderIndex: Int? = null
    private var draggingIndex: Int? = null
    private var hasMovedDuringDrag = false

    private var watchlist: MutableList<WatchlistItem> = mutableListOf()
    private var indexList: MutableList<WatchlistItem> = mutableListOf()

    private var latestSnapshot: MarketSnapshot? = null
    private val handler = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())

    private lateinit var rootContainer: FrameLayout
    private lateinit var homeScreenScroll: ScrollView
    private lateinit var settingsScreenScroll: ScrollView
    private lateinit var tvTopClock: TextView
    private lateinit var tvTopDate: TextView
    private lateinit var btnHomeAlarmToggle: ImageButton
    private val expandedTargetTickers = mutableSetOf<String>()

    private lateinit var tvMarqueeTitle: TextView
    private lateinit var tvFearGreedBadge: TextView
    private var customApiStatusCode = 0
    private lateinit var cbKeepScreenOn: CheckBox
    private val backCallback = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() {
            this@MainActivity.onBackAction()
        }
    }

    private fun onBackAction() {
        when {
            ::overlayWatchlistConfig.isInitialized && overlayWatchlistConfig.visibility == View.VISIBLE ->
                closeWatchlistConfigPopup()
            ::settingsScreenScroll.isInitialized && settingsScreenScroll.visibility == View.VISIBLE ->
                goHomeFromSettings()
            else -> {
                backCallback.isEnabled = false
                onBackPressedDispatcher.onBackPressed()
            }
        }
    }

    private lateinit var tvPinnedHeader: TextView
    private lateinit var tvPinnedCount: TextView
    private lateinit var containerPinnedStocks: LinearLayout

    private lateinit var tvChartHeader: TextView
    private lateinit var tvChartTargetLabel: TextView
    private lateinit var spnChartTarget: Spinner
    private lateinit var spnTimeframe: Spinner
    private lateinit var tvChartAutoRefreshInfo: TextView
    private lateinit var tvChartCurrentLabel: TextView
    private lateinit var tvChartLiveTime: TextView
    private lateinit var tvChartCurrentPrice: TextView
    private lateinit var tvChartSelectedLabel: TextView
    private lateinit var tvChartSelectedPrice: TextView
    private lateinit var tvChartHighLowOutside: TextView
    private lateinit var priceChartView: SimplePriceChartView

    private lateinit var tvWatchlistTitle: TextView
    private lateinit var btnQuickEditWatchlist: ImageButton
    private lateinit var containerWatchlistHome: LinearLayout

    private lateinit var containerThemeOptions: LinearLayout
    private lateinit var containerLangOptions: LinearLayout
    private lateinit var containerMarqueeLayoutOptions: LinearLayout
    private lateinit var btnToggleReorderMode: ImageButton
    private lateinit var tvReorderGuide: TextView
    private lateinit var etNewTicker: EditText
    private lateinit var etNewCompanyName: EditText
    private lateinit var containerWatchlistEditor: LinearLayout

    private lateinit var swSettingsAlertEnabled: Switch
    private lateinit var swTargetAlertEnabled: Switch
    private lateinit var btnHomeTargetToggle: ImageButton
    private lateinit var btnChartMode: ImageButton
    private lateinit var containerPinnedIndices: LinearLayout
    private lateinit var tvIndexBoardHeader: TextView
    private lateinit var tvIndexBoardCount: TextView
    private lateinit var tvIndexTitle: TextView
    private lateinit var btnQuickEditIndex: ImageButton
    private lateinit var containerIndexHome: LinearLayout
    private lateinit var tabConfigStocks: TextView
    private lateinit var tabConfigIndices: TextView
    private lateinit var btnIndexPresets: TextView
    private lateinit var rowEditorHeader: LinearLayout
    private lateinit var hdrBoard: TextView
    private lateinit var hdrRepeat: TextView
    private lateinit var hdrTarget: TextView
    private lateinit var containerReadOrder: LinearLayout
    private lateinit var etHours: EditText
    private lateinit var etMinutes: EditText
    private lateinit var etSeconds: EditText
    private lateinit var btnApplyInterval: TextView
    private lateinit var tvIntervalSavedStatus: TextView
    private var isSyncingAlertSwitch = false
    private lateinit var cbVoiceFearGreed: CheckBox
    private lateinit var cbVoiceMarketChange: CheckBox
    private lateinit var cbVoicePrevAlertChange: CheckBox
    private lateinit var cbSpeakerOutput: CheckBox
    private lateinit var cbPushNotification: CheckBox
    private lateinit var tvSpeechRateLabel: TextView
    private lateinit var seekSpeechRate: SeekBar
    private lateinit var tvSpeakNowHint: TextView

    private lateinit var etCustomApiUrl: EditText
    private lateinit var etCustomApiKey: EditText
    private lateinit var tvCustomApiStatus: TextView
    private lateinit var overlayWatchlistConfig: FrameLayout
    private lateinit var scrollWatchlistConfig: ScrollView
    private lateinit var containerTickerSearch: LinearLayout
    private lateinit var btnCloseWatchlistConfig: TextView
    private lateinit var btnWatchBackup: TextView
    private lateinit var btnWatchRestore: TextView
    private lateinit var btnOpenGuide: TextView
    private lateinit var btnOpenApiGuide: TextView
    private var popupLiveUpdater: (() -> Unit)? = null
    private var searchJob: Job? = null
    private var suppressSearch = false
    private var lastSearchHits: List<SymbolHit> = emptyList()

    private class OpenBackupDocument : ActivityResultContracts.OpenDocument() {
        override fun createIntent(context: Context, input: Array<String>): Intent {
            return super.createIntent(context, input).apply {
                // start in Downloads/SmartMarketVoiceAlert (the default backup folder)
                putExtra(
                    android.provider.DocumentsContract.EXTRA_INITIAL_URI,
                    android.provider.DocumentsContract.buildDocumentUri(
                        "com.android.externalstorage.documents",
                        "primary:Download/SmartMarketVoiceAlert"
                    )
                )
            }
        }
    }

    private val openBackupLauncher = registerForActivityResult(OpenBackupDocument()) { uri ->
        if (uri != null) handleImportText(readUriText(uri))
    }

    private val channelId = "smart_market_alert_v8_6"

    private fun buildClockMatrix(now: Date = Date()): Array<Array<String>> {
        val dl = if (currentLang == "EN") Locale.US else Locale.KOREA
        val kstFmtDate = SimpleDateFormat("MM/dd(E)", dl).apply {
            timeZone = TimeZone.getTimeZone("Asia/Seoul")
        }
        val kstFmtTime = SimpleDateFormat("HH:mm:ss", Locale.KOREA).apply {
            timeZone = TimeZone.getTimeZone("Asia/Seoul")
        }
        val usTz = TimeZone.getTimeZone("America/New_York")
        val usFmtDate = SimpleDateFormat("MM/dd(E)", dl).apply {
            timeZone = usTz
        }
        val usFmtTime = SimpleDateFormat("HH:mm:ss", Locale.US).apply {
            timeZone = usTz
        }
        val usCode = if (usTz.inDaylightTime(now)) "EDT" else "EST"
        return arrayOf(
            arrayOf("K", kstFmtDate.format(now), kstFmtTime.format(now), "KST"),
            arrayOf("E", usFmtDate.format(now), usFmtTime.format(now), usCode)
        )
    }

    private fun syncClockBarHeightToButtons() {
        val clockBar = findViewById<View>(R.id.topClockBar)
        val refBtn = findViewById<View>(R.id.btnOpenSettings)
        refBtn.post {
            val h = refBtn.height
            if (h > 0 && clockBar.layoutParams.height != h) {
                clockBar.layoutParams = clockBar.layoutParams.apply { height = h }
            }
        }
    }

    private val clockRunnable = object : Runnable {
        override fun run() {
            if (!isScreenActive) return
            val matrix = buildClockMatrix()
            val kRow = matrix[0]
            val eRow = matrix[1]
            tvTopClock.gravity = Gravity.CENTER
            tvTopDate.gravity = Gravity.CENTER
            tvTopClock.text = "${kRow[0]} ${kRow[1]} ${kRow[2]}"
            tvTopDate.text = "${eRow[0]} ${eRow[1]} ${eRow[2]}"
            if (::tvChartLiveTime.isInitialized) {
                tvChartLiveTime.text = SimpleDateFormat("HH:mm:ss", Locale.KOREA).format(Date())
            }
            syncClockBarHeightToButtons()
            handler.postDelayed(this, 1000L)
        }
    }

    private val liveViewRunnable = object : Runnable {
        override fun run() {
            if (!isScreenActive) return
            refreshMarket(speakOut = false, sendPush = false)
            handler.postDelayed(this, 3000L)
        }
    }

    private val alertRunnable = object : Runnable {
        override fun run() {
            if (!isAlertRunning) return
            refreshMarket(speakOut = true, sendPush = cbPushNotification.isChecked)
            handler.postDelayed(this, getIntervalMillis())
        }
    }

    private val chartAutoRefreshRunnable = object : Runnable {
        override fun run() {
            if (!isScreenActive) return
            loadSelectedChart()
            val sec = getCurrentTimeframeOption().refreshSeconds
            handler.postDelayed(this, sec * 1000L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        val rootView = findViewById<View>(R.id.rootContainer)
        attachImePadding(null, rootView)

        onBackPressedDispatcher.addCallback(this, backCallback)

        createNotificationChannel()
        requestNotificationPermissionIfNeeded()

        tts = TextToSpeech(this, this)
        bindViews()
        loadSavedPreferences()
        applyKeepScreenOn()
        setupSpinners()
        setupListeners()
        attachInstantSaveListeners()
        setupInputBehaviors()
        saveAllPreferences()
        applyThemeAndLanguage()
        renderAllHomeCards()
        renderWatchlistEditor()
        loadSelectedChart()
    }


    private var editorList: MutableList<WatchlistItem>
        get() = if (editorKind == "INDEX") indexList else watchlist
        set(value) {
            if (editorKind == "INDEX") indexList = value else watchlist = value
        }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).roundToInt()

    private fun spFloat(value: Float): Float = value

    private fun serializeWatchlistToJson(): String = WatchlistJson.toJson(watchlist)

    private fun serializeIndexListToJson(): String = WatchlistJson.toJson(indexList)

    private val prefsName = MarketRepository.PREFS_NAME

    private fun getAppPrefs() = getSharedPreferences(prefsName, Context.MODE_PRIVATE)

    private fun parseWatchlistFromJson(rawJson: String): MutableList<WatchlistItem> = WatchlistJson.parse(rawJson)

    private fun saveAllPreferences() {
        if (!::cbVoiceFearGreed.isInitialized) return
        val editor = getAppPrefs().edit()
        editor.putString("currentTheme", currentTheme)
        editor.putString("currentLang", currentLang)
        editor.putString("marqueeLayoutMode", marqueeLayoutMode)
        editor.putString("selectedChartTargetKey", selectedChartTargetKey)
        editor.putString("selectedTimeframeKey", selectedTimeframeKey)
        editor.putString("etHours", etHours.text?.toString()?.trim() ?: "0")
        editor.putString("etMinutes", etMinutes.text?.toString()?.trim() ?: "1")
        editor.putString("etSeconds", etSeconds.text?.toString()?.trim() ?: "0")
        editor.putBoolean("targetAlertEnabled", isTargetAlertEnabled)
        editor.putBoolean("readIndexFirst", readIndexFirst)
        editor.putBoolean("chartCandleMode", chartCandleMode)
        editor.putBoolean("cbVoiceFearGreed", cbVoiceFearGreed.isChecked)
        editor.putBoolean("cbVoiceMarketChange", cbVoiceMarketChange.isChecked)
        editor.putBoolean("cbVoicePrevAlertChange", cbVoicePrevAlertChange.isChecked)
        editor.putBoolean("cbSpeakerOutput", cbSpeakerOutput.isChecked)
        editor.putBoolean("cbPushNotification", cbPushNotification.isChecked)
        editor.putBoolean("cbKeepScreenOn", cbKeepScreenOn.isChecked)
        editor.putFloat("speechRate", speechRate)
        editor.putString("customApiUrl", etCustomApiUrl.text?.toString()?.trim() ?: customApiUrl)
        editor.putString("customApiKey", etCustomApiKey.text?.toString()?.trim() ?: customApiKey)
        editor.putString("kisAppKey", etKisAppKey.text?.toString()?.trim() ?: "")
        editor.putString("kisAppSecret", etKisAppSecret.text?.toString()?.trim() ?: "")
        editor.putBoolean("kisEnabled", cbKisEnabled.isChecked)
        editor.putString(MarketRepository.KEY_WATCHLIST, serializeWatchlistToJson())
        editor.putString(MarketRepository.KEY_INDEX_LIST, serializeIndexListToJson())
        editor.apply()
    }

    private fun loadSavedPreferences() {
        val prefs = getAppPrefs()
        currentTheme = prefs.getString("currentTheme", "PINK") ?: "PINK"
        currentLang = prefs.getString("currentLang", "KO") ?: "KO"
        marqueeLayoutMode = prefs.getString("marqueeLayoutMode", "DUAL") ?: "DUAL"
        selectedChartTargetKey = prefs.getString("selectedChartTargetKey", "BINANCE_BTC") ?: "BINANCE_BTC"
        selectedTimeframeKey = "realtime"

        etHours.setText(prefs.getString("etHours", "0") ?: "0")
        etMinutes.setText(prefs.getString("etMinutes", "1") ?: "1")
        etSeconds.setText(prefs.getString("etSeconds", "0") ?: "0")

        isTargetAlertEnabled = prefs.getBoolean("targetAlertEnabled", true)
        readIndexFirst = prefs.getBoolean("readIndexFirst", false)
        chartCandleMode = prefs.getBoolean("chartCandleMode", false)
        cbVoiceFearGreed.isChecked = prefs.getBoolean("cbVoiceFearGreed", true)
        cbVoiceMarketChange.isChecked = prefs.getBoolean("cbVoiceMarketChange", true)
        cbVoicePrevAlertChange.isChecked = prefs.getBoolean("cbVoicePrevAlertChange", false)
        cbSpeakerOutput.isChecked = prefs.getBoolean("cbSpeakerOutput", true)
        cbPushNotification.isChecked = prefs.getBoolean("cbPushNotification", true)
        cbKeepScreenOn.isChecked = prefs.getBoolean("cbKeepScreenOn", true)

        speechRate = prefs.getFloat("speechRate", 1.0f).coerceIn(0.5f, 2.5f)
        val progress = ((speechRate - 0.5f) / 0.1f).roundToInt().coerceIn(0, seekSpeechRate.max)
        seekSpeechRate.progress = progress
        tvSpeechRateLabel.text = if (currentLang == "EN") {
            String.format(Locale.US, "Voice Speed: %.1fx", speechRate)
        } else {
            String.format(Locale.KOREA, "음성 속도: %.1fx", speechRate)
        }

        customApiUrl = prefs.getString("customApiUrl", "") ?: ""
        customApiKey = prefs.getString("customApiKey", "") ?: ""
        etCustomApiUrl.setText(customApiUrl)
        etCustomApiKey.setText(customApiKey)
        etKisAppKey.setText(prefs.getString("kisAppKey", "") ?: "")
        etKisAppSecret.setText(prefs.getString("kisAppSecret", "") ?: "")
        cbKisEnabled.isChecked = prefs.getBoolean("kisEnabled", false)
        MarketRepository.initKisFromPrefs(prefs)

        loadListsFromPrefs(prefs)
        migrateToV9IfNeeded(prefs)
    }

    private fun loadListsFromPrefs(prefs: android.content.SharedPreferences = getAppPrefs()) {
        watchlist = WatchlistJson.parse(prefs.getString(MarketRepository.KEY_WATCHLIST, null))
        indexList = WatchlistJson.parse(prefs.getString(MarketRepository.KEY_INDEX_LIST, null))
            .filter { it.ticker.isNotBlank() }
            .map { if (it.kind != "INDEX") it.copy(kind = "INDEX") else it }
            .toMutableList()
    }

    /** the background service may have fired / re-armed targets while the screen was off */
    private fun reloadCryptoTargetsFromPrefs() {
        loadListsFromPrefs()
    }

    /** first start of v9: build the default index list (Binance, Upbit) and carry over the old settings */
    private fun migrateToV9IfNeeded(prefs: android.content.SharedPreferences) {
        if (prefs.getBoolean("v9Migrated", false)) return
        val oldStock = prefs.getBoolean("cbVoiceStock", true)
        val oldUpbit = prefs.getBoolean("cbVoiceUpbitIndex", true)
        val oldBinance = prefs.getBoolean("cbVoiceBinanceIndex", true)
        val (upbitT, binanceT) = MarketRepository.parseCryptoTargets(
            prefs.getString(MarketRepository.KEY_CRYPTO_TARGETS, null)
        )
        if (indexList.isEmpty()) {
            indexList = MarketRepository.defaultIndexItems(currentLang).map { item ->
                when (item.ticker) {
                    MarketRepository.TICKER_BINANCE -> item.copy(
                        alertEnabled = oldBinance, targetPrice = binanceT.price, targetSide = binanceT.side
                    )
                    MarketRepository.TICKER_UPBIT -> item.copy(
                        alertEnabled = oldUpbit, targetPrice = upbitT.price, targetSide = upbitT.side
                    )
                    else -> item
                }
            }.toMutableList()
        }
        if (!oldStock) {
            watchlist = watchlist.map { it.copy(alertEnabled = false) }.toMutableList()
        }
        isTargetAlertEnabled = true
        prefs.edit()
            .putBoolean("v9Migrated", true)
            .putString(MarketRepository.KEY_WATCHLIST, serializeWatchlistToJson())
            .putString(MarketRepository.KEY_INDEX_LIST, serializeIndexListToJson())
            .apply()
    }

    private fun needsBackgroundService(): Boolean =
        isAlertRunning || (isTargetAlertEnabled && AlertEngine.hasAnyTarget(watchlist, indexList))

    private fun startBackgroundVoiceAlertService() {
        val intent = Intent(this, VoiceAlertForegroundService::class.java).apply {
            action = VoiceAlertForegroundService.ACTION_START
            putExtra(VoiceAlertForegroundService.EXTRA_REPEAT_ON, isAlertRunning)
            putExtra(VoiceAlertForegroundService.EXTRA_TARGET_ON, isTargetAlertEnabled)
            putExtra(VoiceAlertForegroundService.EXTRA_INDEX_FIRST, readIndexFirst)
            putExtra(VoiceAlertForegroundService.EXTRA_INTERVAL_MS, getIntervalMillis())
            putExtra(VoiceAlertForegroundService.EXTRA_LANG, currentLang)
            putExtra(VoiceAlertForegroundService.EXTRA_SPEECH_RATE, speechRate)
            putExtra(VoiceAlertForegroundService.EXTRA_SPEAKER_OUTPUT, cbSpeakerOutput.isChecked)
            putExtra(VoiceAlertForegroundService.EXTRA_PUSH_NOTIFICATION, cbPushNotification.isChecked)
            putExtra(VoiceAlertForegroundService.EXTRA_VOICE_FNG, cbVoiceFearGreed.isChecked)
            putExtra(VoiceAlertForegroundService.EXTRA_CUSTOM_API_URL, customApiUrl)
            putExtra(VoiceAlertForegroundService.EXTRA_CUSTOM_API_KEY, customApiKey)
            putExtra(VoiceAlertForegroundService.EXTRA_WATCHLIST_JSON, serializeWatchlistToJson())
            putExtra(VoiceAlertForegroundService.EXTRA_INDEX_JSON, serializeIndexListToJson())
            putExtra(VoiceAlertForegroundService.EXTRA_VOICE_MARKET_CHANGE, cbVoiceMarketChange.isChecked)
            putExtra(VoiceAlertForegroundService.EXTRA_VOICE_PREV_ALERT_CHANGE, cbVoicePrevAlertChange.isChecked)
        }
        ContextCompat.startForegroundService(this, intent)
    }

    private fun stopBackgroundVoiceAlertService() {
        handler.removeCallbacks(alertRunnable)
        tts?.stop()
        val stopIntent = Intent(this, VoiceAlertForegroundService::class.java).apply {
            action = VoiceAlertForegroundService.ACTION_STOP
        }
        try {
            stopService(stopIntent)
        } catch (_: Exception) {
        }
        try {
            startService(stopIntent)
        } catch (_: Exception) {
        }
    }

    override fun onResume() {
        super.onResume()
        isScreenActive = true
        // the background service may have fired / re-armed targets while the screen was off
        loadListsFromPrefs()
        stopBackgroundVoiceAlertService()
        if (isAlertRunning) {
            handler.removeCallbacks(alertRunnable)
            handler.post(alertRunnable)
        }
        handler.removeCallbacks(clockRunnable)
        handler.post(clockRunnable)
        handler.removeCallbacks(liveViewRunnable)
        handler.post(liveViewRunnable)
        restartChartAutoRefresh()
    }

    override fun onPause() {
        super.onPause()
        isScreenActive = false
        handler.removeCallbacks(clockRunnable)
        handler.removeCallbacks(liveViewRunnable)
        handler.removeCallbacks(chartAutoRefreshRunnable)
        saveAllPreferences()
        handler.removeCallbacks(alertRunnable)
        if (needsBackgroundService()) {
            startBackgroundVoiceAlertService()
        }
    }

    private fun getCurrentTimeframeOption(): TimeframeOption {
        return timeframeOptions.firstOrNull { it.key == selectedTimeframeKey } ?: timeframeOptions[6]
    }

    private fun restartChartAutoRefresh() {
        handler.removeCallbacks(chartAutoRefreshRunnable)
        if (!isScreenActive) return
        val opt = getCurrentTimeframeOption()
        updateChartRefreshInfoText(opt)
        handler.postDelayed(chartAutoRefreshRunnable, opt.refreshSeconds * 1000L)
    }

    private fun updateChartRefreshInfoText(opt: TimeframeOption) {
        val sec = opt.refreshSeconds
        val intervalLabel = if (sec >= 60L) {
            val min = sec / 60L
            if (currentLang == "EN") "Auto refresh: ${min}m" else "자동 갱신 주기: ${min}분"
        } else {
            if (currentLang == "EN") "Auto refresh: ${sec}s" else "자동 갱신 주기: ${sec}초"
        }
        tvChartAutoRefreshInfo.text = intervalLabel
    }

    private fun bindViews() {
        rootContainer = findViewById(R.id.rootContainer)
        homeScreenScroll = findViewById(R.id.homeScreenScroll)
        settingsScreenScroll = findViewById(R.id.settingsScreenScroll)

        tvTopClock = findViewById(R.id.tvTopClock)
        tvTopDate = findViewById(R.id.tvTopDate)
        btnHomeAlarmToggle = findViewById(R.id.btnHomeAlarmToggle)

        tvMarqueeTitle = findViewById(R.id.tvMarqueeTitle)
        tvFearGreedBadge = findViewById(R.id.tvFearGreedBadge)
        btnHomeTargetToggle = findViewById(R.id.btnHomeTargetToggle)
        tvIndexBoardHeader = findViewById(R.id.tvIndexBoardHeader)
        tvIndexBoardCount = findViewById(R.id.tvIndexBoardCount)
        containerPinnedIndices = findViewById(R.id.containerPinnedIndices)
        tvIndexTitle = findViewById(R.id.tvIndexTitle)
        btnQuickEditIndex = findViewById(R.id.btnQuickEditIndex)
        containerIndexHome = findViewById(R.id.containerIndexHome)
        btnChartMode = findViewById(R.id.btnChartMode)
        tabConfigStocks = findViewById(R.id.tabConfigStocks)
        tabConfigIndices = findViewById(R.id.tabConfigIndices)
        btnIndexPresets = findViewById(R.id.btnIndexPresets)
        rowEditorHeader = findViewById(R.id.rowEditorHeader)
        hdrBoard = findViewById(R.id.hdrBoard)
        hdrRepeat = findViewById(R.id.hdrRepeat)
        hdrTarget = findViewById(R.id.hdrTarget)
        containerReadOrder = findViewById(R.id.containerReadOrder)
        swTargetAlertEnabled = findViewById(R.id.swTargetAlertEnabled)
        tvPinnedHeader = findViewById(R.id.tvPinnedHeader)
        tvPinnedCount = findViewById(R.id.tvPinnedCount)
        containerPinnedStocks = findViewById(R.id.containerPinnedStocks)

        tvChartHeader = findViewById(R.id.tvChartHeader)
        tvChartTargetLabel = findViewById(R.id.tvChartTargetLabel)
        spnChartTarget = findViewById(R.id.spnChartTarget)
        spnTimeframe = findViewById(R.id.spnTimeframe)
        tvChartAutoRefreshInfo = findViewById(R.id.tvChartAutoRefreshInfo)
        tvChartCurrentLabel = findViewById(R.id.tvChartCurrentLabel)
        tvChartLiveTime = findViewById(R.id.tvChartLiveTime)
        tvChartCurrentPrice = findViewById(R.id.tvChartCurrentPrice)
        tvChartSelectedLabel = findViewById(R.id.tvChartSelectedLabel)
        tvChartSelectedPrice = findViewById(R.id.tvChartSelectedPrice)
        tvChartHighLowOutside = findViewById(R.id.tvChartHighLowOutside)
        priceChartView = findViewById(R.id.priceChartView)
        priceChartView.onSelectionChanged = { curStr, selStr ->
            runOnUiThread {
                tvChartCurrentPrice.text = curStr
                if (selStr != "-") {
                    tvChartSelectedPrice.text = selStr
                }
            }
        }
        priceChartView.onSummaryChanged = { summaryStr ->
            runOnUiThread {
                tvChartHighLowOutside.text = summaryStr
            }
        }
        priceChartView.setOnTouchListener { v, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                    v.parent?.requestDisallowInterceptTouchEvent(true)
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    v.parent?.requestDisallowInterceptTouchEvent(false)
                }
            }
            false
        }

        tvWatchlistTitle = findViewById(R.id.tvWatchlistTitle)
        btnQuickEditWatchlist = findViewById(R.id.btnQuickEditWatchlist)
        containerWatchlistHome = findViewById(R.id.containerWatchlistHome)

        containerThemeOptions = findViewById(R.id.containerThemeOptions)
        containerLangOptions = findViewById(R.id.containerLangOptions)
        containerMarqueeLayoutOptions = findViewById(R.id.containerMarqueeLayoutOptions)
        btnToggleReorderMode = findViewById(R.id.btnToggleReorderMode)
        tvReorderGuide = findViewById(R.id.tvReorderGuide)
        etNewTicker = findViewById(R.id.etNewTicker)
        etNewCompanyName = findViewById(R.id.etNewCompanyName)
        containerWatchlistEditor = findViewById(R.id.containerWatchlistEditor)

        swSettingsAlertEnabled = findViewById(R.id.swSettingsAlertEnabled)
        etHours = findViewById(R.id.etHours)
        etMinutes = findViewById(R.id.etMinutes)
        etSeconds = findViewById(R.id.etSeconds)
        btnApplyInterval = findViewById(R.id.btnApplyInterval)
        tvIntervalSavedStatus = findViewById(R.id.tvIntervalSavedStatus)
        cbVoiceFearGreed = findViewById(R.id.cbVoiceFearGreed)
        cbVoiceMarketChange = findViewById(R.id.cbVoiceMarketChange)
        cbVoicePrevAlertChange = findViewById(R.id.cbVoicePrevAlertChange)
        cbSpeakerOutput = findViewById(R.id.cbSpeakerOutput)
        cbPushNotification = findViewById(R.id.cbPushNotification)
        cbKeepScreenOn = findViewById(R.id.cbKeepScreenOn)
        tvSpeechRateLabel = findViewById(R.id.tvSpeechRateLabel)
        seekSpeechRate = findViewById(R.id.seekSpeechRate)
        tvSpeakNowHint = findViewById(R.id.tvSpeakNowHint)

        etCustomApiUrl = findViewById(R.id.etCustomApiUrl)
        etCustomApiKey = findViewById(R.id.etCustomApiKey)
        tvCustomApiStatus = findViewById(R.id.tvCustomApiStatus)
        etKisAppKey = findViewById(R.id.etKisAppKey)
        etKisAppSecret = findViewById(R.id.etKisAppSecret)
        cbKisEnabled = findViewById(R.id.cbKisEnabled)
        btnKisTest = findViewById(R.id.btnKisTest)
        btnKisGuide = findViewById(R.id.btnKisGuide)
        tvKisStatus = findViewById(R.id.tvKisStatus)
        tvKisTitle = findViewById(R.id.tvKisTitle)
        tvKisDesc = findViewById(R.id.tvKisDesc)
        overlayWatchlistConfig = findViewById(R.id.overlayWatchlistConfig)
        scrollWatchlistConfig = findViewById(R.id.scrollWatchlistConfig)
        containerTickerSearch = findViewById(R.id.containerTickerSearch)
        btnCloseWatchlistConfig = findViewById(R.id.btnCloseWatchlistConfig)
        btnWatchBackup = findViewById(R.id.btnWatchBackup)
        btnWatchRestore = findViewById(R.id.btnWatchRestore)
        btnOpenGuide = findViewById(R.id.btnOpenGuide)
        btnOpenApiGuide = findViewById(R.id.btnOpenApiGuide)
    }

    private fun applyKeepScreenOn() {
        if (!::cbKeepScreenOn.isInitialized) return
        if (cbKeepScreenOn.isChecked) {
            window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    private fun attachInstantSaveListeners() {
        val checkBoxes = listOf(
            cbVoiceFearGreed, cbVoiceMarketChange, cbVoicePrevAlertChange, cbSpeakerOutput, cbPushNotification
        )
        checkBoxes.forEach { cb ->
            cb.setOnCheckedChangeListener { _, _ ->
                saveAllPreferences()
            }
        }
        cbKeepScreenOn.setOnCheckedChangeListener { _, _ ->
            applyKeepScreenOn()
            saveAllPreferences()
        }
        val watcher = object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: android.text.Editable?) {
                customApiUrl = etCustomApiUrl.text?.toString()?.trim() ?: ""
                customApiKey = etCustomApiKey.text?.toString()?.trim() ?: ""
                saveAllPreferences()
            }
        }
        etHours.addTextChangedListener(watcher)
        etMinutes.addTextChangedListener(watcher)
        etSeconds.addTextChangedListener(watcher)
        etCustomApiUrl.addTextChangedListener(watcher)
        etCustomApiKey.addTextChangedListener(watcher)

        // Korea Investment & Securities keys: saved and applied immediately
        val kisChanged = {
            saveAllPreferences()
            MarketRepository.initKisFromPrefs(getAppPrefs())
            lastKisTest = null
            renderKisStatus()
        }
        val kisWatcher = object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: android.text.Editable?) {
                kisChanged()
            }
        }
        etKisAppKey.addTextChangedListener(kisWatcher)
        etKisAppSecret.addTextChangedListener(kisWatcher)
        cbKisEnabled.setOnCheckedChangeListener { _, _ -> kisChanged() }
    }

    private fun updateIntervalSavedStatusText() {
        if (!::tvIntervalSavedStatus.isInitialized) return
        val h = etHours.text?.toString()?.trim()?.toIntOrNull() ?: 0
        val m = etMinutes.text?.toString()?.trim()?.toIntOrNull() ?: 0
        val s = etSeconds.text?.toString()?.trim()?.toIntOrNull() ?: 0
        tvIntervalSavedStatus.text = if (currentLang == "EN") {
            "Saved Interval: ${h}h ${m}m ${s}s"
        } else {
            "적용된 반복주기: ${h}시간 ${m}분 ${s}초"
        }
    }

    private fun makeThemedSpinnerAdapter(items: List<String>): ArrayAdapter<String> {
        val activeTextColor = when (currentTheme) {
            "BLACK" -> Color.parseColor("#F8FAFC")
            "WHITE" -> Color.parseColor("#0F172A")
            else -> Color.parseColor("#4A2545")
        }
        return object : ArrayAdapter<String>(this, android.R.layout.simple_spinner_item, items) {
            override fun getView(position: Int, convertView: View?, parent: android.view.ViewGroup): View {
                val v = super.getView(position, convertView, parent) as TextView
                v.setTextColor(activeTextColor)
                v.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 12f)
                v.setTypeface(v.typeface, Typeface.BOLD)
                v.gravity = Gravity.CENTER
                v.textAlignment = View.TEXT_ALIGNMENT_CENTER
                v.setPadding(dp(4), 0, dp(4), 0)
                return v
            }

            override fun getDropDownView(position: Int, convertView: View?, parent: android.view.ViewGroup): View {
                val v = super.getDropDownView(position, convertView, parent) as TextView
                val isDark = currentTheme == "BLACK"
                v.setBackgroundColor(if (isDark) Color.parseColor("#1E293B") else Color.parseColor("#FFFFFF"))
                v.setTextColor(if (isDark) Color.parseColor("#F8FAFC") else activeTextColor)
                v.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 12f)
                v.setTypeface(v.typeface, Typeface.BOLD)
                v.gravity = Gravity.CENTER
                v.textAlignment = View.TEXT_ALIGNMENT_CENTER
                return v
            }
        }.also { it.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item) }
    }

    private fun setupSpinners() {
        val tfLabels = timeframeOptions.map { if (currentLang == "EN") it.labelEn else it.labelKo }
        val tfAdapter = makeThemedSpinnerAdapter(tfLabels)
        spnTimeframe.adapter = tfAdapter
        val defaultTfIdx = timeframeOptions.indexOfFirst { it.key == selectedTimeframeKey }.coerceAtLeast(0)
        spnTimeframe.setSelection(defaultTfIdx, false)

        refreshChartTargetSpinner()
    }

    private data class ChartTargetEntry(val key: String, val display: String)

    private fun chartKeyOf(item: WatchlistItem): String = when (item.ticker) {
        MarketRepository.TICKER_BINANCE -> "BINANCE_BTC"
        MarketRepository.TICKER_UPBIT -> "UPBIT_BTC"
        else -> "STOCK:${item.ticker}"
    }

    private fun chartUnitOfKey(key: String): String = when {
        key == "UPBIT_BTC" -> "KRW"
        key == "BINANCE_BTC" -> "USD"
        key.startsWith("STOCK:") -> {
            val t = key.removePrefix("STOCK:")
            when {
                indexList.any { it.ticker.equals(t, true) } || MarketRepository.looksLikeIndexTicker(t) -> "PTS"
                t.endsWith(".KS") || t.endsWith(".KQ") -> "KRW"
                else -> "USD"
            }
        }
        else -> "USD"
    }

    private fun getChartTargetEntries(): List<ChartTargetEntry> {
        val en = currentLang == "EN"
        val list = mutableListOf<ChartTargetEntry>()
        indexList.forEach { item ->
            val disp = when (item.ticker) {
                MarketRepository.TICKER_UPBIT -> if (en) "Upbit BTC (KRW)" else "Upbit BTC (원화)"
                MarketRepository.TICKER_BINANCE -> if (en) "Binance BTC (USD)" else "Binance BTC (달러)"
                else -> "${item.companyName} (${item.ticker})"
            }
            list.add(ChartTargetEntry(chartKeyOf(item), disp))
        }
        watchlist.forEach { item ->
            list.add(ChartTargetEntry("STOCK:${item.ticker}", "${item.companyName} (${item.ticker})"))
        }
        if (list.isEmpty()) list.add(ChartTargetEntry("BINANCE_BTC", if (en) "Binance BTC (USD)" else "Binance BTC (달러)"))
        return list
    }

    private fun priceForChartKey(key: String, snap: MarketSnapshot): Double = when {
        key == "UPBIT_BTC" -> snap.upbitBtcKrw
        key == "BINANCE_BTC" -> snap.binanceBtcUsd
        key.startsWith("STOCK:") -> {
            val t = key.removePrefix("STOCK:")
            (snap.indices.firstOrNull { it.ticker.equals(t, true) } ?: snap.stocks.firstOrNull { it.ticker.equals(t, true) })
                ?.currentPrice ?: 0.0
        }
        else -> 0.0
    }

    private fun chartTitleOf(key: String, tfLabel: String): String = when {
        key == "BINANCE_BTC" -> "Binance BTC $tfLabel"
        key.startsWith("STOCK:") -> "${key.removePrefix("STOCK:")} $tfLabel"
        else -> "Upbit BTC $tfLabel"
    }

    /** blocking: call from a background thread */
    private fun fetchChartSeriesBlocking(key: String, tfKey: String): List<ChartPoint> = when {
        key == "BINANCE_BTC" -> MarketRepository.fetchBinanceCandles(tfKey)
        key.startsWith("STOCK:") -> MarketRepository.fetchStockCandles(key.removePrefix("STOCK:"), tfKey)
        else -> MarketRepository.fetchUpbitCandles(tfKey)
    }

    private fun formatChartPrice(value: Double, unit: String): String = when (unit) {
        "KRW" -> MarketRepository.formatKrw(value, currentLang)
        "PTS" -> MarketRepository.formatPoints(value, currentLang)
        else -> MarketRepository.formatUsd(value, currentLang, fixed2 = true)
    }

    private fun applyChartMode() {
        priceChartView.candleMode = chartCandleMode
        btnChartMode.setImageResource(if (chartCandleMode) R.drawable.ic_action_chart_candle else R.drawable.ic_action_chart_line)
        if (selectedTimeframeKey == "realtime") loadSelectedChart()
    }

    private fun refreshChartTargetSpinner() {
        val entries = getChartTargetEntries()
        val adapter = makeThemedSpinnerAdapter(entries.map { it.display })
        spnChartTarget.adapter = adapter
        val before = selectedChartTargetKey
        val idx = entries.indexOfFirst { it.key == selectedChartTargetKey }.coerceAtLeast(0)
        selectedChartTargetKey = entries[idx].key
        spnChartTarget.setSelection(idx, false)
        if (before != selectedChartTargetKey && ::priceChartView.isInitialized) loadSelectedChart()
    }

    private fun goHomeFromSettings() {
        customApiUrl = etCustomApiUrl.text.toString().trim()
        customApiKey = etCustomApiKey.text.toString().trim()
        isReorderMode = false
        selectedReorderIndex = null
        draggingIndex = null
        hasMovedDuringDrag = false
        tvReorderGuide.visibility = View.GONE
        updateReorderButtonVisual()
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? android.view.inputmethod.InputMethodManager
        imm?.hideSoftInputFromWindow(settingsScreenScroll.windowToken, 0)
        currentFocus?.clearFocus()
        settingsScreenScroll.visibility = View.GONE
        homeScreenScroll.visibility = View.VISIBLE
        backCallback.isEnabled = false
        saveAllPreferences()
        refreshChartTargetSpinner()
        renderAllHomeCards()
        refreshMarket(speakOut = false, sendPush = false)
        loadSelectedChart()
    }

    private fun openSettingsScreen() {
        backCallback.isEnabled = true
        homeScreenScroll.visibility = View.GONE
        settingsScreenScroll.visibility = View.VISIBLE
        isReorderMode = false
        selectedReorderIndex = null
        draggingIndex = null
        hasMovedDuringDrag = false
        tvReorderGuide.visibility = View.GONE
        updateReorderButtonVisual()
        renderWatchlistEditor()
    }

    private fun setupListeners() {
        tvMarqueeTitle.setOnClickListener { openWatchlistConfigPopup("INDEX") }
        btnQuickEditIndex.setOnClickListener { openWatchlistConfigPopup("INDEX") }
        tabConfigStocks.setOnClickListener { switchConfigTab("STOCK") }
        tabConfigIndices.setOnClickListener { switchConfigTab("INDEX") }
        btnIndexPresets.setOnClickListener { showIndexPresetSheet() }
        hdrBoard.setOnClickListener { toggleAllFlag("BOARD") }
        hdrRepeat.setOnClickListener { toggleAllFlag("REPEAT") }
        hdrTarget.setOnClickListener { toggleAllFlag("TARGET") }
        btnChartMode.setOnClickListener {
            chartCandleMode = !chartCandleMode
            saveAllPreferences()
            applyChartMode()
        }

        findViewById<ImageButton>(R.id.btnOpenSettings).setOnClickListener {
            openSettingsScreen()
        }

        btnQuickEditWatchlist.setOnClickListener { openWatchlistConfigPopup("STOCK") }
        btnCloseWatchlistConfig.setOnClickListener { closeWatchlistConfigPopup() }
        overlayWatchlistConfig.setOnClickListener { closeWatchlistConfigPopup() }
        btnWatchBackup.setOnClickListener { showBackupExportDialog() }
        btnWatchRestore.setOnClickListener { showRestoreSheet() }
        btnOpenGuide.setOnClickListener { showGuideSheet() }
        btnOpenApiGuide.setOnClickListener { showApiGuideSheet() }
        btnKisTest.setOnClickListener { runKisTest() }
        btnKisGuide.setOnClickListener { showKisGuideSheet() }

        findViewById<ImageButton>(R.id.btnBackToHome).setOnClickListener {
            goHomeFromSettings()
        }

        findViewById<ImageButton>(R.id.btnExitApp).setOnClickListener {
            isAlertRunning = false
            isScreenActive = false
            stopBackgroundVoiceAlertService()
            handler.removeCallbacksAndMessages(null)
            tts?.stop()
            tts?.shutdown()
            finishAffinity()
        }

        btnHomeAlarmToggle.setOnClickListener {
            setAlertRunningState(!isAlertRunning, showToast = true)
        }

        btnHomeTargetToggle.setOnClickListener {
            setTargetAlertEnabled(!isTargetAlertEnabled, showToast = true)
        }

        swSettingsAlertEnabled.setOnCheckedChangeListener { _, isChecked ->
            if (isSyncingAlertSwitch) return@setOnCheckedChangeListener
            setAlertRunningState(isChecked, showToast = true)
        }

        swTargetAlertEnabled.setOnCheckedChangeListener { _, isChecked ->
            if (isSyncingAlertSwitch) return@setOnCheckedChangeListener
            setTargetAlertEnabled(isChecked, showToast = true)
        }

        btnApplyInterval.setOnClickListener {
            val h = (etHours.text?.toString()?.trim()?.toIntOrNull() ?: 0).coerceAtLeast(0)
            val m = (etMinutes.text?.toString()?.trim()?.toIntOrNull() ?: 0).coerceAtLeast(0)
            val s = (etSeconds.text?.toString()?.trim()?.toIntOrNull() ?: 0).coerceAtLeast(0)
            val totalSec = h * 3600 + m * 60 + s
            if (totalSec <= 0) {
                etHours.setText("0")
                etMinutes.setText("1")
                etSeconds.setText("0")
            } else {
                etHours.setText(h.toString())
                etMinutes.setText(m.toString())
                etSeconds.setText(s.toString())
            }
            saveAllPreferences()
            updateIntervalSavedStatusText()
            val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? android.view.inputmethod.InputMethodManager
            imm?.hideSoftInputFromWindow(etSeconds.windowToken, 0)
            etHours.clearFocus()
            etMinutes.clearFocus()
            etSeconds.clearFocus()
            if (isAlertRunning) {
                handler.removeCallbacks(alertRunnable)
                handler.post(alertRunnable)
            }
            val msg = if (currentLang == "EN") {
                "Interval saved (${etHours.text}h ${etMinutes.text}m ${etSeconds.text}s)"
            } else {
                "반복주기가 저장되었습니다 (${etHours.text}시간 ${etMinutes.text}분 ${etSeconds.text}초)"
            }
            Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
        }

        btnToggleReorderMode.setOnClickListener {
            isReorderMode = !isReorderMode
            selectedReorderIndex = null
            draggingIndex = null
            hasMovedDuringDrag = false
            tvReorderGuide.visibility = if (isReorderMode) View.VISIBLE else View.GONE
            updateReorderButtonVisual()
            Toast.makeText(
                this,
                if (isReorderMode) {
                    if (currentLang == "EN") "Reorder mode ON" else "순서편집 모드 ON"
                } else {
                    if (currentLang == "EN") "Reorder mode OFF" else "순서편집 모드 OFF"
                },
                Toast.LENGTH_SHORT
            ).show()
            renderWatchlistEditor()
        }

        findViewById<ImageButton>(R.id.btnRefreshChart).setOnClickListener {
            loadSelectedChart()
            refreshMarket(speakOut = false, sendPush = false)
            restartChartAutoRefresh()
        }

        spnChartTarget.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                val entries = getChartTargetEntries()
                if (position in entries.indices) {
                    selectedChartTargetKey = entries[position].key
                    saveAllPreferences()
                    latestSnapshot?.let { snap ->
                        val nowStr = SimpleDateFormat("HH:mm:ss", Locale.KOREA).format(Date())
                        val krwFmt = NumberFormat.getNumberInstance(Locale.KOREA)
                        val usdFmt = NumberFormat.getNumberInstance(Locale.US).apply {
                            minimumFractionDigits = 2
                            maximumFractionDigits = 2
                        }
                        when {
                            selectedChartTargetKey == "UPBIT_BTC" && snap.upbitBtcKrw > 0.0 -> {
                                val p = MarketRepository.formatKrw(snap.upbitBtcKrw, currentLang)
                                tvChartCurrentPrice.text = p
                                tvChartSelectedPrice.text = "-"
                            }
                            selectedChartTargetKey == "BINANCE_BTC" && snap.binanceBtcUsd > 0.0 -> {
                                val p = "$${usdFmt.format(snap.binanceBtcUsd)}"
                                tvChartCurrentPrice.text = p
                                tvChartSelectedPrice.text = "-"
                            }
                        }
                    }
                    loadSelectedChart()
                }
            }
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }

        spnTimeframe.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                if (position in timeframeOptions.indices) {
                    selectedTimeframeKey = timeframeOptions[position].key
                    saveAllPreferences()
                    loadSelectedChart()
                    restartChartAutoRefresh()
                }
            }
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }

        findViewById<ImageButton>(R.id.btnAddWatchItem).setOnClickListener {
            val raw = etNewTicker.text.toString().trim()
            if (raw.isEmpty()) return@setOnClickListener
            val looksLikeCode = Regex("^[A-Za-z0-9.\\-=^]+$").matches(raw)
            if (!looksLikeCode) {
                Toast.makeText(
                    this,
                    if (currentLang == "EN") "Pick a stock from the search results below" else "아래 검색 결과에서 종목을 선택해 주세요",
                    Toast.LENGTH_SHORT
                ).show()
                return@setOnClickListener
            }
            val symbol = if (Regex("^\\d{6}$").matches(raw)) {
                lastSearchHits.firstOrNull { it.symbol.startsWith(raw) }?.symbol ?: "$raw.KS"
            } else {
                raw
            }
            if (addWatchItem(symbol, etNewCompanyName.text.toString())) {
                clearTickerInputs()
                hideKeyboardFrom(etNewTicker)
            }
        }

        seekSpeechRate.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                speechRate = 0.5f + (progress * 0.1f)
                tvSpeechRateLabel.text = if (currentLang == "EN") {
                    String.format(Locale.US, "Voice Speed: %.1fx", speechRate)
                } else {
                    String.format(Locale.KOREA, "음성 속도: %.1fx", speechRate)
                }
                if (fromUser) saveAllPreferences()
            }
            override fun onStartTrackingTouch(sb: SeekBar?) {}
            override fun onStopTrackingTouch(sb: SeekBar?) {}
        })

        findViewById<ImageButton>(R.id.btnSpeakNow).setOnClickListener {
            refreshMarket(speakOut = true, sendPush = false)
        }

        findViewById<ImageButton>(R.id.btnTestCustomApi).setOnClickListener {
            val url = etCustomApiUrl.text.toString().trim()
            val key = etCustomApiKey.text.toString().trim()
            scope.launch {
                val ok = withContext(Dispatchers.IO) { MarketRepository.testCustomApi(url, key) }
                customApiUrl = url
                customApiKey = key
                saveAllPreferences()
                customApiStatusCode = if (ok) 1 else 2
                renderCustomApiStatus()
            }
        }
    }


    private fun setAlertRunningState(enabled: Boolean, showToast: Boolean) {
        isAlertRunning = enabled
        updateAlarmIconVisual()
        handler.removeCallbacks(alertRunnable)
        if (isAlertRunning) {
            handler.post(alertRunnable)
        } else {
            tts?.stop()
        }
        if (showToast) {
            Toast.makeText(
                this,
                if (currentLang == "EN") (if (enabled) "Repeat alert ON" else "Repeat alert OFF")
                else (if (enabled) "반복 알림 ON" else "반복 알림 OFF"),
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    private fun setTargetAlertEnabled(enabled: Boolean, showToast: Boolean) {
        isTargetAlertEnabled = enabled
        if (enabled) {
            // re-baseline the crossing state so nothing fires for a move that happened while it was off
            indexList = indexList.map { it.copy(targetSide = 0) }.toMutableList()
        }
        saveAllPreferences()
        updateAlarmIconVisual()
        if (showToast) {
            Toast.makeText(
                this,
                if (currentLang == "EN") (if (enabled) "Target alert ON" else "Target alert OFF")
                else (if (enabled) "지정가 알림 ON" else "지정가 알림 OFF"),
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    private fun styleToggleButton(btn: ImageButton, on: Boolean) {
        val tc = themeColors()
        if (currentTheme == "PINK") {
            btn.setBackgroundResource(R.drawable.btn_3d_rose)
            btn.imageTintList = ColorStateList.valueOf(Color.parseColor(if (on) "#9F3A52" else "#B4697B"))
        } else {
            btn.setBackgroundResource(tc.btnSecondaryBg)
            btn.imageTintList = ColorStateList.valueOf(if (on) tc.accent else tc.hintText)
        }
        btn.alpha = if (on) 1.0f else 0.78f
    }

    private fun updateAlarmIconVisual() {
        styleToggleButton(btnHomeAlarmToggle, isAlertRunning)
        styleToggleButton(btnHomeTargetToggle, isTargetAlertEnabled)

        if (::swSettingsAlertEnabled.isInitialized) {
            val en = currentLang == "EN"
            isSyncingAlertSwitch = true
            swSettingsAlertEnabled.isChecked = isAlertRunning
            swSettingsAlertEnabled.text = if (en) {
                if (isAlertRunning) "🔔 Repeat alert ON" else "🔔 Repeat alert OFF"
            } else {
                if (isAlertRunning) "🔔 반복 알림 ON" else "🔔 반복 알림 OFF"
            }
            swTargetAlertEnabled.isChecked = isTargetAlertEnabled
            swTargetAlertEnabled.text = if (en) {
                if (isTargetAlertEnabled) "🎯 Target alert ON" else "🎯 Target alert OFF"
            } else {
                if (isTargetAlertEnabled) "🎯 지정가 알림 ON" else "🎯 지정가 알림 OFF"
            }
            isSyncingAlertSwitch = false
        }
    }

    private fun updateReorderButtonVisual() {
        val isDark = currentTheme == "BLACK"
        val isWhite = currentTheme == "WHITE"
        val resId = when {
            isDark -> R.drawable.btn_reorder_black
            isWhite -> R.drawable.btn_reorder_white
            else -> R.drawable.btn_reorder_pink
        }
        btnToggleReorderMode.setBackgroundResource(resId)
        val tintCol = when {
            isReorderMode -> Color.parseColor("#FDE047")
            isDark -> Color.parseColor("#F8FAFC")
            else -> Color.parseColor("#1E293B")
        }
        btnToggleReorderMode.imageTintList = ColorStateList.valueOf(tintCol)
    }

    private data class ThemeColors(
        val primaryText: Int,
        val secondaryText: Int,
        val hintText: Int,
        val dialogSub: Int,
        val accent: Int,
        val up: Int,
        val down: Int,
        val btnPrimaryBg: Int,
        val btnPrimaryText: Int,
        val btnSecondaryBg: Int,
        val btnSecondaryText: Int,
        val inputBg: Int,
        val dialogBg: Int
    )

    private fun themeColors(): ThemeColors = when (currentTheme) {
        "BLACK" -> ThemeColors(
            primaryText = Color.parseColor("#F8FAFC"),
            secondaryText = Color.parseColor("#CBD5E1"),
            hintText = Color.parseColor("#94A3B8"),
            dialogSub = Color.parseColor("#94A3B8"),
            accent = Color.parseColor("#38BDF8"),
            up = Color.parseColor("#4ADE80"),
            down = Color.parseColor("#FB7185"),
            btnPrimaryBg = R.drawable.btn_theme_primary_black,
            btnPrimaryText = Color.parseColor("#0F172A"),
            btnSecondaryBg = R.drawable.btn_theme_secondary_black,
            btnSecondaryText = Color.parseColor("#F8FAFC"),
            inputBg = R.drawable.bg_input_black,
            dialogBg = R.drawable.bg_black_sharp_card
        )
        "WHITE" -> ThemeColors(
            primaryText = Color.parseColor("#0F172A"),
            secondaryText = Color.parseColor("#475569"),
            hintText = Color.parseColor("#64748B"),
            dialogSub = Color.parseColor("#475569"),
            accent = Color.parseColor("#2563EB"),
            up = Color.parseColor("#15803D"),
            down = Color.parseColor("#BE123C"),
            btnPrimaryBg = R.drawable.btn_theme_primary_white,
            btnPrimaryText = Color.parseColor("#FFFFFF"),
            btnSecondaryBg = R.drawable.btn_theme_secondary_white,
            btnSecondaryText = Color.parseColor("#0F172A"),
            inputBg = R.drawable.bg_input_white,
            dialogBg = R.drawable.bg_white_sharp_card
        )
        else -> ThemeColors(
            primaryText = Color.parseColor("#4A2545"),
            secondaryText = Color.parseColor("#6B7280"),
            hintText = Color.parseColor("#9CA3AF"),
            dialogSub = Color.parseColor("#7A4973"),
            accent = Color.parseColor("#EC4899"),
            up = Color.parseColor("#15803D"),
            down = Color.parseColor("#BE123C"),
            btnPrimaryBg = R.drawable.btn_theme_primary_pink,
            btnPrimaryText = Color.parseColor("#FFFFFF"),
            btnSecondaryBg = R.drawable.btn_theme_secondary_pink,
            btnSecondaryText = Color.parseColor("#9D174D"),
            inputBg = R.drawable.bg_input_pink,
            dialogBg = R.drawable.bg_pastel_pink_card
        )
    }

    private data class IconBtnSpec(val id: Int, val pinkBg: Int, val pinkTint: String, val primary: Boolean)

    private fun applyIconButtonTheme() {
        val tc = themeColors()
        val specs = listOf(
            IconBtnSpec(R.id.btnOpenSettings, R.drawable.btn_3d_lavender, "#5B4B8A", false),
            IconBtnSpec(R.id.btnExitApp, R.drawable.btn_3d_rose, "#9F3A52", false),
            IconBtnSpec(R.id.btnRefreshChart, R.drawable.btn_3d_lavender, "#4C3D7A", false),
            IconBtnSpec(R.id.btnChartMode, R.drawable.btn_3d_lavender, "#4C3D7A", false),
            IconBtnSpec(R.id.btnQuickEditIndex, R.drawable.btn_3d_lavender, "#4C3D7A", false),
            IconBtnSpec(R.id.btnQuickEditWatchlist, R.drawable.btn_3d_lavender, "#4C3D7A", false),
            IconBtnSpec(R.id.btnTestCustomApi, R.drawable.btn_3d_lavender, "#5B4B8A", false),
            IconBtnSpec(R.id.btnBackToHome, R.drawable.btn_3d_pink, "#FFFFFF", true),
            IconBtnSpec(R.id.btnSpeakNow, R.drawable.btn_3d_peach, "#FFFFFF", true),
            IconBtnSpec(R.id.btnAddWatchItem, R.drawable.btn_3d_pink, "#FFFFFF", true)
        )
        specs.forEach { sp ->
            val b = findViewById<ImageButton>(sp.id)
            if (currentTheme == "PINK") {
                b.setBackgroundResource(sp.pinkBg)
                b.imageTintList = ColorStateList.valueOf(Color.parseColor(sp.pinkTint))
            } else {
                b.setBackgroundResource(if (sp.primary) tc.btnPrimaryBg else tc.btnSecondaryBg)
                b.imageTintList = ColorStateList.valueOf(if (sp.primary) tc.btnPrimaryText else tc.btnSecondaryText)
            }
        }
        // text buttons (plain TextViews, so no Material tint is painted over the 3D background)
        listOf(
            Pair(btnApplyInterval, true),
            Pair(btnOpenGuide, true),
            Pair(btnOpenApiGuide, false),
            Pair(btnKisTest, true),
            Pair(btnKisGuide, false),
            Pair(btnCloseWatchlistConfig, false),
            Pair(btnWatchBackup, false),
            Pair(btnWatchRestore, false),
            Pair(btnIndexPresets, false),
            Pair(hdrBoard, false),
            Pair(hdrRepeat, false),
            Pair(hdrTarget, false)
        ).forEach { (v, primary) ->
            v.setBackgroundResource(if (primary) tc.btnPrimaryBg else tc.btnSecondaryBg)
            v.setTextColor(if (primary) tc.btnPrimaryText else tc.btnSecondaryText)
        }
        findViewById<TextView>(R.id.tvGuideDesc).setTextColor(tc.secondaryText)
        findViewById<TextView>(R.id.tvEditorHeaderHint).setTextColor(tc.secondaryText)
        updateConfigTabsUi()
        findViewById<TextView>(R.id.tvAppVersion).setTextColor(tc.hintText)
    }

    private class DialogCtl(private val onDismiss: () -> Unit) {
        var setInput: (String) -> Unit = {}
        fun dismiss() = onDismiss()
    }

    private class DialogBtn(val label: String, val primary: Boolean, val action: (DialogCtl, String) -> Unit)

    private class ZoomData(
        val title: String,
        val big: String,
        val bigColor: Int,
        val sub: String?,
        val subColor: Int,
        val targetNote: String,
        val item: WatchlistItem? = null
    )

    /**
     * Keeps [root] clear of the system bars and of the keyboard (edge-to-edge on Android 15 does not resize the window).
     * With the keyboard animation API the padding follows every frame; otherwise it is animated here, so the content
     * always glides instead of jumping.
     */
    private fun attachImePadding(window: android.view.Window?, root: View) {
        if (window != null) androidx.core.view.WindowCompat.setDecorFitsSystemWindows(window, false)
        var sysL = 0
        var sysT = 0
        var sysR = 0
        var currentBottom = 0
        var first = true
        var imeAnimating = false
        var animator: android.animation.ValueAnimator? = null
        fun setBottom(b: Int) {
            currentBottom = b
            root.setPadding(sysL, sysT, sysR, b)
        }
        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val sys = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            sysL = sys.left
            sysT = sys.top
            sysR = sys.right
            val target = maxOf(sys.bottom, ime.bottom)
            when {
                first -> {
                    first = false
                    setBottom(target)
                }
                imeAnimating -> setBottom(currentBottom)
                target != currentBottom -> {
                    animator?.cancel()
                    animator = android.animation.ValueAnimator.ofInt(currentBottom, target).apply {
                        duration = 260L
                        interpolator = android.view.animation.DecelerateInterpolator(1.6f)
                        addUpdateListener { setBottom(it.animatedValue as Int) }
                        start()
                    }
                }
                else -> setBottom(currentBottom)
            }
            insets
        }
        ViewCompat.setWindowInsetsAnimationCallback(
            root,
            object : androidx.core.view.WindowInsetsAnimationCompat.Callback(
                androidx.core.view.WindowInsetsAnimationCompat.Callback.DISPATCH_MODE_CONTINUE_ON_SUBTREE
            ) {
                override fun onPrepare(animation: androidx.core.view.WindowInsetsAnimationCompat) {
                    imeAnimating = true
                    animator?.cancel()
                }

                override fun onProgress(
                    insets: WindowInsetsCompat,
                    runningAnimations: MutableList<androidx.core.view.WindowInsetsAnimationCompat>
                ): WindowInsetsCompat {
                    val sys = insets.getInsets(WindowInsetsCompat.Type.systemBars())
                    val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
                    setBottom(maxOf(sys.bottom, ime.bottom))
                    return insets
                }

                override fun onEnd(animation: androidx.core.view.WindowInsetsAnimationCompat) {
                    imeAnimating = false
                }
            }
        )
    }

    /**
     * Dialog variant: the card stays centred and is lifted (translationY, animated) just enough to clear the keyboard,
     * then glides back when the keyboard goes away. Returns a function that re-evaluates the lift (call it after the
     * card changes height).
     */
    private fun attachImeLift(window: android.view.Window?, sv: View, wrapper: View, container: View): () -> Unit {
        if (window != null) androidx.core.view.WindowCompat.setDecorFitsSystemWindows(window, false)
        (sv as? android.view.ViewGroup)?.clipToPadding = false
        var lastInsets: WindowInsetsCompat? = null
        var lastShift = 0f
        fun update() {
            val insets = lastInsets ?: return
            val sys = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            sv.setPadding(sys.left, sys.top, sys.right, sys.bottom)
            val areaH = sv.height - sys.top - sys.bottom
            if (areaH <= 0 || container.height <= 0) return
            val cTop = if (container.height >= areaH) sys.top.toFloat() else sys.top + (areaH - container.height) / 2f
            val cBottom = cTop + container.height
            val keyboardTop = sv.height - ime.bottom - dp(12)
            val wanted = if (ime.bottom > sys.bottom) (cBottom - keyboardTop).coerceAtLeast(0f) else 0f
            val maxShift = (cTop - sys.top - dp(8)).coerceAtLeast(0f)
            val shift = wanted.coerceAtMost(maxShift)
            if (Math.abs(shift - lastShift) > 0.5f) {
                lastShift = shift
                wrapper.animate().cancel()
                wrapper.animate()
                    .translationY(-shift)
                    .setDuration(if (shift > 0f) 300L else 260L)
                    .setInterpolator(android.view.animation.DecelerateInterpolator(1.8f))
                    .start()
            }
        }
        ViewCompat.setOnApplyWindowInsetsListener(sv) { _, insets ->
            lastInsets = insets
            update()
            insets
        }
        return { update() }
    }

    /** smooth show / hide of a block: the height grows and the content fades in (and the reverse) */
    private fun animateExpand(panel: View, show: Boolean, onEnd: (() -> Unit)? = null) {
        val parent = panel.parent as? View
        val availW = ((parent?.width ?: panel.width) - (parent?.paddingLeft ?: 0) - (parent?.paddingRight ?: 0)).coerceAtLeast(1)
        val full: Int
        if (show) {
            panel.visibility = View.VISIBLE
            panel.measure(
                View.MeasureSpec.makeMeasureSpec(availW, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
            )
            full = panel.measuredHeight
            panel.layoutParams.height = 0
            panel.alpha = 0f
            panel.requestLayout()
        } else {
            full = panel.height
        }
        val from = if (show) 0 else full
        val to = if (show) full else 0
        android.animation.ValueAnimator.ofInt(from, to).apply {
            duration = if (show) 300L else 230L
            interpolator = if (show) android.view.animation.DecelerateInterpolator(1.6f)
            else android.view.animation.AccelerateDecelerateInterpolator()
            addUpdateListener { va ->
                panel.layoutParams.height = va.animatedValue as Int
                panel.alpha = if (show) va.animatedFraction else 1f - va.animatedFraction
                panel.requestLayout()
            }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: android.animation.Animator) {
                    panel.layoutParams.height = android.view.ViewGroup.LayoutParams.WRAP_CONTENT
                    panel.alpha = 1f
                    if (!show) panel.visibility = View.GONE
                    panel.requestLayout()
                    onEnd?.invoke()
                }
            })
            start()
        }
    }

    /** full-screen translucent host that centres [container] and moves it above the keyboard */
    private fun showCenteredDialog(container: View, widthFrac: Float): android.app.Dialog {
        val dlg = android.app.Dialog(this, android.R.style.Theme_Translucent_NoTitleBar)
        val sv = ScrollView(this).apply {
            isFillViewport = true
            isVerticalScrollBarEnabled = false
            isClickable = true
        }
        val wrapper = FrameLayout(this)
        val w = (resources.displayMetrics.widthPixels * widthFrac).toInt()
        wrapper.addView(container, FrameLayout.LayoutParams(w, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        sv.addView(wrapper, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.WRAP_CONTENT
        ))
        container.isClickable = true
        dlg.setContentView(sv)
        dlg.window?.apply {
            setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
            setLayout(android.view.WindowManager.LayoutParams.MATCH_PARENT, android.view.WindowManager.LayoutParams.MATCH_PARENT)
            addFlags(android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            setDimAmount(0.6f)
            setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        }
        attachImeLift(dlg.window, sv, wrapper, container)
        sv.setOnClickListener { dlg.dismiss() }
        dlg.show()
        ViewCompat.requestApplyInsets(sv)
        return dlg
    }

    private fun makeThemedButton(label: String, primary: Boolean, small: Boolean = false): TextView {
        val tc = themeColors()
        return TextView(this).apply {
            text = label
            textSize = if (small) 12f else 12.5f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(if (primary) tc.btnPrimaryText else tc.btnSecondaryText)
            setBackgroundResource(if (primary) tc.btnPrimaryBg else tc.btnSecondaryBg)
            gravity = Gravity.CENTER
            maxLines = 1
            // the lower 4dp of the 3D drawable is the shadow, so the bottom padding is 4dp larger
            if (small) setPadding(dp(10), dp(2), dp(10), dp(6)) else setPadding(dp(8), dp(7), dp(8), dp(11))
            isClickable = true
            isFocusable = true
        }
    }

    private fun hideKeyboardFrom(v: View?) {
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? android.view.inputmethod.InputMethodManager
        imm?.hideSoftInputFromWindow((v ?: window.decorView).windowToken, 0)
    }

    private fun buildDialogContainer(): LinearLayout {
        val tc = themeColors()
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(tc.dialogBg)
            setPadding(dp(20), dp(18), dp(20), dp(18))
        }
    }

    private fun dialogTitleView(text: String): TextView {
        val tc = themeColors()
        return TextView(this).apply {
            this.text = text
            textSize = 16f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(tc.primaryText)
            setPadding(0, 0, 0, dp(10))
        }
    }

    /** Simple themed popup (confirmations, text input). */
    private fun showThemedDialog(
        title: String,
        subtitle: String? = null,
        message: String? = null,
        inputHint: String? = null,
        inputInitial: String = "",
        multiline: Boolean = false,
        buttons: List<DialogBtn>
    ) {
        val tc = themeColors()
        val container = buildDialogContainer()
        container.addView(dialogTitleView(title))
        if (subtitle != null) {
            container.addView(TextView(this).apply {
                text = subtitle
                textSize = 12.5f
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(tc.dialogSub)
                setPadding(0, 0, 0, dp(8))
            })
        }
        if (message != null) {
            container.addView(TextView(this).apply {
                text = message
                textSize = 13f
                setTextColor(tc.primaryText)
                setPadding(0, 0, 0, dp(6))
            })
        }
        val input: EditText? = if (inputHint == null) null else {
            EditText(this).apply {
                if (multiline) {
                    inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE
                    minLines = 5
                    maxLines = 8
                    gravity = Gravity.TOP or Gravity.START
                } else {
                    inputType = android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL
                    setSingleLine(true)
                }
                hint = inputHint
                setText(inputInitial)
                setSelection(text.length)
                textSize = 15f
                setTextColor(tc.primaryText)
                setHintTextColor(tc.hintText)
                setBackgroundResource(tc.inputBg)
                setPadding(dp(12), dp(10), dp(12), dp(10))
                highlightColor = (tc.accent and 0x00FFFFFF) or 0x55000000
            }
        }
        if (input != null) {
            container.addView(input, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ))
        }
        var dialogRef: android.app.Dialog? = null
        val ctl = DialogCtl { dialogRef?.dismiss() }
        if (input != null) {
            ctl.setInput = { t ->
                input.setText(t)
                input.setSelection(input.text.length)
            }
        }
        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
            setPadding(0, dp(14), 0, 0)
        }
        buttons.forEachIndexed { i, btn ->
            val b = makeThemedButton(btn.label, btn.primary)
            b.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                if (i > 0) marginStart = dp(6)
            }
            b.setOnClickListener { btn.action(ctl, input?.text?.toString()?.trim() ?: "") }
            btnRow.addView(b)
        }
        container.addView(btnRow)
        dialogRef = showCenteredDialog(container, 0.88f)
        if (input != null) {
            input.requestFocus()
            dialogRef.window?.setSoftInputMode(
                android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE or
                    android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE
            )
        }
    }

    /** Themed popup with scrollable custom content (guide, backup lists ...). */
    private fun showThemedSheet(
        title: String,
        build: (LinearLayout, DialogCtl) -> Unit,
        buttons: List<DialogBtn>,
        maxHeightFrac: Float = 0.62f
    ) {
        val container = buildDialogContainer()
        container.addView(dialogTitleView(title))
        val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val sv = MaxHeightScrollView(this, (resources.displayMetrics.heightPixels * maxHeightFrac).toInt()).apply {
            isVerticalScrollBarEnabled = false
            addView(content)
        }
        container.addView(sv, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ))
        var dialogRef: android.app.Dialog? = null
        val ctl = DialogCtl { dialogRef?.dismiss() }
        build(content, ctl)
        if (buttons.isNotEmpty()) {
            val btnRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, dp(14), 0, 0)
            }
            buttons.forEachIndexed { i, btn ->
                val b = makeThemedButton(btn.label, btn.primary)
                b.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    if (i > 0) marginStart = dp(6)
                }
                b.setOnClickListener { btn.action(ctl, "") }
                btnRow.addView(b)
            }
            container.addView(btnRow)
        }
        dialogRef = showCenteredDialog(container, 0.92f)
    }

    private fun addSheetButton(parent: LinearLayout, label: String, primary: Boolean, onClick: () -> Unit) {
        val b = makeThemedButton(label, primary)
        b.layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(8) }
        b.setOnClickListener { onClick() }
        parent.addView(b)
    }

    private fun addSheetText(parent: LinearLayout, text: String, size: Float = 13f, bold: Boolean = false, color: Int? = null) {
        val tc = themeColors()
        parent.addView(TextView(this).apply {
            this.text = text
            textSize = size
            if (bold) setTypeface(typeface, Typeface.BOLD)
            setTextColor(color ?: tc.primaryText)
            setLineSpacing(dp(2).toFloat(), 1f)
            setPadding(0, dp(4), 0, dp(4))
        })
    }

    /**
     * Zoom popup: grows out of the tapped card to the centre of the screen and shrinks back on close.
     * - live prices (refreshed every ~2.5 s while open)
     * - price size: pinch / double-tap / A- A+, limited to the largest size that still fits
     * - the target price input is only shown after tapping the target line (so the keyboard stays away)
     */
    private fun showZoomDialog(
        source: View,
        live: () -> ZoomData,
        message: String?,
        inputHint: String,
        inputInitial: String,
        onClear: (DialogCtl) -> Unit,
        onSave: (DialogCtl, String) -> Unit
    ) {
        val tc = themeColors()
        val en = currentLang == "EN"
        val prefs = getAppPrefs()
        val dm = resources.displayMetrics
        val minSp = 16f
        val maxSp = 120f
        val defaultSp = 34f
        val subRatio = 0.42f
        val cardW = (dm.widthPixels * 0.88f).toInt()
        val availTextW = (cardW - dp(40)).toFloat()

        fun spToPx(sp: Float): Float =
            android.util.TypedValue.applyDimension(android.util.TypedValue.COMPLEX_UNIT_SP, sp, dm)

        val container = buildDialogContainer()

        val headerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val titleTv = TextView(this).apply {
            textSize = 14f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(tc.secondaryText)
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
        }
        headerRow.addView(titleTv, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        val btnFull = makeThemedButton(if (en) "Full" else "전체", false, true)
        val btnMinus = makeThemedButton("A−", false, true)
        val btnPlus = makeThemedButton("A+", false, true)
        headerRow.addView(btnFull, LinearLayout.LayoutParams(dp(50), dp(34)).apply { marginStart = dp(8) })
        headerRow.addView(btnMinus, LinearLayout.LayoutParams(dp(42), dp(34)).apply { marginStart = dp(6) })
        headerRow.addView(btnPlus, LinearLayout.LayoutParams(dp(42), dp(34)).apply { marginStart = dp(6) })
        container.addView(headerRow)

        val priceTv = TextView(this).apply {
            setTypeface(typeface, Typeface.BOLD)
            maxLines = 1
            setPadding(0, dp(8), 0, 0)
        }
        val subTv = TextView(this).apply {
            setTypeface(typeface, Typeface.BOLD)
            maxLines = 1
            setPadding(0, dp(2), 0, dp(8))
        }
        val hintTv = TextView(this).apply {
            text = if (en) "Pinch to resize · double-tap: max / default · A− A+ · Full: landscape full screen"
            else "두 손가락으로 크기 조절 · 두 번 탭: 최대/기본 · A− A+ · 전체: 가로 전체 화면"
            textSize = 11f
            setTextColor(tc.hintText)
            visibility = View.GONE
            setPadding(0, 0, 0, dp(8))
        }
        container.addView(priceTv)
        container.addView(subTv)
        container.addView(hintTv)

        val targetRow = TextView(this).apply {
            textSize = 13.5f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(tc.accent)
            setBackgroundResource(tc.inputBg)
            setPadding(dp(12), dp(11), dp(12), dp(11))
            isClickable = true
            isFocusable = true
        }
        container.addView(targetRow, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ))

        // --- target input (hidden until the target line is tapped)
        val expandPanel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            setPadding(0, dp(10), 0, 0)
        }
        if (message != null) {
            expandPanel.addView(TextView(this).apply {
                text = message
                textSize = 12f
                setTextColor(tc.secondaryText)
                setPadding(0, 0, 0, dp(8))
            })
        }
        val input = EditText(this).apply {
            inputType = android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL
            setSingleLine(true)
            imeOptions = EditorInfo.IME_ACTION_DONE
            hint = inputHint
            setText(inputInitial)
            setSelection(text.length)
            textSize = 15f
            setTextColor(tc.primaryText)
            setHintTextColor(tc.hintText)
            setBackgroundResource(tc.inputBg)
            setPadding(dp(12), dp(10), dp(12), dp(10))
            highlightColor = (tc.accent and 0x00FFFFFF) or 0x55000000
        }
        expandPanel.addView(input, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ))
        val expandBtnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(12), 0, 0)
        }
        val btnClear = makeThemedButton(if (en) "Clear" else "초기화", false)
        val btnCancel = makeThemedButton(if (en) "Cancel" else "취소", false)
        val btnSave = makeThemedButton(if (en) "Save" else "저장", true)
        listOf(btnClear, btnCancel, btnSave).forEachIndexed { i, b ->
            b.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                if (i > 0) marginStart = dp(6)
            }
            expandBtnRow.addView(b)
        }
        expandPanel.addView(expandBtnRow)
        container.addView(expandPanel)

        val btnCloseCollapsed = makeThemedButton(if (en) "Close" else "닫기", false)
        container.addView(btnCloseCollapsed, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(12) })

        // --- window: dim + scroll wrapper (keeps the card reachable above the keyboard)
        val dlg = android.app.Dialog(this, android.R.style.Theme_Translucent_NoTitleBar)
        val sv = ScrollView(this).apply {
            isFillViewport = true
            isVerticalScrollBarEnabled = false
            isClickable = true
        }
        val wrapper = FrameLayout(this)
        wrapper.addView(container, FrameLayout.LayoutParams(cardW, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        sv.addView(wrapper, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.WRAP_CONTENT
        ))
        container.isClickable = true
        container.alpha = 0f
        dlg.setContentView(sv)
        dlg.window?.apply {
            setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
            setLayout(android.view.WindowManager.LayoutParams.MATCH_PARENT, android.view.WindowManager.LayoutParams.MATCH_PARENT)
            addFlags(android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            setDimAmount(0.6f)
            setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        }
        val refreshLift = attachImeLift(dlg.window, sv, wrapper, container)

        // --- price size handling
        var savedSp = prefs.getFloat("zoomPriceSp", defaultSp)
        var shownSp = savedSp

        fun maxFitSp(): Float {
            val p1 = android.text.TextPaint(priceTv.paint)
            val p2 = android.text.TextPaint(subTv.paint)
            val priceText = priceTv.text.toString()
            val subText = subTv.text.toString()
            fun fits(sp: Float): Boolean {
                p1.textSize = spToPx(sp)
                p2.textSize = spToPx((sp * subRatio).coerceIn(12f, 40f))
                return p1.measureText(priceText) <= availTextW && p2.measureText(subText) <= availTextW
            }
            if (fits(maxSp)) return maxSp
            if (!fits(minSp)) return minSp
            var lo = minSp
            var hi = maxSp
            repeat(16) {
                val mid = (lo + hi) / 2f
                if (fits(mid)) lo = mid else hi = mid
            }
            return lo
        }

        fun hideHint() {
            hintTv.visibility = View.GONE
        }

        fun applySize(wanted: Float) {
            val sp = wanted.coerceIn(minSp, maxFitSp().coerceAtLeast(minSp))
            shownSp = sp
            priceTv.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, sp)
            subTv.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, (sp * subRatio).coerceIn(12f, 40f))
        }

        fun persistSize() {
            savedSp = shownSp
            prefs.edit().putFloat("zoomPriceSp", savedSp).apply()
        }

        var expanded = false
        var closing = false
        var startDx = 0f
        var startDy = 0f
        var startScale = 0.5f

        fun updateTargetRow(note: String) {
            targetRow.text = note + (if (expanded) "   ⌃" else "   ›")
        }
        var lastNote = ""

        fun refreshLive() {
            val d = live()
            titleTv.text = d.title
            priceTv.text = d.big
            priceTv.setTextColor(d.bigColor)
            subTv.text = d.sub ?: ""
            subTv.setTextColor(d.subColor)
            lastNote = d.targetNote
            updateTargetRow(lastNote)
            applySize(savedSp)
        }

        fun closeAnimated() {
            if (closing) return
            closing = true
            hideKeyboardFrom(sv)
            container.animate()
                .translationX(startDx).translationY(startDy)
                .scaleX(startScale).scaleY(startScale).alpha(0f)
                .setDuration(220L)
                .setInterpolator(android.view.animation.AccelerateInterpolator(1.4f))
                .withEndAction { dlg.dismiss() }
                .start()
        }
        val ctl = DialogCtl { closeAnimated() }
        ctl.setInput = { t ->
            input.setText(t)
            input.setSelection(input.text.length)
        }

        fun setExpanded(value: Boolean) {
            if (expanded == value) return
            expanded = value
            updateTargetRow(lastNote)
            if (value) {
                btnCloseCollapsed.visibility = View.GONE
                animateExpand(expandPanel, true) {
                    refreshLift()
                    if (!closing) {
                        input.requestFocus()
                        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? android.view.inputmethod.InputMethodManager
                        imm?.showSoftInput(input, 0)
                    }
                }
            } else {
                hideKeyboardFrom(sv)
                input.clearFocus()
                animateExpand(expandPanel, false) {
                    btnCloseCollapsed.visibility = View.VISIBLE
                    refreshLift()
                }
            }
        }

        targetRow.setOnClickListener { setExpanded(!expanded) }
        btnCancel.setOnClickListener { setExpanded(false) }
        btnClear.setOnClickListener { onClear(ctl) }
        btnSave.setOnClickListener { onSave(ctl, input.text?.toString()?.trim() ?: "") }
        btnCloseCollapsed.setOnClickListener { closeAnimated() }
        input.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                hideKeyboardFrom(sv)
                true
            } else {
                false
            }
        }
        btnFull.setOnClickListener {
            hideKeyboardFrom(sv)
            showLandscapeFullDialog(live)
        }
        btnMinus.setOnClickListener {
            hideHint()
            applySize(shownSp - 4f)
            persistSize()
        }
        btnPlus.setOnClickListener {
            hideHint()
            applySize(shownSp + 4f)
            persistSize()
        }

        val scaleDetector = android.view.ScaleGestureDetector(this,
            object : android.view.ScaleGestureDetector.SimpleOnScaleGestureListener() {
                override fun onScale(detector: android.view.ScaleGestureDetector): Boolean {
                    hideHint()
                    applySize(shownSp * detector.scaleFactor)
                    return true
                }

                override fun onScaleEnd(detector: android.view.ScaleGestureDetector) {
                    persistSize()
                }
            })
        val gestureDetector = android.view.GestureDetector(this,
            object : android.view.GestureDetector.SimpleOnGestureListener() {
                override fun onDown(e: MotionEvent): Boolean = true

                override fun onDoubleTap(e: MotionEvent): Boolean {
                    hideHint()
                    val maxNow = maxFitSp()
                    val atMax = shownSp >= maxNow - 0.6f
                    val atMin = shownSp <= minSp + 0.6f
                    val defaultDistinct = defaultSp < maxNow - 1f
                    // cycle: max -> default -> min -> max
                    when {
                        atMax -> applySize(if (defaultDistinct) defaultSp else minSp)
                        atMin -> applySize(maxSp)
                        defaultDistinct && Math.abs(shownSp - defaultSp) < 0.6f -> applySize(minSp)
                        else -> applySize(maxSp)
                    }
                    persistSize()
                    return true
                }
            })
        priceTv.setOnTouchListener { v, ev ->
            v.parent?.requestDisallowInterceptTouchEvent(true)
            scaleDetector.onTouchEvent(ev)
            gestureDetector.onTouchEvent(ev)
            true
        }

        sv.setOnClickListener { closeAnimated() }
        dlg.setOnKeyListener { _, keyCode, ev ->
            if (keyCode == android.view.KeyEvent.KEYCODE_BACK && ev.action == android.view.KeyEvent.ACTION_UP) {
                closeAnimated()
                true
            } else {
                false
            }
        }

        if (!prefs.getBoolean("zoomHintShown", false)) {
            hintTv.visibility = View.VISIBLE
            prefs.edit().putBoolean("zoomHintShown", true).apply()
        }

        refreshLive()

        // live updates while the popup is open
        val updater: () -> Unit = { if (!closing) refreshLive() }
        popupLiveUpdater = updater
        val tick = object : Runnable {
            override fun run() {
                if (closing || !dlg.isShowing) return
                if (isScreenActive) refreshMarket(speakOut = false, sendPush = false)
                handler.postDelayed(this, 2500L)
            }
        }
        dlg.setOnDismissListener {
            handler.removeCallbacks(tick)
            if (popupLiveUpdater === updater) popupLiveUpdater = null
        }
        handler.postDelayed(tick, 2500L)

        container.viewTreeObserver.addOnGlobalLayoutListener(object : android.view.ViewTreeObserver.OnGlobalLayoutListener {
            override fun onGlobalLayout() {
                if (container.width == 0 || container.height == 0) return
                container.viewTreeObserver.removeOnGlobalLayoutListener(this)
                val sl = IntArray(2)
                val cl = IntArray(2)
                source.getLocationOnScreen(sl)
                container.getLocationOnScreen(cl)
                val sCx = sl[0] + source.width / 2f
                val sCy = sl[1] + source.height / 2f
                val cCx = cl[0] + container.width / 2f
                val cCy = cl[1] + container.height / 2f
                startDx = sCx - cCx
                startDy = sCy - cCy
                startScale = (source.width.toFloat() / container.width).coerceIn(0.2f, 1f)
                container.pivotX = container.width / 2f
                container.pivotY = container.height / 2f
                container.translationX = startDx
                container.translationY = startDy
                container.scaleX = startScale
                container.scaleY = startScale
                container.alpha = 0.3f
                container.animate()
                    .translationX(0f).translationY(0f)
                    .scaleX(1f).scaleY(1f).alpha(1f)
                    .setDuration(300L)
                    .setInterpolator(android.view.animation.DecelerateInterpolator(1.7f))
                    .start()
            }
        })
        dlg.show()
        ViewCompat.requestApplyInsets(sv)
    }

    private fun makeIconButton(iconRes: Int, sizeDp: Int): ImageButton {
        val tc = themeColors()
        return ImageButton(this).apply {
            setImageResource(iconRes)
            setBackgroundResource(tc.btnSecondaryBg)
            imageTintList = ColorStateList.valueOf(tc.btnSecondaryText)
            scaleType = ImageView.ScaleType.FIT_CENTER
            setPadding(dp(8), dp(6), dp(8), dp(10))
            layoutParams = LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp))
        }
    }

    /** picker used by the full-screen view: watch-indices, watchlist and a free search (not added to the lists) */
    private fun showItemPickerSheet(onPick: (WatchlistItem, Boolean) -> Unit) {
        val en = currentLang == "EN"
        val tc = themeColors()
        showThemedSheet(
            title = if (en) "Choose an item" else "종목 선택",
            build = { content, ctl ->
                fun addRows(heading: String, list: List<WatchlistItem>) {
                    if (list.isEmpty()) return
                    addSheetText(content, heading, 13.5f, true, tc.accent)
                    list.forEach { item ->
                        content.addView(TextView(this).apply {
                            val code = displayCode(item)
                            text = if (code.isEmpty()) item.companyName else "${item.companyName}  ·  $code"
                            textSize = 13.5f
                            setTypeface(typeface, Typeface.BOLD)
                            setTextColor(tc.primaryText)
                            setBackgroundResource(tc.inputBg)
                            setPadding(dp(12), dp(10), dp(12), dp(10))
                            isClickable = true
                            layoutParams = LinearLayout.LayoutParams(
                                LinearLayout.LayoutParams.MATCH_PARENT,
                                LinearLayout.LayoutParams.WRAP_CONTENT
                            ).apply { topMargin = dp(6) }
                            setOnClickListener {
                                ctl.dismiss()
                                onPick(item, true)
                            }
                        })
                    }
                }
                addRows(if (en) "Indices" else "관심지수", indexList)
                addRows(if (en) "Watchlist" else "관심종목", watchlist)

                addSheetText(content, if (en) "Search any stock or index (not added to your lists)" else "새로 검색 (관심목록에는 추가되지 않아요)", 13.5f, true, tc.accent)
                val results = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
                val search = EditText(this).apply {
                    inputType = android.text.InputType.TYPE_CLASS_TEXT
                    setSingleLine(true)
                    imeOptions = EditorInfo.IME_ACTION_DONE
                    hint = if (en) "Name or ticker (e.g. Apple, ^KS11)" else "이름·코드 (예: 삼성전자, ^KS11)"
                    textSize = 14f
                    setTextColor(tc.primaryText)
                    setHintTextColor(tc.hintText)
                    setBackgroundResource(tc.inputBg)
                    setPadding(dp(12), dp(10), dp(12), dp(10))
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply { topMargin = dp(6) }
                    setOnEditorActionListener { v, actionId, _ ->
                        if (actionId == EditorInfo.IME_ACTION_DONE) {
                            hideKeyboardFrom(v)
                            true
                        } else {
                            false
                        }
                    }
                }
                var job: Job? = null
                search.addTextChangedListener(object : android.text.TextWatcher {
                    override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                    override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                    override fun afterTextChanged(s: android.text.Editable?) {
                        job?.cancel()
                        val q = s?.toString()?.trim() ?: ""
                        if (q.isEmpty()) {
                            results.removeAllViews()
                            return
                        }
                        job = scope.launch {
                            delay(400L)
                            val hits = withContext(Dispatchers.IO) {
                                try {
                                    MarketRepository.searchSymbols(q)
                                } catch (_: Exception) {
                                    emptyList<SymbolHit>()
                                }
                            }
                            results.removeAllViews()
                            if (hits.isEmpty()) {
                                results.addView(TextView(this@MainActivity).apply {
                                    text = if (en) "No results" else "검색 결과가 없어요"
                                    textSize = 12f
                                    setTextColor(tc.secondaryText)
                                    setPadding(dp(4), dp(8), 0, dp(4))
                                })
                            }
                            hits.forEach { hit ->
                                results.addView(TextView(this@MainActivity).apply {
                                    text = "${hit.name}  ·  ${hit.symbol}  (${hit.exchange})"
                                    textSize = 13f
                                    setTypeface(typeface, Typeface.BOLD)
                                    setTextColor(tc.primaryText)
                                    setBackgroundResource(tc.inputBg)
                                    setPadding(dp(12), dp(9), dp(12), dp(9))
                                    isClickable = true
                                    layoutParams = LinearLayout.LayoutParams(
                                        LinearLayout.LayoutParams.MATCH_PARENT,
                                        LinearLayout.LayoutParams.WRAP_CONTENT
                                    ).apply { topMargin = dp(6) }
                                    setOnClickListener {
                                        val kind = if (hit.quoteType == "INDEX" || MarketRepository.looksLikeIndexTicker(hit.symbol)) "INDEX" else "STOCK"
                                        ctl.dismiss()
                                        onPick(
                                            WatchlistItem(
                                                id = "adhoc-${hit.symbol}",
                                                ticker = hit.symbol.uppercase(),
                                                companyName = hit.name,
                                                targetPrice = null,
                                                showOnMarquee = false,
                                                alertEnabled = false,
                                                kind = kind,
                                                targetAlert = false
                                            ),
                                            false
                                        )
                                    }
                                })
                            }
                        }
                    }
                })
                content.addView(search)
                content.addView(results)
            },
            buttons = listOf(DialogBtn(if (en) "Close" else "닫기", false) { d, _ -> d.dismiss() }),
            maxHeightFrac = 0.8f
        )
    }

    /**
     * Landscape full-screen mode: rotates the screen to landscape and shows the live price as large as possible.
     * Top bar: item picker, chart toggle and close icons. The chart panel at the bottom is resized by dragging its
     * top edge (initial height 20 %, remembered).
     */
    private fun showLandscapeFullDialog(live: () -> ZoomData) {
        val tc = themeColors()
        val en = currentLang == "EN"
        val dm = resources.displayMetrics
        val prefs = getAppPrefs()
        val bgColor = when (currentTheme) {
            "BLACK" -> Color.parseColor("#0B1220")
            "WHITE" -> Color.parseColor("#FFFFFF")
            else -> Color.parseColor("#FFF1F7")
        }
        val prevOrientation = requestedOrientation
        fun spToPx(sp: Float): Float =
            android.util.TypedValue.applyDimension(android.util.TypedValue.COMPLEX_UNIT_SP, sp, dm)

        // ---- selection state
        var curLive: () -> ZoomData = live
        var adhoc: WatchlistItem? = null
        var chartKey = live().item?.let { chartKeyOf(it) } ?: selectedChartTargetKey
        var fullTf = selectedTimeframeKey
        var fullCandle = chartCandleMode
        var chartOpen = false
        var closed = false
        var lastSummary = ""

        val dlg = android.app.Dialog(this, android.R.style.Theme_Black_NoTitleBar_Fullscreen)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(bgColor)
        }

        // ---- top bar
        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(20), dp(10), dp(14), dp(2))
        }
        val titleTv = TextView(this).apply {
            textSize = 20f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(tc.secondaryText)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        topBar.addView(titleTv, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        val btnPick = makeIconButton(R.drawable.ic_action_select_list, 42)
        val btnChart = makeIconButton(R.drawable.ic_action_bar_chart, 42)
        val btnClose = makeIconButton(R.drawable.ic_action_close, 42)
        btnPick.contentDescription = if (en) "Choose item" else "종목 선택"
        btnChart.contentDescription = if (en) "Chart" else "그래프"
        btnClose.contentDescription = if (en) "Close" else "닫기"
        listOf(btnPick, btnChart, btnClose).forEach { b ->
            (b.layoutParams as LinearLayout.LayoutParams).marginStart = dp(8)
            topBar.addView(b)
        }
        root.addView(topBar, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ))

        // ---- price area
        val priceCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(24), dp(4), dp(24), dp(8))
        }
        val priceTv = TextView(this).apply {
            setTypeface(typeface, Typeface.BOLD)
            gravity = Gravity.CENTER
            maxLines = 1
            includeFontPadding = false
        }
        val subTv = TextView(this).apply {
            setTypeface(typeface, Typeface.BOLD)
            gravity = Gravity.CENTER
            maxLines = 1
            includeFontPadding = false
            setPadding(0, dp(6), 0, 0)
        }
        val timeTv = TextView(this).apply {
            textSize = 12f
            setTextColor(tc.hintText)
            gravity = Gravity.CENTER
            setPadding(0, dp(8), 0, 0)
        }
        priceCol.addView(priceTv)
        priceCol.addView(subTv)
        priceCol.addView(timeTv)
        root.addView(priceCol, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
        ))

        // ---- chart panel (bottom)
        val chartPanel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
        }
        // one thin boundary line; the drag area around it is generous; the buttons sit on the right
        val handleRow = FrameLayout(this)
        val divider = View(this).apply { setBackgroundColor(tc.hintText) }
        handleRow.addView(divider, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, dp(2), Gravity.TOP
        ))
        val controlsRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL or Gravity.END
            setPadding(dp(12), dp(4), dp(14), 0)
        }
        val summaryTv = TextView(this).apply {
            textSize = 10.5f
            setTextColor(tc.secondaryText)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
        }
        val tfBtn = makeThemedButton("", false, true).apply {
            textSize = 11f
            setPadding(dp(8), dp(1), dp(8), dp(5))
        }
        val modeBtn = makeIconButton(R.drawable.ic_action_chart_candle, 28)
        val refreshBtn = makeIconButton(R.drawable.ic_action_refresh, 28)
        listOf(modeBtn, refreshBtn).forEach {
            it.setPadding(dp(5), dp(3), dp(5), dp(7))
        }
        controlsRow.addView(summaryTv, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        controlsRow.addView(tfBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(28)).apply { marginStart = dp(8) })
        controlsRow.addView(modeBtn)
        (modeBtn.layoutParams as LinearLayout.LayoutParams).marginStart = dp(6)
        controlsRow.addView(refreshBtn)
        (refreshBtn.layoutParams as LinearLayout.LayoutParams).marginStart = dp(6)
        handleRow.addView(controlsRow, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT
        ))
        chartPanel.addView(handleRow, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(34)))
        val chartView = SimplePriceChartView(this).apply {
            lang = currentLang
            applyPalette(tc.accent, (tc.accent and 0x00FFFFFF) or 0x55000000, tc.primaryText)
            applyCandleColors(tc.up, tc.down)
        }
        chartPanel.addView(chartView, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        root.addView(chartPanel, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(80)))
        // keep everything clear of the camera cut-out (either side, any rotation)
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val safe = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            v.setPadding(safe.left, safe.top, safe.right, safe.bottom)
            insets
        }
        dlg.setContentView(root)

        // ---- chart panel height (ratio of the screen height, draggable, remembered)
        var ratio = prefs.getFloat("fullChartRatio", 0.20f)
        fun minRatio(h: Int): Float = if (h <= 0) 0.15f else maxOf(0.15f, (dp(34) + dp(44)).toFloat() / h)
        fun applyChartHeight() {
            val h = root.height
            if (h <= 0) return
            ratio = ratio.coerceIn(minRatio(h), 0.70f)
            val lp = chartPanel.layoutParams as LinearLayout.LayoutParams
            lp.height = (h * ratio).toInt()
            chartPanel.layoutParams = lp
        }

        val tfOptionOf = { key: String -> timeframeOptions.firstOrNull { it.key == key } ?: timeframeOptions[3] }
        fun tfLabelOf(key: String): String = tfOptionOf(key).let { if (en) it.labelEn else it.labelKo }

        fun refit() {
            val w = (priceCol.width - dp(48)).toFloat()
            val h = priceCol.height.toFloat()
            if (w <= 0f || h <= 0f) return
            val p1 = android.text.TextPaint(priceTv.paint)
            val p2 = android.text.TextPaint(subTv.paint)
            val priceText = priceTv.text.toString()
            val subText = subTv.text.toString()
            fun fits(sp: Float): Boolean {
                p1.textSize = spToPx(sp)
                p2.textSize = spToPx((sp * 0.34f).coerceAtLeast(14f))
                val fm = p1.fontMetrics
                return p1.measureText(priceText) <= w &&
                    p2.measureText(subText) <= w &&
                    (fm.descent - fm.ascent) <= h * 0.60f
            }
            var lo = 18f
            var hi = 600f
            val best = if (fits(hi)) {
                hi
            } else if (!fits(lo)) {
                lo
            } else {
                repeat(18) {
                    val mid = (lo + hi) / 2f
                    if (fits(mid)) lo = mid else hi = mid
                }
                lo
            }
            priceTv.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, best)
            subTv.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, (best * 0.34f).coerceAtLeast(14f))
        }

        fun currentPrice(): Double = curLive().item?.currentPrice ?: 0.0

        // ---- chart loading
        fun loadChart() {
            if (!chartOpen) return
            val key = chartKey
            val tf = fullTf
            val unit = chartUnitOfKey(key)
            tfBtn.text = tfLabelOf(tf)
            scope.launch {
                try {
                    val series = withContext(Dispatchers.IO) { fetchChartSeriesBlocking(key, tf) }
                    if (closed || key != chartKey || tf != fullTf) return@launch
                    val label = tfLabelOf(tf)
                    chartView.candleMode = fullCandle
                    chartView.updateSeries(series, chartTitleOf(key, label), unit, if (en) "$label chart" else "$label 차트")
                } catch (_: Exception) {
                }
            }
        }
        fun updateModeIcon() {
            modeBtn.setImageResource(if (fullCandle) R.drawable.ic_action_chart_candle else R.drawable.ic_action_chart_line)
        }
        chartView.onSelectionChanged = { _, selectedText ->
            summaryTv.text = if (selectedText.isNotBlank() && selectedText != "-") selectedText else lastSummary
        }
        chartView.onSummaryChanged = { sum ->
            lastSummary = sum
            summaryTv.text = sum
        }
        val chartRefreshRunnable = object : Runnable {
            override fun run() {
                if (closed || !dlg.isShowing) return
                if (chartOpen && fullTf != "realtime") loadChart()
                handler.postDelayed(this, tfOptionOf(fullTf).refreshSeconds.coerceAtLeast(5L) * 1000L)
            }
        }

        fun refreshFull() {
            val d = curLive()
            titleTv.text = d.title
            priceTv.text = d.big
            priceTv.setTextColor(d.bigColor)
            subTv.text = d.sub ?: ""
            subTv.setTextColor(d.subColor)
            timeTv.text = (if (en) "Updated " else "갱신 ") + SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())
            refit()
            // the right end of the chart follows the live price
            val price = d.item?.currentPrice ?: 0.0
            if (chartOpen && price > 0.0) {
                if (fullTf == "realtime" && !fullCandle) {
                    chartView.appendLivePoint(ChartPoint(price.toFloat(), SimpleDateFormat("HH:mm:ss", Locale.KOREA).format(Date())))
                } else {
                    val cur = chartView.currentPoints()
                    if (cur.isNotEmpty()) {
                        chartView.replaceLive(MarketRepository.applyLiveTick(cur, price.toFloat(), System.currentTimeMillis(), fullTf))
                    }
                }
            }
        }

        fun selectItem(item: WatchlistItem, fromList: Boolean) {
            if (fromList) {
                adhoc = null
                val kind = item.kind
                val id = item.id
                curLive = { itemZoomData(listOfKind(kind).firstOrNull { it.id == id }) }
            } else {
                adhoc = item
                curLive = { itemZoomData(adhoc) }
                scope.launch {
                    val fetched = withContext(Dispatchers.IO) { MarketRepository.fetchSingleItem(item, customApiUrl, customApiKey) }
                    if (!closed && adhoc?.id == item.id) {
                        adhoc = fetched
                        refreshFull()
                    }
                }
            }
            chartKey = chartKeyOf(item)
            lastSummary = ""
            refreshFull()
            loadChart()
        }

        // ---- buttons
        btnClose.setOnClickListener { dlg.dismiss() }
        btnPick.setOnClickListener { showItemPickerSheet { item, fromList -> selectItem(item, fromList) } }
        btnChart.setOnClickListener {
            chartOpen = !chartOpen
            chartPanel.visibility = if (chartOpen) View.VISIBLE else View.GONE
            btnChart.imageTintList = ColorStateList.valueOf(if (chartOpen) tc.accent else tc.btnSecondaryText)
            applyChartHeight()
            if (chartOpen) {
                updateModeIcon()
                loadChart()
            }
            root.post { refit() }
        }
        tfBtn.setOnClickListener {
            showThemedSheet(
                title = if (en) "Timeframe" else "시간 단위",
                build = { content, ctl ->
                    timeframeOptions.forEach { opt ->
                        addSheetButton(content, (if (en) opt.labelEn else opt.labelKo) + (if (opt.key == fullTf) "  ✓" else ""), opt.key == fullTf) {
                            fullTf = opt.key
                            ctl.dismiss()
                            loadChart()
                        }
                    }
                },
                buttons = listOf(DialogBtn(if (en) "Close" else "닫기", false) { d, _ -> d.dismiss() }),
                maxHeightFrac = 0.8f
            )
        }
        modeBtn.setOnClickListener {
            fullCandle = !fullCandle
            updateModeIcon()
            chartView.candleMode = fullCandle
            if (fullTf == "realtime") loadChart()
        }
        refreshBtn.setOnClickListener { loadChart() }

        // drag the top edge of the chart panel to resize it
        var dragStartY = 0f
        var dragStartHeight = 0
        handleRow.setOnTouchListener { v, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    dragStartY = ev.rawY
                    dragStartHeight = chartPanel.height
                    v.parent?.requestDisallowInterceptTouchEvent(true)
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val h = root.height
                    if (h > 0) {
                        val newH = dragStartHeight + (dragStartY - ev.rawY)
                        ratio = (newH / h).coerceIn(minRatio(h), 0.70f)
                        applyChartHeight()
                        refit()
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    prefs.edit().putFloat("fullChartRatio", ratio).apply()
                    true
                }
                else -> false
            }
        }

        root.addOnLayoutChangeListener { _, l, t, r, b, ol, ot, orr, ob ->
            if ((r - l) != (orr - ol) || (b - t) != (ob - ot)) {
                applyChartHeight()
                refit()
            }
        }
        priceCol.addOnLayoutChangeListener { _, l, t, r, b, ol, ot, orr, ob ->
            if ((r - l) != (orr - ol) || (b - t) != (ob - ot)) refit()
        }
        refreshFull()

        val prevUpdater = popupLiveUpdater
        val fullUpdater: () -> Unit = {
            prevUpdater?.invoke()
            val a = adhoc
            if (a != null) {
                scope.launch {
                    val fetched = withContext(Dispatchers.IO) { MarketRepository.fetchSingleItem(a, customApiUrl, customApiKey) }
                    if (!closed && adhoc?.id == a.id) {
                        adhoc = fetched
                        refreshFull()
                    }
                }
            } else {
                refreshFull()
            }
        }
        popupLiveUpdater = fullUpdater
        dlg.setOnDismissListener {
            closed = true
            handler.removeCallbacks(chartRefreshRunnable)
            if (popupLiveUpdater === fullUpdater) popupLiveUpdater = prevUpdater
            requestedOrientation = prevOrientation
        }

        requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        dlg.window?.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (Build.VERSION.SDK_INT >= 28) {
            dlg.window?.let { w ->
                val lp = w.attributes
                lp.layoutInDisplayCutoutMode = android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                w.attributes = lp
            }
        }
        dlg.show()
        dlg.window?.let { w ->
            androidx.core.view.WindowCompat.setDecorFitsSystemWindows(w, false)
            val controller = androidx.core.view.WindowInsetsControllerCompat(w, w.decorView)
            controller.hide(WindowInsetsCompat.Type.systemBars())
            controller.systemBarsBehavior =
                androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
        ViewCompat.requestApplyInsets(root)
        handler.postDelayed(chartRefreshRunnable, 5000L)
    }

    private fun plainNum(d: Double): String =
        java.math.BigDecimal.valueOf(d).stripTrailingZeros().toPlainString()

    private fun sessionTag(item: WatchlistItem): String {
        val en = currentLang == "EN"
        val l = if (item.kind == "INDEX") {
            when {
                item.ticker == "^KS11" || item.ticker == "^KQ11" || item.ticker == "^KS200" -> if (en) "Delayed" else "지연"
                item.ticker.endsWith("=F") -> if (en) "Futures" else "선물"
                else -> ""
            }
        } else {
            MarketRepository.sessionLabel(item.session, currentLang)
        }
        return if (l.isEmpty()) "" else " · $l"
    }

    // ---------- zoom popup data ----------

    private fun listOfKind(kind: String): MutableList<WatchlistItem> = if (kind == "INDEX") indexList else watchlist

    private fun itemZoomData(item: WatchlistItem?): ZoomData {
        val tc = themeColors()
        val en = currentLang == "EN"
        val none = if (en) "🎯 No target set" else "🎯 지정가 미설정"
        if (item == null) return ZoomData("", "--", tc.secondaryText, null, tc.secondaryText, none)
        val up = item.changePercent >= 0.0
        val trend = if (up) tc.up else tc.down
        val hasPrice = item.currentPrice > 0.0
        val note = item.targetPrice?.let {
            val v = if (item.kind == "INDEX") MarketRepository.formatIndexValue(item, it, currentLang) else plainNum(it)
            if (en) "🎯 Target: $v" else "🎯 지정가: $v"
        } ?: none
        val code = displayCode(item)
        return ZoomData(
            title = (if (code.isEmpty()) item.companyName else "${item.companyName} · $code") + sessionTag(item),
            big = if (hasPrice) formatItemPrice(item) else "--",
            bigColor = if (hasPrice) trend else tc.secondaryText,
            sub = if (hasPrice) formatItemDiff(item) else null,
            subColor = trend,
            targetNote = note,
            item = item
        )
    }

    private fun showItemTargetDialog(itemId: String, kind: String, source: View) {
        val latest = listOfKind(kind).firstOrNull { it.id == itemId } ?: return
        val en = currentLang == "EN"
        val unit = MarketRepository.unitOf(latest)
        val hint = when (unit) {
            "KRW" -> if (en) "Target price (KRW)" else "지정가 입력 (원)"
            "USD" -> if (en) "Target price (USD)" else "지정가 입력 (달러)"
            "PTS" -> if (en) "Target (points)" else "지정가 입력 (포인트)"
            else -> if (en) "Enter target price" else "지정가 입력"
        }
        showZoomDialog(
            source = source,
            live = { itemZoomData(listOfKind(kind).firstOrNull { it.id == itemId }) },
            message = if (kind == "INDEX") {
                if (en) "You will be alerted when the price crosses the target, either up or down."
                else "현재가에서 지정가를 위로 돌파하거나 아래로 하락하면 알려드려요."
            } else null,
            inputHint = hint,
            inputInitial = latest.targetPrice?.let { plainNum(it) } ?: "",
            onClear = { d ->
                updateItem(kind, itemId) { it.copy(targetPrice = null, targetTriggered = false, targetSide = 0) }
                d.dismiss()
            },
            onSave = { d, raw ->
                val parsed = raw.toDoubleOrNull()
                if (parsed == null || parsed <= 0.0) {
                    Toast.makeText(
                        this,
                        if (en) "Enter a valid number" else "올바른 지정가 숫자를 입력하세요",
                        Toast.LENGTH_SHORT
                    ).show()
                } else {
                    updateItem(kind, itemId) {
                        it.copy(
                            targetPrice = parsed,
                            targetTriggered = false,
                            targetSide = if (kind == "INDEX") MarketRepository.sideFor(parsed, it.currentPrice) else 0,
                            targetAlert = true
                        )
                    }
                    d.dismiss()
                }
            }
        )
    }

    private fun updateItem(kind: String, itemId: String, change: (WatchlistItem) -> WatchlistItem) {
        val list = listOfKind(kind)
        val idx = list.indexOfFirst { it.id == itemId }
        if (idx < 0) return
        list[idx] = change(list[idx])
        saveAllPreferences()
        renderAllHomeCards()
        renderWatchlistEditor()
    }

    private fun showDiagnosticDialog(kind: String, itemId: String) {
        val item = listOfKind(kind).firstOrNull { it.id == itemId } ?: return
        val en = currentLang == "EN"
        showThemedSheet(
            title = if (en) "Quote diagnostics" else "시세 진단",
            build = { content, _ ->
                addSheetText(content, "${item.companyName} (${item.ticker})", 14f, true)
                addSheetText(content, (if (en) "Price: " else "현재가: ") + (if (item.currentPrice > 0.0) formatItemPrice(item) else "--"), 13f)
                addSheetText(content, (if (en) "Session: " else "세션: ") + item.session +
                    (MarketRepository.sessionLabel(item.session, currentLang).let { if (it.isEmpty()) "" else " ($it)" }), 13f)
                addSheetText(content, (if (en) "Source / details:" else "출처·상세:"), 12.5f, true)
                addSheetText(content, if (item.diag.isBlank()) (if (en) "(none yet)" else "(아직 없음)") else item.diag.replace(" | ", "\n"), 12f)
            },
            buttons = listOf(DialogBtn(if (en) "Close" else "닫기", false) { d, _ -> d.dismiss() })
        )
    }

    // ---------- watchlist settings popup ----------

    private fun openWatchlistConfigPopup(kind: String = "STOCK") {
        editorKind = kind
        isReorderMode = false
        selectedReorderIndex = null
        draggingIndex = null
        hasMovedDuringDrag = false
        tvReorderGuide.visibility = View.GONE
        updateReorderButtonVisual()
        updateConfigTabsUi()
        val panel = findViewById<View>(R.id.cardWatchlistConfig)
        overlayWatchlistConfig.visibility = View.VISIBLE
        overlayWatchlistConfig.alpha = 0f
        panel.scaleX = 0.88f
        panel.scaleY = 0.88f
        overlayWatchlistConfig.animate().alpha(1f).setDuration(200L).start()
        panel.animate().scaleX(1f).scaleY(1f).setDuration(230L)
            .setInterpolator(android.view.animation.DecelerateInterpolator(1.6f)).start()
        backCallback.isEnabled = true
        renderWatchlistEditor()
    }

    private fun clearTickerInputs() {
        suppressSearch = true
        etNewTicker.setText("")
        etNewCompanyName.setText("")
        suppressSearch = false
        clearTickerSearch()
    }

    private fun closeWatchlistConfigPopup() {
        if (overlayWatchlistConfig.visibility != View.VISIBLE) return
        hideKeyboardFrom(etNewTicker)
        etNewTicker.clearFocus()
        etNewCompanyName.clearFocus()
        isReorderMode = false
        selectedReorderIndex = null
        draggingIndex = null
        hasMovedDuringDrag = false
        tvReorderGuide.visibility = View.GONE
        updateReorderButtonVisual()
        clearTickerInputs()
        overlayWatchlistConfig.animate().alpha(0f).setDuration(160L).withEndAction {
            overlayWatchlistConfig.visibility = View.GONE
            overlayWatchlistConfig.alpha = 1f
        }.start()
        backCallback.isEnabled = settingsScreenScroll.visibility == View.VISIBLE
        saveAllPreferences()
        refreshChartTargetSpinner()
        renderAllHomeCards()
        refreshMarket(speakOut = false, sendPush = false)
    }

    // ---------- ticker search ----------

    private fun onTickerQueryChanged(raw: String) {
        searchJob?.cancel()
        if (suppressSearch) return
        val q = raw.trim()
        if (q.isEmpty()) {
            clearTickerSearch()
            return
        }
        searchJob = scope.launch {
            delay(400L)
            val hits = withContext(Dispatchers.IO) {
                try {
                    MarketRepository.searchSymbols(q)
                } catch (_: Exception) {
                    emptyList<SymbolHit>()
                }
            }
            lastSearchHits = hits
            renderTickerSearchResults(hits, q)
        }
    }

    private fun clearTickerSearch() {
        searchJob?.cancel()
        lastSearchHits = emptyList()
        containerTickerSearch.removeAllViews()
        containerTickerSearch.visibility = View.GONE
    }

    private fun renderTickerSearchResults(hits: List<SymbolHit>, query: String) {
        val tc = themeColors()
        val en = currentLang == "EN"
        containerTickerSearch.removeAllViews()
        containerTickerSearch.visibility = View.VISIBLE
        containerTickerSearch.addView(TextView(this).apply {
            text = if (en) "Search results" else "검색 결과"
            textSize = 12f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(tc.accent)
            setPadding(dp(2), dp(2), 0, dp(6))
        })
        if (hits.isEmpty()) {
            containerTickerSearch.addView(TextView(this).apply {
                text = if (en) "No results for \"$query\". You can also type the ticker and press +."
                else "\"$query\" 검색 결과가 없어요. 코드를 직접 입력하고 + 를 눌러 추가할 수도 있어요."
                textSize = 12f
                setTextColor(tc.secondaryText)
                setPadding(dp(2), 0, 0, dp(10))
            })
            return
        }
        hits.forEach { hit ->
            val hitKind = if (hit.quoteType == "INDEX" || MarketRepository.looksLikeIndexTicker(hit.symbol) || editorKind == "INDEX") "INDEX" else "STOCK"
            val registered = (if (hitKind == "INDEX") indexList else watchlist).any { it.ticker.equals(hit.symbol, ignoreCase = true) }
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setBackgroundResource(tc.inputBg)
                setPadding(dp(12), dp(9), dp(12), dp(9))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(6) }
                isClickable = true
            }
            val info = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            info.addView(TextView(this).apply {
                text = hit.name
                textSize = 14f
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(tc.primaryText)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            })
            info.addView(TextView(this).apply {
                text = "${hit.symbol} · ${hit.exchange}"
                textSize = 11.5f
                setTextColor(tc.secondaryText)
            })
            row.addView(info, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            row.addView(TextView(this).apply {
                text = if (registered) (if (en) "Added" else "등록됨") else (if (en) "+ Add" else "+ 추가")
                textSize = 12.5f
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(if (registered) tc.hintText else tc.accent)
            })
            row.setOnClickListener {
                if (registered) {
                    Toast.makeText(
                        this,
                        if (en) "Already in your watchlist" else "이미 등록된 종목입니다",
                        Toast.LENGTH_SHORT
                    ).show()
                } else if (addWatchItem(hit.symbol, hit.name, hitKind)) {
                    clearTickerInputs()
                    hideKeyboardFrom(etNewTicker)
                }
            }
            containerTickerSearch.addView(row)
        }
    }

    private fun addWatchItem(tickerRaw: String, nameRaw: String, forceKind: String? = null): Boolean {
        val en = currentLang == "EN"
        val ticker = tickerRaw.trim().uppercase()
        if (ticker.isEmpty()) return false
        val kind = forceKind ?: if (editorKind == "INDEX" || MarketRepository.looksLikeIndexTicker(ticker)) "INDEX" else "STOCK"
        val target = if (kind == "INDEX") indexList else watchlist
        if (target.any { it.ticker.equals(ticker, ignoreCase = true) }) {
            Toast.makeText(
                this,
                if (en) "Already in your list" else "이미 등록된 항목입니다",
                Toast.LENGTH_SHORT
            ).show()
            return false
        }
        target.add(
            WatchlistItem(
                id = UUID.randomUUID().toString(),
                ticker = ticker,
                companyName = MarketRepository.resolveCompanyName(ticker, nameRaw.trim()),
                targetPrice = null,
                showOnMarquee = true,
                alertEnabled = true,
                targetTriggered = false,
                kind = kind
            )
        )
        refreshChartTargetSpinner()
        saveAllPreferences()
        renderWatchlistEditor()
        renderAllHomeCards()
        refreshMarket(speakOut = false, sendPush = false)
        val where = if (kind == "INDEX") (if (en) "watch-indices" else "관심지수") else (if (en) "watchlist" else "관심종목")
        Toast.makeText(this, if (en) "Added $ticker to $where" else "$ticker 을(를) ${where}에 추가했어요", Toast.LENGTH_SHORT).show()
        return true
    }

    // ---------- input behaviour (keyboard) ----------

    private fun setupInputBehaviors() {
        val fields = listOf(etHours, etMinutes, etSeconds, etCustomApiUrl, etCustomApiKey, etKisAppKey, etKisAppSecret, etNewTicker, etNewCompanyName)
        fields.forEach { et ->
            et.imeOptions = EditorInfo.IME_ACTION_DONE
            et.setOnEditorActionListener { v, actionId, _ ->
                if (actionId == EditorInfo.IME_ACTION_DONE) {
                    hideKeyboardFrom(v)
                    v.clearFocus()
                    true
                } else {
                    false
                }
            }
        }
        // keep the focused option field above the keyboard
        val scrollListener = View.OnFocusChangeListener { v, hasFocus ->
            if (hasFocus) {
                v.postDelayed({
                    v.requestRectangleOnScreen(Rect(0, 0, v.width, v.height + dp(32)), true)
                }, 350L)
            }
        }
        listOf(etHours, etMinutes, etSeconds, etCustomApiUrl, etCustomApiKey, etKisAppKey, etKisAppSecret).forEach {
            it.onFocusChangeListener = scrollListener
        }
        etNewTicker.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: android.text.Editable?) {
                onTickerQueryChanged(s?.toString() ?: "")
            }
        })
    }

    private fun appVersionText(): String = try {
        packageManager.getPackageInfo(packageName, 0).versionName ?: ""
    } catch (_: Exception) {
        ""
    }

    // ---------- backup / restore ----------

    private val backupDirName = "SmartMarketVoiceAlert"

    private data class BackupEntry(
        val name: String,
        val modifiedSec: Long,
        val size: Long,
        val uri: Uri?,
        val file: java.io.File?
    )

    private data class BackupData(
        val items: List<WatchlistItem>,
        val indices: List<WatchlistItem>,
        val hasIndices: Boolean,
        val legacyUpbit: Double?,
        val legacyBinance: Double?
    )

    private fun backupFileName(): String =
        "SmartMarketVoiceAlert-watchlist-" +
            SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date()) + ".json"

    private fun backupItemJson(item: WatchlistItem): JSONObject = JSONObject().apply {
        put("ticker", item.ticker)
        put("companyName", item.companyName)
        put("showOnMarquee", item.showOnMarquee)
        put("alertEnabled", item.alertEnabled)
        put("targetAlert", item.targetAlert)
        put("targetPrice", item.targetPrice ?: JSONObject.NULL)
    }

    private fun buildBackupJson(): String {
        val arr = JSONArray()
        watchlist.forEach { arr.put(backupItemJson(it)) }
        val idxArr = JSONArray()
        indexList.forEach { idxArr.put(backupItemJson(it)) }
        return JSONObject().apply {
            put("app", "SmartMarketVoiceAlert")
            put("type", "watchlist")
            put("schema", 2)
            put("appVersion", appVersionText())
            put("created", SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date()))
            put("watchlist", arr)
            put("indices", idxArr)
        }.toString(2)
    }

    private fun saveBackupFile(): String? {
        val name = backupFileName()
        val bytes = buildBackupJson().toByteArray(Charsets.UTF_8)
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                    put(MediaStore.MediaColumns.MIME_TYPE, "application/json")
                    put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/" + backupDirName)
                }
                val uri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return null
                val stream = contentResolver.openOutputStream(uri) ?: return null
                stream.use { it.write(bytes) }
                "Download/$backupDirName/$name"
            } else {
                val dir = java.io.File(getExternalFilesDir(null), "backups").apply { mkdirs() }
                java.io.File(dir, name).writeBytes(bytes)
                "Android/data/$packageName/files/backups/$name"
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun listBackups(): List<BackupEntry> {
        val out = mutableListOf<BackupEntry>()
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val proj = arrayOf(
                    MediaStore.MediaColumns._ID,
                    MediaStore.MediaColumns.DISPLAY_NAME,
                    MediaStore.MediaColumns.DATE_MODIFIED,
                    MediaStore.MediaColumns.SIZE
                )
                val sel = MediaStore.MediaColumns.RELATIVE_PATH + " LIKE ? AND " +
                    MediaStore.MediaColumns.DISPLAY_NAME + " LIKE ?"
                val args = arrayOf(
                    Environment.DIRECTORY_DOWNLOADS + "/" + backupDirName + "%",
                    "SmartMarketVoiceAlert-watchlist-%"
                )
                contentResolver.query(
                    MediaStore.Downloads.EXTERNAL_CONTENT_URI, proj, sel, args,
                    MediaStore.MediaColumns.DATE_MODIFIED + " DESC"
                )?.use { c ->
                    val idCol = c.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
                    val nameCol = c.getColumnIndexOrThrow(MediaStore.MediaColumns.DISPLAY_NAME)
                    val dateCol = c.getColumnIndexOrThrow(MediaStore.MediaColumns.DATE_MODIFIED)
                    val sizeCol = c.getColumnIndexOrThrow(MediaStore.MediaColumns.SIZE)
                    while (c.moveToNext()) {
                        out.add(
                            BackupEntry(
                                c.getString(nameCol),
                                c.getLong(dateCol),
                                c.getLong(sizeCol),
                                ContentUris.withAppendedId(MediaStore.Downloads.EXTERNAL_CONTENT_URI, c.getLong(idCol)),
                                null
                            )
                        )
                    }
                }
            } else {
                val dir = java.io.File(getExternalFilesDir(null), "backups")
                dir.listFiles()
                    ?.filter { it.isFile && it.name.startsWith("SmartMarketVoiceAlert-watchlist-") }
                    ?.sortedByDescending { it.lastModified() }
                    ?.forEach { f ->
                        out.add(BackupEntry(f.name, f.lastModified() / 1000L, f.length(), null, f))
                    }
            }
        } catch (_: Exception) {
        }
        return out
    }

    private fun deleteBackup(e: BackupEntry): Boolean {
        return try {
            val u = e.uri
            if (u != null) contentResolver.delete(u, null, null) > 0 else (e.file?.delete() ?: false)
        } catch (_: Exception) {
            false
        }
    }

    private fun readUriText(uri: Uri): String? {
        return try {
            val text = contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
            if (text != null && text.length > 2_000_000) null else text
        } catch (_: Exception) {
            null
        }
    }

    private fun readBackupText(e: BackupEntry): String? {
        val u = e.uri
        return if (u != null) readUriText(u) else try {
            e.file?.readText(Charsets.UTF_8)
        } catch (_: Exception) {
            null
        }
    }

    private fun parseBackupItems(arr: JSONArray?, kind: String): List<WatchlistItem> {
        val items = mutableListOf<WatchlistItem>()
        if (arr == null) return items
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val ticker = o.optString("ticker", "").trim().uppercase()
            if (ticker.isEmpty()) continue
            val tp = if (o.isNull("targetPrice")) null else {
                o.optDouble("targetPrice", Double.NaN).takeIf { !it.isNaN() && it > 0.0 }
            }
            items.add(
                WatchlistItem(
                    id = UUID.randomUUID().toString(),
                    ticker = ticker,
                    companyName = o.optString("companyName", ticker).ifBlank { ticker },
                    targetPrice = tp,
                    showOnMarquee = o.optBoolean("showOnMarquee", true),
                    alertEnabled = o.optBoolean("alertEnabled", true),
                    kind = kind,
                    targetAlert = o.optBoolean("targetAlert", o.optBoolean("alertEnabled", true))
                )
            )
        }
        return items
    }

    private fun parseBackup(text: String): BackupData? {
        return try {
            val root = JSONObject(text.trim())
            if (root.optString("type") != "watchlist") return null
            val arr = root.optJSONArray("watchlist") ?: return null
            val items = parseBackupItems(arr, "STOCK")
            // tickers like ^KS11 saved in the stock list by an older backup belong to the index list
            val stocks = items.filter { !MarketRepository.looksLikeIndexTicker(it.ticker) }
            val movedIdx = items.filter { MarketRepository.looksLikeIndexTicker(it.ticker) }.map { it.copy(kind = "INDEX") }
            val idxArr = root.optJSONArray("indices")
            val indices = parseBackupItems(idxArr, "INDEX") + movedIdx
            fun price(key: String): Double? =
                if (root.isNull(key)) null else root.optDouble(key, Double.NaN).takeIf { !it.isNaN() && it > 0.0 }
            BackupData(stocks, indices, idxArr != null, price("upbitTarget"), price("binanceTarget"))
        } catch (_: Exception) {
            null
        }
    }

    private fun applyBackup(data: BackupData, overwrite: Boolean) {
        val en = currentLang == "EN"
        var added = 0
        if (overwrite) {
            watchlist = data.items.toMutableList()
            added += data.items.size
            if (data.hasIndices) {
                indexList = data.indices.toMutableList()
                added += data.indices.size
            }
        } else {
            val existing = watchlist.map { it.ticker.uppercase() }.toSet()
            data.items.filter { it.ticker.uppercase() !in existing }.forEach {
                watchlist.add(it)
                added++
            }
            val existingIdx = indexList.map { it.ticker.uppercase() }.toSet()
            data.indices.filter { it.ticker.uppercase() !in existingIdx }.forEach {
                indexList.add(it)
                added++
            }
        }
        // targets of old (v8) backups belong to the Binance / Upbit index items
        fun legacy(ticker: String, value: Double?) {
            if (value == null) return
            val i = indexList.indexOfFirst { it.ticker == ticker }
            if (i >= 0 && (overwrite || indexList[i].targetPrice == null)) {
                indexList[i] = indexList[i].copy(
                    targetPrice = value,
                    targetSide = MarketRepository.sideFor(value, indexList[i].currentPrice)
                )
            }
        }
        legacy(MarketRepository.TICKER_UPBIT, data.legacyUpbit)
        legacy(MarketRepository.TICKER_BINANCE, data.legacyBinance)
        refreshChartTargetSpinner()
        saveAllPreferences()
        renderWatchlistEditor()
        renderAllHomeCards()
        refreshMarket(speakOut = false, sendPush = false)
        Toast.makeText(
            this,
            if (en) "Restored ($added items)" else "불러오기 완료 (${added}개)",
            Toast.LENGTH_LONG
        ).show()
    }

    private fun handleImportText(text: String?) {
        val data = text?.let { parseBackup(it) }
        if (data == null) {
            Toast.makeText(
                this,
                if (currentLang == "EN") "This file cannot be imported" else "불러올 수 없는 파일입니다",
                Toast.LENGTH_LONG
            ).show()
        } else {
            confirmImport(data)
        }
    }

    private fun confirmImport(data: BackupData) {
        val en = currentLang == "EN"
        if (data.items.isEmpty() && data.indices.isEmpty() && data.legacyUpbit == null && data.legacyBinance == null) {
            Toast.makeText(this, if (en) "Nothing to import" else "불러올 내용이 없습니다", Toast.LENGTH_SHORT).show()
            return
        }
        showThemedDialog(
            title = if (en) "Restore watchlist" else "관심종목 불러오기",
            message = if (en) "${data.items.size} stocks and ${data.indices.size} indices found. Overwrite replaces your current lists; Merge only adds items you don't have yet."
            else "종목 ${data.items.size}개, 지수 ${data.indices.size}개를 찾았어요.\n덮어쓰기: 현재 목록을 이 백업으로 교체\n합치기: 없는 항목만 추가",
            buttons = listOf(
                DialogBtn(if (en) "Cancel" else "취소", false) { d, _ -> d.dismiss() },
                DialogBtn(if (en) "Merge" else "합치기", false) { d, _ ->
                    applyBackup(data, overwrite = false)
                    d.dismiss()
                },
                DialogBtn(if (en) "Overwrite" else "덮어쓰기", true) { d, _ ->
                    applyBackup(data, overwrite = true)
                    d.dismiss()
                }
            )
        )
    }

    private fun copyToClipboard(label: String, text: String) {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText(label, text))
    }

    private fun readClipboardText(): String {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        return cm.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(this)?.toString() ?: ""
    }

    private fun showBackupExportDialog() {
        val en = currentLang == "EN"
        val tc = themeColors()
        showThemedSheet(
            title = if (en) "Back up watchlist" else "관심종목 백업",
            build = { content, ctl ->
                addSheetText(
                    content,
                    if (en) "Saves ${watchlist.size} stocks with order, board / alert checks and target prices (incl. Upbit / Binance targets)."
                    else "종목 ${watchlist.size}개와 순서, 전광판·알림 체크, 지정가(Upbit/Binance 포함)를 저장합니다.",
                    12.5f
                )
                addSheetText(
                    content,
                    if (en) "File location: Downloads/$backupDirName" else "파일 위치: 다운로드/$backupDirName",
                    12f, true, tc.accent
                )
                addSheetButton(content, if (en) "Save as file" else "파일로 저장", true) {
                    val path = saveBackupFile()
                    Toast.makeText(
                        this,
                        if (path != null) (if (en) "Saved: $path" else "저장됨: $path")
                        else (if (en) "Could not save the file" else "파일을 저장하지 못했어요"),
                        Toast.LENGTH_LONG
                    ).show()
                    ctl.dismiss()
                }
                addSheetButton(content, if (en) "Copy as text" else "텍스트로 복사", false) {
                    copyToClipboard("watchlist-backup", buildBackupJson())
                    Toast.makeText(
                        this,
                        if (en) "Copied. Paste it into a note or chat to keep it." else "복사했어요. 메모나 메신저에 붙여두세요.",
                        Toast.LENGTH_LONG
                    ).show()
                    ctl.dismiss()
                }
            },
            buttons = listOf(DialogBtn(if (en) "Close" else "닫기", false) { d, _ -> d.dismiss() })
        )
    }

    private fun showRestoreSheet() {
        scope.launch {
            val entries = withContext(Dispatchers.IO) {
                listBackups().map { e ->
                    val count = readBackupText(e)?.let { b -> parseBackup(b)?.let { it.items.size + it.indices.size } } ?: -1
                    Pair(e, count)
                }
            }
            showRestoreSheetUi(entries)
        }
    }

    private fun showRestoreSheetUi(entries: List<Pair<BackupEntry, Int>>) {
        val en = currentLang == "EN"
        val tc = themeColors()
        val dateFmt = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US)
        showThemedSheet(
            title = if (en) "Restore watchlist" else "관심종목 불러오기",
            build = { content, ctl ->
                if (entries.isEmpty()) {
                    addSheetText(
                        content,
                        if (en) "No saved backups found in Downloads/$backupDirName." else "다운로드/$backupDirName 에 저장된 백업이 없어요.",
                        12.5f, false, tc.secondaryText
                    )
                }
                entries.forEach { (e, count) ->
                    val row = LinearLayout(this).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        setBackgroundResource(tc.inputBg)
                        setPadding(dp(12), dp(8), dp(10), dp(8))
                        layoutParams = LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT
                        ).apply { topMargin = dp(8) }
                    }
                    val info = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
                    info.addView(TextView(this).apply {
                        text = dateFmt.format(Date(e.modifiedSec * 1000L))
                        textSize = 13.5f
                        setTypeface(typeface, Typeface.BOLD)
                        setTextColor(tc.primaryText)
                    })
                    info.addView(TextView(this).apply {
                        text = if (count >= 0) (if (en) "$count items" else "${count}개 항목")
                        else (if (en) "Unreadable file" else "읽을 수 없는 파일")
                        textSize = 11.5f
                        setTextColor(tc.secondaryText)
                    })
                    row.addView(info, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
                    val btnLoad = makeThemedButton(if (en) "Restore" else "불러오기", true, true)
                    val btnDel = makeThemedButton(if (en) "Delete" else "삭제", false, true)
                    row.addView(btnLoad, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(34)).apply {
                        marginStart = dp(6)
                    })
                    row.addView(btnDel, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(34)).apply {
                        marginStart = dp(6)
                    })
                    btnLoad.setOnClickListener {
                        val data = scopeReadBackup(e)
                        ctl.dismiss()
                        if (data == null) {
                            Toast.makeText(this, if (en) "This file cannot be imported" else "불러올 수 없는 파일입니다", Toast.LENGTH_LONG).show()
                        } else {
                            confirmImport(data)
                        }
                    }
                    btnDel.setOnClickListener {
                        confirmDeleteBackups(listOf(e)) {
                            ctl.dismiss()
                            showRestoreSheet()
                        }
                    }
                    content.addView(row)
                }
                addSheetButton(content, if (en) "Choose a file…" else "파일 선택…", false) {
                    ctl.dismiss()
                    openBackupLauncher.launch(arrayOf("*/*"))
                }
                addSheetButton(content, if (en) "Paste text…" else "텍스트 붙여넣기…", false) {
                    ctl.dismiss()
                    showPasteDialog()
                }
                if (entries.isNotEmpty()) {
                    addSheetButton(content, if (en) "Delete all backups" else "백업 전체 삭제", false) {
                        confirmDeleteBackups(entries.map { it.first }) {
                            ctl.dismiss()
                            showRestoreSheet()
                        }
                    }
                }
            },
            buttons = listOf(DialogBtn(if (en) "Close" else "닫기", false) { d, _ -> d.dismiss() })
        )
    }

    private fun scopeReadBackup(e: BackupEntry): BackupData? = readBackupText(e)?.let { parseBackup(it) }

    private fun confirmDeleteBackups(list: List<BackupEntry>, onDone: () -> Unit) {
        val en = currentLang == "EN"
        showThemedDialog(
            title = if (en) "Delete backup" else "백업 삭제",
            message = if (list.size == 1) (if (en) "Delete this backup file?" else "이 백업 파일을 삭제할까요?")
            else (if (en) "Delete all ${list.size} backup files?" else "백업 파일 ${list.size}개를 모두 삭제할까요?"),
            buttons = listOf(
                DialogBtn(if (en) "Cancel" else "취소", false) { d, _ -> d.dismiss() },
                DialogBtn(if (en) "Delete" else "삭제", true) { d, _ ->
                    var failed = 0
                    list.forEach { if (!deleteBackup(it)) failed++ }
                    d.dismiss()
                    if (failed > 0) {
                        Toast.makeText(
                            this,
                            if (en) "$failed file(s) could not be deleted here. Delete them in the Files app."
                            else "${failed}개 파일은 앱에서 지울 수 없어요. 파일 앱에서 삭제해 주세요.",
                            Toast.LENGTH_LONG
                        ).show()
                    } else {
                        Toast.makeText(this, if (en) "Deleted" else "삭제했어요", Toast.LENGTH_SHORT).show()
                    }
                    onDone()
                }
            )
        )
    }

    private fun showPasteDialog() {
        val en = currentLang == "EN"
        showThemedDialog(
            title = if (en) "Paste backup text" else "백업 텍스트 붙여넣기",
            message = if (en) "Paste the text you copied with \"Copy as text\"." else "\"텍스트로 복사\"로 복사해 둔 내용을 붙여넣으세요.",
            inputHint = if (en) "Backup text" else "백업 텍스트",
            multiline = true,
            buttons = listOf(
                DialogBtn(if (en) "Cancel" else "취소", false) { d, _ -> d.dismiss() },
                DialogBtn(if (en) "Paste" else "붙여넣기", false) { d, _ -> d.setInput(readClipboardText()) },
                DialogBtn(if (en) "Restore" else "불러오기", true) { d, raw ->
                    d.dismiss()
                    handleImportText(raw)
                }
            )
        )
    }

    // ---------- guides ----------

    private fun addGuideSections(content: LinearLayout, sections: List<Pair<String, String>>) {
        val tc = themeColors()
        sections.forEachIndexed { i, (heading, body) ->
            content.addView(TextView(this).apply {
                text = heading
                textSize = 14.5f
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(tc.accent)
                setPadding(0, if (i == 0) dp(2) else dp(16), 0, dp(4))
            })
            content.addView(TextView(this).apply {
                text = body
                textSize = 12.5f
                setTextColor(tc.primaryText)
                setLineSpacing(dp(3).toFloat(), 1f)
            })
        }
    }

    private fun showGuideSheet() {
        val en = currentLang == "EN"
        showThemedSheet(
            title = if (en) "Guide" else "이용 가이드",
            build = { content, _ -> addGuideSections(content, guideSections(en)) },
            buttons = listOf(DialogBtn(if (en) "Close" else "닫기", false) { d, _ -> d.dismiss() }),
            maxHeightFrac = 0.72f
        )
    }

    private fun showApiGuideSheet() {
        val en = currentLang == "EN"
        showThemedSheet(
            title = if (en) "Custom API setup guide" else "추가 API 설정 가이드",
            build = { content, _ -> addGuideSections(content, apiGuideSections(en)) },
            buttons = listOf(DialogBtn(if (en) "Close" else "닫기", false) { d, _ -> d.dismiss() }),
            maxHeightFrac = 0.72f
        )
    }

    private fun guideSections(en: Boolean): List<Pair<String, String>> = if (en) listOf(
        "1. Getting started" to
            "• Top right of Home: 🔔 repeat alert (reads prices at every interval), 🎯 target alert (announces the moment a target price is hit), settings and exit. Lit icon = ON.\n• Phone Back key: Settings → Home, Home → exit the app.",
        "2. How alerts work" to
            "• Two independent alerts: 🔔 Repeat (periodic reading) and 🎯 Target price. Turning one off never affects the other.\n• Two levels: the global switch (home buttons or Settings) and the per-item checkboxes (📺 Board, 🔔 Repeat, 🎯 Target) in the watchlist / watch-index popup. An alert sounds only when both are ON.\n• Saving a target price switches that item's 🎯 on automatically.\n• Reading order (Settings → Repeat alert settings): Stocks first or Indices first. The Fear & Greed index is always last.\n• Target alerts are checked on their own, not at the repeat interval. With the app closed they are watched every 10 seconds in the background (only while at least one target is set). Exclude the app from battery optimization so Android does not stop it.",
        "3. Watchlist & watch-indices" to
            "• Tap the list-edit button next to \"★ Watchlist\" or \"★ Watch Indices\" on Home, or tap the \"LIVE TICKER BOARD\" title. A popup opens with two tabs: Watchlist | Watch indices.\n• Type a name or ticker in the top box; matching items appear below, tap one to add it (Apple, AAPL, 005930, KOSPI, ^N225 ...). Tickers like ^KS11 or ES=F are put into Watch indices automatically.\n• Watch indices tab: \"Choose popular indices\" adds Korea / US indices and US futures with one tap. Binance BTC and Upbit BTC are there by default.\n• 📺 🔔 🎯 headers select / clear a whole column. The ↕ button reorders (press and drag). The trash button deletes.",
        "4. Ticker format & source" to
            "• KOSPI: 6 digits + .KS (005930.KS)  •  KOSDAQ: 6 digits + .KQ (247540.KQ)\n• US stocks / ETFs: ticker (AAPL, NVDA, SPY)\n• Indices: ^KS11 (KOSPI), ^GSPC (S&P 500), ^IXIC (Nasdaq) ... Futures: ES=F, NQ=F, YM=F\n• Codes and search come from Yahoo Finance (finance.yahoo.com). Korean stocks and indices are shown by Yahoo as delayed quotes.",
        "5. Target price alerts" to
            "• Tap a card (Home or ticker board): it grows into a zoom view. Tap the \"🎯 Target\" line to enter a price and save.\n• Stocks alert when the price reaches the target or higher.\n• Indices (incl. Bitcoin) alert whenever the price crosses the target, up or down, and again when it crosses back.",
        "6. Zoom view & full screen" to
            "• Pinch the price to resize it (up to the largest size that fits). Double-tap cycles Max → Default → Min. A− / A+ also resize. The size is remembered.\n• Prices refresh every 2–3 seconds while the zoom view is open.\n• Full: rotates to landscape and fills the screen with the live price. Top icons: choose another item (watch-indices, watchlist, or search any stock), chart on/off, close.\n• The chart panel sits at the bottom (starts at 20 % of the height). Drag its top edge to resize; the size is remembered. It has the main chart features: timeframe, line / candle, refresh, high / low, touch a point to see its price.\n• Long-press a card for quote diagnostics (source, session, last candle time).",
        "7. Pre-market / after-hours / overnight" to
            "• US stocks show the session next to the name: Pre, After, and Night (the overnight session, \"주간거래\" in Korea).\n• Winter (EST) times in Korea: Night 10:00–18:00, Pre 18:00–23:30, Regular 23:30–06:00, After 06:00–10:00 (one hour earlier in summer).\n• Change is measured against the regular-session close.\n• If a price looks stuck, long-press the card: the diagnostics show where the price came from.",
        "8. Price chart" to
            "• The button left of refresh switches between line and candle charts (remembered).\n• In every timeframe the right end moves with the live price, and a new candle opens when the period rolls over.",
        "9. Voice alerts & options" to
            "• Repeat interval: enter hours / minutes / seconds and press Save.\n• Reading content: Fear & Greed, today's change, change since the previous alert.\n• Checkbox options are saved instantly. Keep screen on: the screen stays on while the app is open.",
        "10. Backup & restore" to
            "• In the popup press \"Backup\": stocks, indices, board / repeat / target checks and target prices are saved.\n• File location: Downloads/SmartMarketVoiceAlert (SmartMarketVoiceAlert-watchlist-date-time.json). \"Copy as text\" keeps it in a note or chat.\n• \"Restore\" lists saved backups with Restore and Delete; you can also choose a file (the picker opens in that folder) or paste text. Choose Overwrite or Merge.\n• Files stay after uninstalling; after reinstalling use \"Choose a file…\". Delete them in the phone's Files app if they are not listed.\n• Android 9 or lower: backups go to the app folder and are removed with the app; use text copy.\n• Theme, voice options and the API key are not part of the backup.",
        "11. Theme & language" to
            "• Pick PINK / BLACK / WHITE and Korean / English in Settings. They apply and save immediately.",
        "12. Data sources" to
            "• Upbit Bitcoin (KRW): api.upbit.com  •  Binance Bitcoin (USD): api.binance.com\n• Stock / index quotes, charts, search: Yahoo Finance (query1/query2.finance.yahoo.com) or your custom API (stocks)\n• Fear & Greed: api.alternative.me\n• Prices may be delayed or inaccurate. Investment decisions are your own responsibility."
    ) else listOf(
        "1. 시작하기" to
            "• 홈 오른쪽 위: 🔔 반복 알림(주기마다 시세 읽기), 🎯 지정가 알림(지정가에 닿는 즉시 알림), 설정, 종료. 불이 켜진 아이콘이 ON입니다.\n• 폰 뒤로가기: 옵션 화면에서는 홈으로, 홈에서는 앱 종료입니다.",
        "2. 알림 구조" to
            "• 서로 독립된 알림 두 가지: 🔔 반복 알림(주기 읽기)과 🎯 지정가 알림. 하나를 꺼도 다른 쪽은 그대로 동작합니다.\n• 켜고 끄는 단계는 두 가지입니다. 전체 스위치(홈 버튼 또는 옵션)와 항목별 체크(📺 전광판, 🔔 반복, 🎯 지정가). 둘 다 켜져 있어야 알림이 나옵니다.\n• 지정가를 저장하면 그 항목의 🎯 체크가 자동으로 켜집니다.\n• 읽는 순서(옵션 → 반복 알림 설정): 종목 먼저 / 지수 먼저. 공포·탐욕 지수는 항상 마지막입니다.\n• 지정가는 반복 주기와 상관없이 따로 확인합니다. 앱을 닫아 두어도 지정가가 하나라도 설정돼 있으면 10초마다 백그라운드에서 확인합니다. 안드로이드가 앱을 멈추지 않도록 이 앱을 배터리 최적화에서 제외해 두세요.",
        "3. 관심종목·관심지수" to
            "• 홈의 '★ 관심종목' / '★ 관심지수' 옆 목록 편집 버튼이나 'LIVE TICKER BOARD' 제목을 누르면 설정 팝업이 열리고, 위에 관심종목 | 관심지수 두 탭이 있습니다.\n• 위 입력칸에 이름이나 코드를 입력하면 후보가 나타나고, 누르면 추가됩니다(애플, AAPL, 005930, 코스피, ^N225 …). ^KS11, ES=F 같은 코드는 자동으로 관심지수에 들어갑니다.\n• 관심지수 탭의 '대표 지수 선택'으로 한국·미국 지수와 미국 선물을 한 번에 추가합니다. Binance BTC, Upbit BTC는 기본으로 들어 있습니다.\n• 📺 🔔 🎯 머리글을 누르면 그 열을 전체 선택/해제합니다. ↕ 버튼은 순서편집(누른 채 이동), 휴지통은 삭제입니다.",
        "4. 종목 코드 형식과 출처" to
            "• 코스피: 6자리 + .KS (005930.KS)  •  코스닥: 6자리 + .KQ (247540.KQ)\n• 미국 주식·ETF: 영문 티커 (AAPL, NVDA, SPY)\n• 지수: ^KS11(코스피), ^GSPC(S&P 500), ^IXIC(나스닥) … 선물: ES=F, NQ=F, YM=F\n• 코드와 검색은 Yahoo Finance(finance.yahoo.com) 기준입니다. 한국 종목·지수는 야후가 지연 시세로 표시합니다.",
        "5. 지정가 알림" to
            "• 카드(홈 또는 전광판)를 누르면 확대 화면이 열립니다. '🎯 지정가' 줄을 눌러 값을 입력하고 저장하세요.\n• 주식은 현재가가 지정가 이상이 되면 알립니다.\n• 지수(비트코인 포함)는 지정가를 위로 돌파하거나 아래로 하락할 때마다 알리고, 다시 반대로 지나가도 알립니다.",
        "6. 확대 화면과 가로 전체 화면" to
            "• 시세 글씨를 두 손가락으로 벌리거나 오므리면 크기가 바뀝니다(화면에 맞는 최대까지). 두 번 탭하면 최대 → 기본 → 최소 순서로 돌아갑니다. A− / A+ 버튼도 같고, 크기는 저장됩니다.\n• 확대 화면의 시세는 2~3초마다 자동 갱신됩니다.\n• '전체' 버튼: 화면이 가로로 돌아가며 시세가 화면 가득 실시간으로 표시됩니다. 위쪽 아이콘으로 다른 항목 선택(관심지수, 관심종목, 새로 검색), 그래프 켜기/끄기, 닫기를 합니다.\n• 그래프는 아래쪽에 나오고 처음에는 화면 높이의 20%입니다. 위쪽 경계선을 끌어서 높이를 바꾸면 기억합니다. 메인 그래프 기능(시간 단위, 선/봉, 새로고침, 최고·최저, 터치 가격)이 모두 들어 있습니다.\n• 카드를 길게 누르면 시세 진단(출처, 세션, 마지막 캔들 시각)이 열립니다.",
        "7. 프리마켓·애프터마켓·주간거래" to
            "• 미국 주식은 종목명 옆에 세션이 표시됩니다. 프리, 애프터, 주간(미국 야간 거래 = 한국의 '주간거래').\n• 겨울(EST) 한국 시간: 주간 10:00~18:00, 프리 18:00~23:30, 정규 23:30~06:00, 애프터 06:00~10:00 (여름에는 1시간 빠름).\n• 등락은 정규장 종가 기준입니다.\n• 시세가 멈춘 것 같으면 카드를 길게 눌러 진단을 확인하세요. 시세 출처가 나옵니다.",
        "8. 시세 그래프" to
            "• 새로고침 왼쪽 버튼으로 선 그래프와 봉(캔들) 그래프를 전환합니다. 선택은 저장됩니다.\n• 어떤 시간 단위에서도 오른쪽 끝이 현재가를 따라 움직이고, 기간이 바뀌면 새 봉이 생깁니다.",
        "9. 음성 알림과 옵션" to
            "• 반복주기: 시·분·초를 입력하고 '저장'을 누르면 적용됩니다.\n• 읽는 내용: 공포·탐욕 지수, 당일 등락, 이전 알림 대비 등락.\n• 체크 항목은 바꾸는 즉시 저장됩니다. 화면 항상 켜기: 앱을 켜 둔 동안 화면이 꺼지지 않습니다.",
        "10. 백업과 복원" to
            "• 팝업 아래 '백업 저장'을 누르면 종목, 지수, 📺🔔🎯 체크, 지정가가 저장됩니다.\n• 파일 위치: 다운로드/SmartMarketVoiceAlert (SmartMarketVoiceAlert-watchlist-날짜-시간.json). '텍스트로 복사'는 메모나 메신저에 보관합니다.\n• '불러오기'에서 저장된 백업을 불러오기·삭제하거나, 파일 선택(그 폴더에서 열림), 텍스트 붙여넣기를 쓸 수 있습니다. 덮어쓰기와 합치기를 고르세요.\n• 앱을 삭제해도 파일은 남습니다. 재설치 뒤에는 '파일 선택'으로 불러오고, 목록에 없는 파일은 폰의 '파일' 앱에서 지우세요.\n• 안드로이드 9 이하는 앱 전용 폴더에 저장되어 앱 삭제 시 함께 지워집니다. 텍스트 복사를 권장합니다.\n• 테마, 음성 옵션, API 키는 백업에 포함되지 않습니다.",
        "11. 테마와 언어" to
            "• 옵션에서 PINK / BLACK / WHITE 테마와 한국어 / English를 고릅니다. 바로 적용되고 저장됩니다.",
        "12. 데이터 출처" to
            "• Upbit 비트코인(원화): api.upbit.com  •  Binance 비트코인(달러): api.binance.com\n• 주식·지수 시세, 그래프, 검색: Yahoo Finance(query1/query2.finance.yahoo.com) 또는 사용자가 등록한 추가 API(주식)\n• 공포·탐욕 지수: api.alternative.me\n• 시세는 지연되거나 오차가 있을 수 있으며, 투자 판단의 책임은 사용자에게 있습니다."
    )

    private fun apiGuideSections(en: Boolean): List<Pair<String, String>> = if (en) listOf(
        "What is the custom API?" to
            "• By default stock prices come from Yahoo Finance. If you register a custom API, stock quotes are requested from it first; if it fails or returns no price, the app falls back to Yahoo automatically.\n• It applies to stocks in your watchlist only. Upbit, Binance, the price chart and the Pre / After tag are not affected.",
        "Step 1. API URL" to
            "• Enter the address of a quote API that returns JSON. Put {SYMBOL} where the ticker goes; the app replaces it with each ticker (AAPL, 005930.KS …).\n• Example: https://example.com/quote?symbol={SYMBOL}\n• Use https:// addresses. Plain http:// is blocked by Android.",
        "Step 2. API key" to
            "• If you fill in the key box, \"apikey=YOUR_KEY\" is added to the end of every request.\n• If the service wants another name (for example token=), leave the key box empty and write it into the URL yourself, e.g. https://example.com/quote?symbol={SYMBOL}&token=YOUR_KEY\n• The key is stored on this phone only and is not included in backups. Do not share screenshots that show it.",
        "Step 3. Response format" to
            "• The API must return one JSON object. Fields the app reads:\n   price (or c) – current price, required, greater than 0\n   changePercent (or dp) – change in %\n   changeAmount (or d) – change amount\n   name – company name (optional)\n• Example: {\"price\":187.32,\"changePercent\":1.25,\"changeAmount\":2.31,\"name\":\"Apple\"}\n• Finnhub style responses (c, dp, d) work as they are. For Finnhub use https://finnhub.io/api/v1/quote?symbol={SYMBOL}&token=YOUR_KEY and leave the key box empty. Check each service's terms and call limits yourself.",
        "Step 4. Test" to
            "• Press the check button next to the key box. The app calls your URL once with {SYMBOL} = AAPL and shows \"Connected\" if the answer is not empty.\n• The test does not verify the JSON fields. If prices do not show up later, re-check Step 3.",
        "Troubleshooting" to
            "• Prices look the same as before: the API failed, returned no price, or the format differs, so Yahoo was used.\n• \"Check URL/Key\": wrong address, wrong key, http:// instead of https://, or no internet.\n• Many requests are sent (every few seconds while the app is open), so watch your API's call limit.",
        "Turning it off" to
            "• Clear the URL box and the app goes back to Yahoo Finance."
    ) else listOf(
        "추가 API란?" to
            "• 기본으로는 Yahoo Finance에서 주식 시세를 가져옵니다. 추가 API를 등록하면 주식 시세를 그 API에 먼저 요청하고, 실패하거나 가격이 없으면 자동으로 Yahoo로 대신합니다.\n• 관심종목의 주식에만 적용됩니다. Upbit, Binance, 시세 그래프, 프리/애프터 표시는 해당되지 않습니다.",
        "1단계. API 주소 입력" to
            "• JSON으로 시세를 돌려주는 API 주소를 입력합니다. 종목 코드가 들어갈 자리에 {SYMBOL}을 적으면 앱이 종목마다 코드(AAPL, 005930.KS …)로 바꿔서 요청합니다.\n• 예: https://example.com/quote?symbol={SYMBOL}\n• 주소는 https:// 로 시작해야 합니다. http:// 는 안드로이드에서 막힙니다.",
        "2단계. API 키 입력" to
            "• API Key 칸에 키를 넣으면 모든 요청 주소 끝에 \"apikey=내키\"가 자동으로 붙습니다.\n• 서비스가 다른 이름(예: token=)을 요구하면 키 칸은 비워 두고 주소에 직접 적으세요. 예: https://example.com/quote?symbol={SYMBOL}&token=내키\n• 키는 이 폰에만 저장되고 백업 파일에는 들어가지 않습니다. 키가 보이는 화면은 공유하지 마세요.",
        "3단계. 응답 형식 맞추기" to
            "• API는 JSON 객체 하나를 돌려줘야 합니다. 앱이 읽는 항목은 다음과 같습니다.\n   price (또는 c) – 현재가, 필수이며 0보다 커야 합니다\n   changePercent (또는 dp) – 등락률(%)\n   changeAmount (또는 d) – 등락 금액\n   name – 회사명(선택)\n• 예: {\"price\":187.32,\"changePercent\":1.25,\"changeAmount\":2.31,\"name\":\"Apple\"}\n• Finnhub 형식(c, dp, d)은 그대로 읽힙니다. Finnhub는 https://finnhub.io/api/v1/quote?symbol={SYMBOL}&token=내키 처럼 주소에 키를 직접 적고 키 칸은 비워 두세요. 각 서비스의 이용약관과 호출 한도는 직접 확인하세요.",
        "4단계. 연결 테스트" to
            "• 키 칸 옆 체크 버튼을 누르면 {SYMBOL}을 AAPL로 바꿔 한 번 요청하고, 응답이 비어 있지 않으면 \"연결 정상\"이라고 알려줍니다.\n• 테스트는 JSON 항목까지 검사하지 않습니다. 나중에 가격이 안 나오면 3단계를 다시 확인하세요.",
        "문제가 있을 때" to
            "• 가격이 예전과 같다: API 호출이 실패했거나 가격이 없거나 형식이 달라서 Yahoo 시세가 쓰인 것입니다.\n• \"응답 확인 필요\": 주소·키 오류, https가 아닌 주소, 인터넷 연결 문제일 수 있습니다.\n• 앱을 켜 두면 몇 초마다 요청이 나가므로 API의 호출 한도를 확인하세요.",
        "끄는 방법" to
            "• API 주소 칸을 비우면 다시 기본 Yahoo Finance 시세를 사용합니다."
    )

    private fun renderKisStatus() {
        if (!::tvKisStatus.isInitialized) return
        val en = currentLang == "EN"
        val hasKeys = etKisAppKey.text.isNotBlank() && etKisAppSecret.text.isNotBlank()
        val r = lastKisTest
        tvKisStatus.text = when {
            r != null && r.ok -> {
                val day = if (r.dayLast > 0.0) {
                    if (en) "  ·  overnight (BAQ) AAPL ${r.dayLast}" else "  ·  주간거래(BAQ) AAPL ${r.dayLast}"
                } else {
                    if (en) "  ·  overnight price: none right now (market closed or not offered)" else "  ·  주간거래 시세: 지금은 없음 (장 외이거나 미제공)"
                }
                (if (en) "Status: connected · AAPL ${r.nasLast}" else "상태: 연결 정상 · AAPL ${r.nasLast}") + day
            }
            r != null -> (if (en) "Status: failed – " else "상태: 실패 – ") + r.error
            !hasKeys -> if (en) "Status: not set" else "상태: 미설정"
            !cbKisEnabled.isChecked -> if (en) "Status: keys saved, switched off" else "상태: 키 저장됨 (사용 안 함)"
            else -> if (en) "Status: keys saved. Press \"Connection test\"." else "상태: 키 저장됨. \"연결 테스트\"를 눌러 확인하세요."
        }
    }

    private fun runKisTest() {
        saveAllPreferences()
        MarketRepository.initKisFromPrefs(getAppPrefs())
        tvKisStatus.text = if (currentLang == "EN") "Testing…" else "확인 중…"
        scope.launch {
            val r = withContext(Dispatchers.IO) { MarketRepository.testKis() }
            lastKisTest = r
            if (r.ok && !cbKisEnabled.isChecked) cbKisEnabled.isChecked = true
            lastKisTest = r
            renderKisStatus()
        }
    }

    private fun kisGuideSections(en: Boolean): List<Pair<String, String>> = if (en) listOf(
        "What it does" to
            "• Yahoo's chart has no prices for the US overnight session (20:00–04:00 ET = about 10:00–18:00 in Korea in winter, called \"주간거래\"). With this option the app asks Korea Investment & Securities (KIS) for those prices instead.\n• It is used only for US stocks during that session. At all other times, and for Korean stocks and indices, the app keeps using Yahoo.",
        "Step 1. Get the keys" to
            "• You need a KIS account. Open KIS Developers (apiportal.koreainvestment.com), log in and apply for the Open API service (real-account trading API).\n• After approval, copy the App Key and App Secret from your account page.",
        "Step 2. Enter them here" to
            "• Paste the App Key and App Secret, tick \"Use Korea Investment & Securities quotes\" and press \"Connection test\".\n• On success you see the AAPL price. The line after it tells whether an overnight (BAQ) price is available right now; outside the overnight session it can be empty.",
        "How it works" to
            "• During the overnight session the app asks KIS with the overnight market codes BAQ (Nasdaq), BAY (NYSE) and BAA (AMEX), finds the right one for each stock and remembers it.\n• The price card shows \"Night\" (주간). Change is measured against the regular-session close.\n• If KIS has no trade yet (it just repeats the previous close), the app keeps the newer after-hours price. If KIS fails, Yahoo is used. Long-press a card for diagnostics.",
        "Notes" to
            "• The access token is valid for 24 hours and is renewed automatically (KIS allows one issue per minute).\n• KIS limits the number of calls per second; with many US stocks the refresh may be slower.\n• Whether the prices are free and how delayed they are follows KIS policy; check it in the KIS Developers portal.\n• Quotes are for your personal use only (redistribution is not allowed). Keep the keys private and do not share screenshots that show them. They are stored on this phone only and are not part of the backup file.",
        "Troubleshooting" to
            "• \"token\" error right after pressing the test twice: wait one minute and retry.\n• Wrong key / secret: re-copy them without spaces.\n• No overnight price: the session may be closed (weekend / holiday) or the stock does not trade overnight.\n• If you restricted IP addresses in the portal, remove the restriction (a phone's IP changes)."
    ) else listOf(
        "무엇을 하나요" to
            "• 야후 차트에는 미국 야간 세션(미국 동부 20:00~04:00 = 겨울 기준 한국 10:00~18:00, 한국에서는 '주간거래') 시세가 없습니다. 이 옵션을 켜면 그 시간 시세를 한국투자증권(KIS) API에서 가져옵니다.\n• 미국 주식의 주간거래 시간에만 사용합니다. 그 밖의 시간과 한국 종목·지수는 계속 야후를 씁니다.",
        "1단계. 키 발급" to
            "• 한국투자증권 계좌가 필요합니다. KIS Developers(apiportal.koreainvestment.com)에 로그인해서 Open API 서비스(실전투자)를 신청하세요.\n• 승인되면 계정 화면에서 App Key와 App Secret을 복사합니다.",
        "2단계. 앱에 입력" to
            "• App Key와 App Secret을 붙여넣고 \"한국투자증권 시세 사용\"을 체크한 뒤 \"연결 테스트\"를 누르세요.\n• 성공하면 AAPL 가격이 나오고, 이어서 지금 주간거래(BAQ) 시세가 나오는지 알려줍니다. 주간거래 시간이 아니면 비어 있을 수 있습니다.",
        "동작 방식" to
            "• 주간거래 시간에 시장 코드 BAQ(나스닥), BAY(뉴욕), BAA(아멕스)로 KIS에 조회하고, 종목마다 맞는 코드를 찾아 기억합니다.\n• 카드에는 '주간'이 표시되고, 등락은 정규장 종가 기준입니다.\n• KIS에 아직 거래가 없어서 전일 종가만 돌려주면(거래량 0) 더 최근인 애프터마켓 가격을 그대로 둡니다. KIS 조회가 실패하면 야후를 씁니다. 카드를 길게 누르면 진단이 나옵니다.",
        "주의사항" to
            "• 접근 토큰은 24시간 유효하고 자동으로 갱신됩니다(KIS는 1분에 1회만 발급).\n• KIS는 초당 호출 횟수를 제한합니다. 미국 종목이 많으면 갱신이 느려질 수 있습니다.\n• 시세가 무료인지, 얼마나 지연되는지는 KIS 정책을 따릅니다. KIS Developers 포털에서 확인하세요.\n• 시세는 개인 용도로만 쓰세요(재배포 금지). 키는 남에게 보이지 않게 하고, 키가 보이는 화면은 공유하지 마세요. 키는 이 폰에만 저장되고 백업 파일에 들어가지 않습니다.",
        "문제 해결" to
            "• 테스트를 연달아 눌렀을 때 'token' 오류: 1분 뒤 다시 시도하세요.\n• 키 오류: 공백 없이 다시 복사해서 붙여넣으세요.\n• 주간거래 시세가 비어 있음: 장이 닫혀 있거나(주말·휴장) 야간 거래를 안 하는 종목일 수 있습니다.\n• 포털에서 IP 제한을 걸어 두었다면 풀어 주세요(폰의 IP는 자주 바뀝니다)."
    )

    private fun showKisGuideSheet() {
        val en = currentLang == "EN"
        showThemedSheet(
            title = if (en) "KIS setup guide" else "한국투자증권 설정 가이드",
            build = { content, _ -> addGuideSections(content, kisGuideSections(en)) },
            buttons = listOf(DialogBtn(if (en) "Close" else "닫기", false) { d, _ -> d.dismiss() }),
            maxHeightFrac = 0.72f
        )
    }

    private fun renderCustomApiStatus() {
        val en = currentLang == "EN"
        tvCustomApiStatus.text = when (customApiStatusCode) {
            1 -> if (en) "Custom API: Connected" else "추가 API 상태: 연결 정상"
            2 -> if (en) "Custom API: Check URL/Key" else "추가 API 상태: 응답 확인 필요"
            else -> if (en) "Custom API: Not set (using default public quotes)" else "추가 API 상태: 미등록 (기본 공개 시세 사용 중)"
        }
    }

    private fun applyThemeAndLanguage() {
        val isDark = currentTheme == "BLACK"
        val isWhite = currentTheme == "WHITE"

        val screenDrawableRes = when {
            isDark -> R.drawable.bg_black_theme_screen
            isWhite -> R.drawable.bg_white_theme_screen
            else -> R.drawable.bg_pastel_pink_screen
        }
        val mainCardDrawableRes = when {
            isDark -> R.drawable.bg_black_sharp_card
            isWhite -> R.drawable.bg_white_sharp_card
            else -> R.drawable.bg_pastel_pink_card
        }
        val subCardDrawableRes = when {
            isDark -> R.drawable.bg_sub_sharp_dark
            isWhite -> R.drawable.bg_sub_sharp_light
            else -> R.drawable.bg_sub_pink_card
        }
        val pillDrawableRes = when {
            isDark -> R.drawable.bg_live_pill_sharp_dark
            isWhite -> R.drawable.bg_live_pill_sharp_light
            else -> R.drawable.bg_live_pill
        }
        val reorderBtnDrawableRes = when {
            isDark -> R.drawable.btn_reorder_black
            isWhite -> R.drawable.btn_reorder_white
            else -> R.drawable.btn_reorder_pink
        }
        val reorderBtnTextColor = when {
            isDark -> Color.parseColor("#F8FAFC")
            isWhite -> Color.parseColor("#0F172A")
            else -> Color.parseColor("#FFFFFF")
        }

        val primaryText = when {
            isDark -> Color.parseColor("#F8FAFC")
            isWhite -> Color.parseColor("#0F172A")
            else -> Color.parseColor("#4A2545")
        }
        val secondaryText = when {
            isDark -> Color.parseColor("#CBD5E1")
            isWhite -> Color.parseColor("#475569")
            else -> Color.parseColor("#6B7280")
        }
        val hintText = when {
            isDark -> Color.parseColor("#94A3B8")
            isWhite -> Color.parseColor("#64748B")
            else -> Color.parseColor("#9CA3AF")
        }

        rootContainer.setBackgroundResource(screenDrawableRes)

        listOf(
            R.id.cardHeader, R.id.cardSettingsHeader, R.id.cardMarquee, R.id.cardChart,
            R.id.cardWatchlistHome, R.id.cardIndexHome, R.id.cardThemeLang, R.id.cardWatchlistConfig,
            R.id.cardAlertOptions, R.id.cardCustomApi, R.id.cardKis, R.id.cardGuide
        ).forEach { id ->
            findViewById<View>(id).setBackgroundResource(mainCardDrawableRes)
        }

        listOf(
            R.id.priceChartView
        ).forEach { id ->
            findViewById<View>(id).apply {
                setBackgroundResource(subCardDrawableRes)
                elevation = 0f
            }
        }

        listOf(
            R.id.spnChartTarget, R.id.spnTimeframe
        ).forEach { id ->
            findViewById<View>(id).setBackgroundResource(pillDrawableRes)
        }
        updateAlarmIconVisual()
        updateReorderButtonVisual()
        applyIconButtonTheme()

        listOf(
            tvMarqueeTitle, tvChartHeader, tvChartCurrentLabel, tvChartLiveTime, tvChartCurrentPrice, tvChartSelectedLabel, tvChartSelectedPrice, tvChartHighLowOutside,
            tvChartTargetLabel, tvChartAutoRefreshInfo, tvWatchlistTitle,
            tvSpeechRateLabel, tvCustomApiStatus, tvKisStatus, tvKisDesc, tvSpeakNowHint,
            tvReorderGuide, findViewById<TextView>(R.id.tvSettingsHeader),
            findViewById<TextView>(R.id.tvThemeLangLabel),
            findViewById<TextView>(R.id.tvWatchlistConfigTitle),
            findViewById<TextView>(R.id.tvAlertOptionsTitle),
            findViewById<TextView>(R.id.tvIntervalLabel),
            findViewById<TextView>(R.id.tvVoiceSectionLabel),
            findViewById<TextView>(R.id.tvCustomApiTitle),
            tvKisTitle, cbKisEnabled,
            findViewById<TextView>(R.id.tvGuideTitle),
            cbVoiceFearGreed,
            cbVoiceMarketChange, cbVoicePrevAlertChange,
            cbSpeakerOutput, cbPushNotification, cbKeepScreenOn,
            swSettingsAlertEnabled, swTargetAlertEnabled, tvIndexTitle,
            findViewById<TextView>(R.id.tvAlertOnTitle),
            findViewById<TextView>(R.id.tvRepeatSettingsTitle),
            findViewById<TextView>(R.id.tvReadOrderLabel),
            findViewById<TextView>(R.id.tvMethodTitle)
        ).forEach { it.setTextColor(primaryText) }
        if (::tvIntervalSavedStatus.isInitialized) {
            tvIntervalSavedStatus.setTextColor(secondaryText)
        }
        updateIntervalSavedStatusText()

        val tintState = ColorStateList.valueOf(
            when {
                isDark -> Color.parseColor("#38BDF8")
                isWhite -> Color.parseColor("#2563EB")
                else -> Color.parseColor("#EC4899")
            }
        )
        listOf(
            cbVoiceFearGreed, cbVoiceMarketChange, cbVoicePrevAlertChange, cbSpeakerOutput, cbPushNotification, cbKeepScreenOn, cbKisEnabled
        ).forEach { it.buttonTintList = tintState }

        listOf(tvPinnedHeader, tvPinnedCount, tvIndexBoardHeader, tvIndexBoardCount).forEach { it.setTextColor(secondaryText) }

        listOf(
            etNewTicker, etNewCompanyName,
            etHours, etMinutes, etSeconds, etCustomApiUrl, etCustomApiKey, etKisAppKey, etKisAppSecret
        ).forEach { et ->
            et.setTextColor(primaryText)
            et.setHintTextColor(hintText)
        }

        val chartLine = when {
            isDark -> Color.parseColor("#38BDF8")
            isWhite -> Color.parseColor("#2563EB")
            else -> Color.parseColor("#DC669A")
        }
        val chartFill = when {
            isDark -> Color.parseColor("#5538BDF8")
            isWhite -> Color.parseColor("#5560A5FA")
            else -> Color.parseColor("#66F472B6")
        }
        priceChartView.lang = currentLang
        priceChartView.candleMode = chartCandleMode
        priceChartView.applyCandleColors(themeColors().up, themeColors().down)
        btnChartMode.setImageResource(if (chartCandleMode) R.drawable.ic_action_chart_candle else R.drawable.ic_action_chart_line)
        priceChartView.applyPalette(chartLine, chartFill, primaryText)
        if (::spnTimeframe.isInitialized && ::spnChartTarget.isInitialized) {
            val curTfPos = spnTimeframe.selectedItemPosition.coerceAtLeast(0)
            val tfLabels = timeframeOptions.map { if (currentLang == "EN") it.labelEn else it.labelKo }
            spnTimeframe.adapter = makeThemedSpinnerAdapter(tfLabels)
            spnTimeframe.setSelection(curTfPos, false)

            val curTargetPos = spnChartTarget.selectedItemPosition.coerceAtLeast(0)
            val entries = getChartTargetEntries()
            spnChartTarget.adapter = makeThemedSpinnerAdapter(entries.map { it.display })
            if (entries.isNotEmpty()) {
                spnChartTarget.setSelection(curTargetPos.coerceIn(0, entries.lastIndex), false)
            }
        }

        if (currentLang == "EN") {
            tvMarqueeTitle.text = "🖥 LIVE TICKER BOARD"
            tvPinnedHeader.text = "Pinned Stocks (Watchlist Order)"
            tvChartHeader.text = "📈 Price Chart"
            tvChartCurrentLabel.text = "Current Price"
            tvChartSelectedLabel.text = "Selected Price"
            tvChartTargetLabel.visibility = View.GONE
            tvWatchlistTitle.text = "★ Watchlist"
            tvReorderGuide.text = "Hold & drag an item to reorder live; release to confirm."
            tvIndexTitle.text = "★ Watch Indices"
            tvIndexBoardHeader.text = "Indices"
            tvPinnedHeader.text = "Stocks"
            tabConfigStocks.text = "Watchlist"
            tabConfigIndices.text = "Watch indices"
            btnIndexPresets.text = "Choose popular indices"
            findViewById<TextView>(R.id.tvEditorHeaderHint).text = "Select / clear all"
            findViewById<TextView>(R.id.tvAlertOnTitle).text = "Turn alerts on"
            findViewById<TextView>(R.id.tvRepeatSettingsTitle).text = "Repeat alert settings"
            findViewById<TextView>(R.id.tvReadOrderLabel).text = "Reading order"
            findViewById<TextView>(R.id.tvMethodTitle).text = "How to be notified"
            cbVoiceFearGreed.text = "Fear & Greed"
            cbVoiceMarketChange.text = "Market Change"
            cbVoicePrevAlertChange.text = "Vs Previous Alert"
            cbSpeakerOutput.text = "Speaker Output (Off: Headset or Vibrate)"
            cbPushNotification.text = "Push Notification (Scheduled / Target Alerts)"
            cbKeepScreenOn.text = "Keep screen on (while the app is open)"
            findViewById<TextView>(R.id.tvAlertOptionsTitle).text = "Voice & Alert Settings"
            findViewById<TextView>(R.id.tvIntervalLabel).text = "Repeat Interval (Hr / Min / Sec)"
            btnApplyInterval.text = "Save"
            tvSpeakNowHint.text = "Play Voice Alert (Works Regardless of Alert ON/OFF)"
            btnOpenGuide.text = "📖 Open Guide"
            btnOpenApiGuide.text = "📘 API Setup Guide"
            btnWatchBackup.text = "Backup"
            btnWatchRestore.text = "Restore"
            findViewById<TextView>(R.id.tvGuideDesc).text = "Usage · Tickers · Backup · Data sources"
            findViewById<TextView>(R.id.tvSettingsHeader).text = "Settings"
            findViewById<TextView>(R.id.tvThemeLangLabel).text = "Theme & Language"
            findViewById<TextView>(R.id.tvWatchlistConfigTitle).text = "Watchlist Setup"
            findViewById<TextView>(R.id.tvVoiceSectionLabel).text = "Voice alert items (price + up/down)"
            findViewById<TextView>(R.id.tvCustomApiTitle).text = "Custom API"
            tvKisTitle.text = "Korea Investment & Securities API (US overnight quotes)"
            tvKisDesc.text = "Fetches US overnight-session (\"주간거래\") prices through the KIS Open API. The keys are stored on this phone only."
            cbKisEnabled.text = "Use Korea Investment & Securities quotes"
            btnKisTest.text = "Connection test"
            btnKisGuide.text = "📘 KIS setup guide"
            findViewById<TextView>(R.id.tvGuideTitle).text = "Guide"
            etNewTicker.hint = "Search name or ticker (e.g. Apple, 005930)"
            etNewCompanyName.hint = "Company name (optional)"
            etCustomApiUrl.hint = "API URL (e.g. https://...)"
            etHours.hint = "H"
            etMinutes.hint = "M"
            etSeconds.hint = "S"
        } else {
            tvMarqueeTitle.text = "🖥 LIVE TICKER BOARD"
            tvPinnedHeader.text = "고정 종목 (관심종목 순서)"
            tvChartHeader.text = "📈 시세 그래프"
            tvChartCurrentLabel.text = "현재 시세"
            tvChartSelectedLabel.text = "선택 시세"
            tvChartTargetLabel.visibility = View.GONE
            tvWatchlistTitle.text = "★ 관심종목"
            tvReorderGuide.text = "종목을 누른 채 위아래로 움직이면 순서가 실시간으로 바뀌고, 손을 뗄 때 확정됩니다."
            tvIndexTitle.text = "★ 관심지수"
            tvIndexBoardHeader.text = "지수"
            tvPinnedHeader.text = "종목"
            tabConfigStocks.text = "관심종목"
            tabConfigIndices.text = "관심지수"
            btnIndexPresets.text = "대표 지수 선택"
            findViewById<TextView>(R.id.tvEditorHeaderHint).text = "전체 선택/해제"
            findViewById<TextView>(R.id.tvAlertOnTitle).text = "알림 켜기"
            findViewById<TextView>(R.id.tvRepeatSettingsTitle).text = "반복 알림 설정"
            findViewById<TextView>(R.id.tvReadOrderLabel).text = "읽는 순서"
            findViewById<TextView>(R.id.tvMethodTitle).text = "알리는 방법"
            cbVoiceFearGreed.text = "공포·탐욕 지수"
            cbVoiceMarketChange.text = "당일 시세 등락"
            cbVoicePrevAlertChange.text = "이전 알림 기준 등락"
            cbSpeakerOutput.text = "스피커 출력 (미체크 시 이어폰 연결 또는 진동 알림)"
            cbPushNotification.text = "푸시 알림 (주기/지정가 알림 전용)"
            cbKeepScreenOn.text = "화면 항상 켜기 (앱 실행 중 화면 꺼짐 방지)"
            findViewById<TextView>(R.id.tvAlertOptionsTitle).text = "음성알림 & 알림 설정"
            findViewById<TextView>(R.id.tvIntervalLabel).text = "브리핑 반복주기 (시 / 분 / 초)"
            btnApplyInterval.text = "저장"
            tvSpeakNowHint.text = "음성알림 듣기 (알림 ON/OFF 무관 즉시 재생)"
            btnOpenGuide.text = "📖 가이드 열기"
            btnOpenApiGuide.text = "📘 API 설정 가이드"
            btnWatchBackup.text = "백업 저장"
            btnWatchRestore.text = "불러오기"
            findViewById<TextView>(R.id.tvGuideDesc).text = "사용법 · 종목 코드 · 백업 · 데이터 출처"
            findViewById<TextView>(R.id.tvSettingsHeader).text = "설정"
            findViewById<TextView>(R.id.tvThemeLangLabel).text = "테마 & 언어"
            findViewById<TextView>(R.id.tvWatchlistConfigTitle).text = "관심종목 설정"
            findViewById<TextView>(R.id.tvVoiceSectionLabel).text = "음성알림 항목 선택 (실제 가격 + 상승/하락 안내)"
            findViewById<TextView>(R.id.tvCustomApiTitle).text = "추가 API 등록"
            tvKisTitle.text = "한국투자증권 API (미국 주간거래 시세)"
            tvKisDesc.text = "미국 주식의 주간거래(한국 낮) 시세를 한국투자증권 오픈 API로 가져옵니다. 키는 이 폰에만 저장됩니다."
            cbKisEnabled.text = "한국투자증권 시세 사용"
            btnKisTest.text = "연결 테스트"
            btnKisGuide.text = "📘 KIS 설정 가이드"
            findViewById<TextView>(R.id.tvGuideTitle).text = "이용 가이드"
            etNewTicker.hint = "이름·코드 검색 (예: 삼성전자, AAPL)"
            etNewCompanyName.hint = "회사명(선택)"
            etCustomApiUrl.hint = "API URL (예: https://...)"
            etHours.hint = "시"
            etMinutes.hint = "분"
            etSeconds.hint = "초"
        }
        renderCustomApiStatus()
        renderKisStatus()
        findViewById<TextView>(R.id.tvAppVersion).text = "SmartMarketVoiceAlert v${appVersionText()}"

        val clockBgDrawableRes = when {
            isDark -> R.drawable.bg_sub_sharp_dark
            isWhite -> R.drawable.bg_sub_sharp_light
            else -> R.drawable.bg_sub_pink_card
        }
        val clockPrimaryText = when {
            isDark -> Color.parseColor("#FFFFFF")
            isWhite -> Color.parseColor("#0F172A")
            else -> Color.parseColor("#4A2545")
        }
        val clockSecondaryText = when {
            isDark -> Color.parseColor("#E2E8F0")
            isWhite -> Color.parseColor("#334155")
            else -> Color.parseColor("#6B7280")
        }
        findViewById<View>(R.id.topClockBar).setBackgroundResource(clockBgDrawableRes)
        tvTopClock.setTextColor(clockPrimaryText)
        tvTopDate.setTextColor(clockSecondaryText)

        listOf(
            findViewById<TextView>(R.id.tvThemeSectionTitle),
            findViewById<TextView>(R.id.tvLangSectionTitle),
            findViewById<TextView>(R.id.tvMarqueeLayoutTitle)
        ).forEach { it.setTextColor(primaryText) }

        renderOptionSelectors()
        updateChartRefreshInfoText(getCurrentTimeframeOption())
        renderAllHomeCards()
        renderWatchlistEditor()
    }

    private fun renderReadOrderOptions() {
        val tc = themeColors()
        val en = currentLang == "EN"
        val subBg = cardBackgroundRes()
        containerReadOrder.orientation = LinearLayout.HORIZONTAL
        containerReadOrder.removeAllViews()
        listOf(
            false to (if (en) "Stocks first" else "종목 먼저"),
            true to (if (en) "Indices first" else "지수 먼저")
        ).forEachIndexed { index, (indexFirst, label) ->
            val checked = readIndexFirst == indexFirst
            containerReadOrder.addView(TextView(this).apply {
                text = if (checked) "◉ $label" else "○ $label"
                textSize = spFloat(12.5f)
                setTypeface(typeface, if (checked) Typeface.BOLD else Typeface.NORMAL)
                setTextColor(tc.primaryText)
                setBackgroundResource(subBg)
                gravity = Gravity.CENTER_VERTICAL
                maxLines = 1
                setPadding(dp(12), dp(10), dp(12), dp(10))
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    if (index > 0) marginStart = dp(6)
                }
                setOnClickListener {
                    readIndexFirst = indexFirst
                    saveAllPreferences()
                    renderReadOrderOptions()
                }
            })
        }
    }

    private fun renderOptionSelectors() {
        renderReadOrderOptions()
        val isDark = currentTheme == "BLACK"
        val isWhite = currentTheme == "WHITE"
        val primaryText = when {
            isDark -> Color.parseColor("#F8FAFC")
            isWhite -> Color.parseColor("#0F172A")
            else -> Color.parseColor("#4A2545")
        }
        val subBg = when {
            isDark -> R.drawable.bg_sub_sharp_dark
            isWhite -> R.drawable.bg_sub_sharp_light
            else -> R.drawable.bg_sub_pink_card
        }

        findViewById<TextView>(R.id.tvThemeSectionTitle).text =
            if (currentLang == "EN") "Theme" else "테마 선택"
        findViewById<TextView>(R.id.tvLangSectionTitle).text =
            if (currentLang == "EN") "Language" else "언어 선택"
        findViewById<TextView>(R.id.tvMarqueeLayoutTitle).text =
            if (currentLang == "EN") "Ticker Stock Layout" else "전광판 종목 나열 방식"

        containerThemeOptions.orientation = LinearLayout.HORIZONTAL
        containerThemeOptions.removeAllViews()
        val themes = listOf(
            "PINK" to "PINK",
            "BLACK" to "BLACK",
            "WHITE" to "WHITE"
        )
        themes.forEachIndexed { index, (code, label) ->
            val checked = currentTheme == code
            val row = TextView(this).apply {
                text = if (checked) "◉ $label" else "○ $label"
                textSize = spFloat(12.5f)
                setTypeface(typeface, if (checked) Typeface.BOLD else Typeface.NORMAL)
                setTextColor(primaryText)
                setBackgroundResource(subBg)
                gravity = Gravity.CENTER_VERTICAL
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                setPadding(dp(10), dp(10), dp(10), dp(10))
                layoutParams = LinearLayout.LayoutParams(
                    0,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    1f
                ).apply {
                    if (index > 0) marginStart = dp(6)
                }
                setOnClickListener {
                    currentTheme = code
                    applyThemeAndLanguage()
                    saveAllPreferences()
                }
            }
            containerThemeOptions.addView(row)
        }

        containerLangOptions.orientation = LinearLayout.HORIZONTAL
        containerLangOptions.removeAllViews()
        val langs = listOf(
            "KO" to "한국어",
            "EN" to "English"
        )
        langs.forEachIndexed { index, (code, label) ->
            val checked = currentLang == code
            val row = TextView(this).apply {
                text = if (checked) "◉ $label" else "○ $label"
                textSize = spFloat(12.5f)
                setTypeface(typeface, if (checked) Typeface.BOLD else Typeface.NORMAL)
                setTextColor(primaryText)
                setBackgroundResource(subBg)
                gravity = Gravity.CENTER_VERTICAL
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                setPadding(dp(12), dp(10), dp(12), dp(10))
                layoutParams = LinearLayout.LayoutParams(
                    0,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    1f
                ).apply {
                    if (index > 0) marginStart = dp(8)
                }
                setOnClickListener {
                    currentLang = code
                    applyThemeAndLanguage()
                    saveAllPreferences()
                }
            }
            containerLangOptions.addView(row)
        }

        containerMarqueeLayoutOptions.orientation = LinearLayout.HORIZONTAL
        containerMarqueeLayoutOptions.removeAllViews()
        val layouts = listOf(
            "DUAL" to if (currentLang == "EN") "Dual Grid" else "이중배열",
            "VERTICAL" to if (currentLang == "EN") "Vertical" else "세로 배열"
        )
        layouts.forEachIndexed { index, (mode, label) ->
            val checked = marqueeLayoutMode == mode
            val optionView = TextView(this).apply {
                text = if (checked) "◉ $label" else "○ $label"
                textSize = spFloat(13f)
                setTypeface(typeface, if (checked) Typeface.BOLD else Typeface.NORMAL)
                setTextColor(primaryText)
                setBackgroundResource(subBg)
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(12), dp(10), dp(12), dp(10))
                layoutParams = LinearLayout.LayoutParams(
                    0,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    1f
                ).apply {
                    if (index > 0) marginStart = dp(8)
                }
                setOnClickListener {
                    marqueeLayoutMode = mode
                    saveAllPreferences()
                    renderOptionSelectors()
                    renderAllHomeCards()
                }
            }
            containerMarqueeLayoutOptions.addView(optionView)
        }
    }

    private fun renderAllHomeCards() {
        renderMarquee()
        renderPinnedCards(containerPinnedIndices, indexList.filter { it.showOnMarquee }, "INDEX")
        renderPinnedCards(containerPinnedStocks, watchlist.filter { it.showOnMarquee }, "STOCK")
        renderHomeList(containerIndexHome, indexList, "INDEX")
        renderHomeList(containerWatchlistHome, watchlist, "STOCK")
    }

    private fun renderWatchlistHome() {
        renderHomeList(containerWatchlistHome, watchlist, "STOCK")
    }

    private fun renderIndexHome() {
        renderHomeList(containerIndexHome, indexList, "INDEX")
    }

    private fun formatStockPrice(price: Double, ticker: String, spoken: Boolean = false): String =
        AlertEngine.formatStockValue(price, ticker, currentLang, spoken)

    private fun formatItemPrice(item: WatchlistItem): String =
        if (item.kind == "INDEX") MarketRepository.formatIndexValue(item, item.currentPrice, currentLang)
        else formatStockPrice(item.currentPrice, item.ticker)

    /** "▲ +0.80% ($530.20)": change rate first, amount in brackets */
    private fun formatIndexPctFirst(item: WatchlistItem): String {
        val arrow = if (item.changePercent >= 0.0) "▲" else "▼"
        val pct = String.format(Locale.US, "%s%.2f%%", if (item.changePercent > 0.0) "+" else "", item.changePercent)
        val amt = Math.abs(item.changeAmount)
        val amtTxt = when (MarketRepository.unitOf(item)) {
            "KRW" -> MarketRepository.formatKrw(amt, currentLang)
            "USD" -> MarketRepository.formatUsd(amt, currentLang, fixed2 = true)
            else -> MarketRepository.formatPoints(amt, currentLang)
        }
        return "$arrow $pct ($amtTxt)"
    }

    private fun formatItemDiff(item: WatchlistItem): String =
        if (item.kind == "INDEX") MarketRepository.formatIndexDiff(item, currentLang) else formatStockDiff(item)

    private fun displayCode(item: WatchlistItem): String =
        if (MarketRepository.isCryptoTicker(item.ticker)) "" else item.ticker

    private fun renderMarquee() {
        val snap = latestSnapshot
        if (snap == null) {
            tvFearGreedBadge.text = "Fear & Greed --"
            return
        }
        tvFearGreedBadge.text = if (currentLang == "EN") {
            "Fear & Greed ${snap.fearGreedValue} (${snap.fearGreedClass})"
        } else {
            "공포·탐욕 ${snap.fearGreedValue} (${MarketRepository.localizeFearGreed(snap.fearGreedClass, "KO")})"
        }
    }

    private fun formatStockDiff(item: WatchlistItem): String {
        val isUp = item.changeAmount > 0.0 || (item.changeAmount == 0.0 && item.changePercent > 0.0)
        val isDown = item.changeAmount < 0.0 || (item.changeAmount == 0.0 && item.changePercent < 0.0)
        val signArrow = when {
            isUp -> "▲"
            isDown -> "▼"
            else -> "-"
        }
        val absAmt = abs(item.changeAmount)
        val isKrw = item.ticker.endsWith(".KS") || item.ticker.endsWith(".KQ") || item.currentPrice >= 10000.0
        val amtText = if (isKrw) {
            MarketRepository.formatKrw(absAmt, currentLang)
        } else {
            "$${NumberFormat.getNumberInstance(Locale.US).format(absAmt)}"
        }
        val pctText = String.format(Locale.US, "%.2f%%", item.changePercent)
        val signedPct = if (item.changePercent > 0.0) "+$pctText" else pctText
        return "$signArrow $amtText ($signedPct)"
    }

    private fun cardBackgroundRes(): Int = when (currentTheme) {
        "BLACK" -> R.drawable.bg_sub_sharp_dark
        "WHITE" -> R.drawable.bg_sub_sharp_light
        else -> R.drawable.bg_sub_pink_card
    }

    /** ticker board cards (1 or 2 columns) for stocks or indices */
    private fun renderPinnedCards(container: LinearLayout, items: List<WatchlistItem>, kind: String) {
        container.removeAllViews()
        val en = currentLang == "EN"
        if (kind == "INDEX") {
            tvIndexBoardCount.text = if (en) "${items.size} shown" else "${items.size}개 표시"
            (tvIndexBoardHeader.parent as? View)?.visibility = if (items.isEmpty()) View.GONE else View.VISIBLE
            container.visibility = if (items.isEmpty()) View.GONE else View.VISIBLE
        } else {
            tvPinnedCount.text = if (en) "${items.size} shown" else "${items.size}개 표시"
        }
        val tc = themeColors()
        val subBg = cardBackgroundRes()
        val titleCol = tc.primaryText
        val codeCol = tc.secondaryText

        val cols = if (kind == "INDEX" || marqueeLayoutMode == "DUAL") 2 else 1
        var idx = 0
        var rowIdx = 0
        while (idx < items.size) {
            val rowLayout = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { if (rowIdx > 0) topMargin = dp(8) }
            }
            for (c in 0 until cols) {
                val item = items.getOrNull(idx)
                if (item != null) {
                    val trendColor = if (item.changePercent >= 0.0) tc.up else tc.down
                    val card = LinearLayout(this).apply {
                        orientation = LinearLayout.VERTICAL
                        setBackgroundResource(subBg)
                        setPadding(dp(10), dp(10), dp(10), dp(10))
                        layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                            .apply { if (c > 0) marginStart = dp(8) }
                    }
                    val code = displayCode(item)
                    if (kind == "INDEX") {
                        // index card: name, big price, change rate (+ amount) below
                        card.addView(TextView(this).apply {
                            text = (if (code.isEmpty()) item.companyName else item.companyName) + sessionTag(item)
                            textSize = 11f
                            setTypeface(typeface, Typeface.BOLD)
                            setTextColor(codeCol)
                            maxLines = 1
                            ellipsize = TextUtils.TruncateAt.END
                        })
                        card.addView(TextView(this).apply {
                            text = if (item.currentPrice > 0.0) formatItemPrice(item) else "--"
                            textSize = 16f
                            setTypeface(typeface, Typeface.BOLD)
                            setTextColor(if (item.currentPrice > 0.0) trendColor else titleCol)
                            maxLines = 1
                            ellipsize = TextUtils.TruncateAt.END
                            setPadding(0, dp(4), 0, 0)
                        })
                        card.addView(TextView(this).apply {
                            text = if (item.currentPrice > 0.0) formatIndexPctFirst(item) else ""
                            textSize = 11f
                            setTypeface(typeface, Typeface.BOLD)
                            setTextColor(trendColor)
                            maxLines = 1
                            ellipsize = TextUtils.TruncateAt.END
                            setPadding(0, dp(2), 0, 0)
                        })
                    } else {
                        val tvHeader = TextView(this).apply {
                            text = (if (code.isEmpty()) item.companyName else "${item.companyName} · $code") + sessionTag(item)
                            textSize = 11f
                            setTypeface(typeface, Typeface.BOLD)
                            setTextColor(codeCol)
                            maxLines = 1
                            ellipsize = TextUtils.TruncateAt.END
                        }
                        val valueRow = LinearLayout(this).apply {
                            orientation = LinearLayout.HORIZONTAL
                            gravity = Gravity.CENTER_VERTICAL
                            layoutParams = LinearLayout.LayoutParams(
                                LinearLayout.LayoutParams.MATCH_PARENT,
                                LinearLayout.LayoutParams.WRAP_CONTENT
                            ).apply { topMargin = dp(4) }
                        }
                        val tvPrice = TextView(this).apply {
                            text = if (item.currentPrice > 0.0) formatItemPrice(item) else "--"
                            textSize = 14f
                            setTypeface(typeface, Typeface.BOLD)
                            setTextColor(titleCol)
                            maxLines = 1
                        }
                        val tvDiff = TextView(this).apply {
                            text = if (item.currentPrice > 0.0) formatItemDiff(item) else ""
                            textSize = 11f
                            setTypeface(typeface, Typeface.BOLD)
                            setTextColor(trendColor)
                            maxLines = 1
                            ellipsize = TextUtils.TruncateAt.END
                            layoutParams = LinearLayout.LayoutParams(
                                LinearLayout.LayoutParams.WRAP_CONTENT,
                                LinearLayout.LayoutParams.WRAP_CONTENT
                            ).apply { marginStart = dp(6) }
                        }
                        valueRow.addView(tvPrice)
                        valueRow.addView(tvDiff)
                        card.addView(tvHeader)
                        card.addView(valueRow)

                    }
                    item.targetPrice?.let { tp ->
                        card.addView(TextView(this).apply {
                            text = "🎯 " + (if (item.kind == "INDEX") MarketRepository.formatIndexValue(item, tp, currentLang)
                            else formatStockPrice(tp, item.ticker))
                            textSize = 10.5f
                            setTypeface(typeface, Typeface.BOLD)
                            setTextColor(tc.accent)
                            maxLines = 1
                            setPadding(0, dp(3), 0, 0)
                        })
                    }
                    val pinnedId = item.id
                    card.setOnClickListener { showItemTargetDialog(pinnedId, kind, card) }
                    card.setOnLongClickListener {
                        showDiagnosticDialog(kind, pinnedId)
                        true
                    }
                    rowLayout.addView(card)
                    idx++
                } else if (cols == 2) {
                    rowLayout.addView(View(this).apply {
                        layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                            .apply { if (c > 0) marginStart = dp(8) }
                    })
                }
            }
            container.addView(rowLayout)
            rowIdx++
        }
    }

    /** home screen lists (watchlist / watch-indices) */
    private fun renderHomeList(container: LinearLayout, items: List<WatchlistItem>, kind: String) {
        container.removeAllViews()
        val tc = themeColors()
        val en = currentLang == "EN"
        val subBg = cardBackgroundRes()
        val textCol = tc.primaryText
        val subCol = tc.secondaryText
        val upGreen = Color.parseColor("#15803D")
        val downRose = Color.parseColor("#BE123C")

        if (items.isEmpty()) {
            container.addView(TextView(this).apply {
                text = if (kind == "INDEX") (if (en) "No watch-indices yet. Tap the edit button to add some." else "관심지수가 없어요. 설정 버튼을 눌러 추가하세요.")
                else (if (en) "No watchlist stocks yet. Tap the edit button to add some." else "관심종목이 없어요. 설정 버튼을 눌러 추가하세요.")
                textSize = 12f
                setTextColor(subCol)
            })
            return
        }
        items.forEach { item ->
            val wrapperCard = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setBackgroundResource(subBg)
                setPadding(22, 18, 22, 18)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = 14 }
            }
            val topRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            val leftInfo = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            val titleLine = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            titleLine.addView(TextView(this).apply {
                text = item.companyName
                textSize = 14f
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(textCol)
            })
            val code = displayCode(item)
            titleLine.addView(TextView(this).apply {
                text = (if (code.isEmpty()) "" else "  $code") + sessionTag(item)
                textSize = 11f
                setTextColor(subCol)
            })
            val tvTarget = TextView(this).apply {
                text = item.targetPrice?.let {
                    val v = if (item.kind == "INDEX") MarketRepository.formatIndexValue(item, it, currentLang) else plainNum(it)
                    if (en) "Target: $v" else "지정가: $v"
                } ?: (if (en) "Tap to set target" else "터치하여 지정가 설정")
                textSize = 11f
                setTextColor(subCol)
                setPadding(0, 6, 0, 0)
            }
            leftInfo.addView(titleLine)
            leftInfo.addView(tvTarget)

            val rightInfo = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.END
            }
            rightInfo.addView(TextView(this).apply {
                text = if (item.currentPrice > 0.0) formatItemPrice(item) else "--"
                textSize = 15f
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(if (item.changePercent >= 0) tc.up else tc.down)
            })
            val sign = if (item.changePercent >= 0) "+" else ""
            rightInfo.addView(TextView(this).apply {
                text = "$sign${String.format(Locale.US, "%.2f", item.changePercent)}%"
                textSize = 11f
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(if (item.changePercent >= 0) upGreen else downRose)
                setBackgroundResource(if (item.changePercent >= 0) R.drawable.bg_badge_mint else R.drawable.bg_badge_rose)
                setPadding(12, 3, 12, 3)
            })
            topRow.addView(leftInfo)
            topRow.addView(rightInfo)
            wrapperCard.addView(topRow)
            val itemId = item.id
            topRow.setOnClickListener { showItemTargetDialog(itemId, kind, wrapperCard) }
            topRow.setOnLongClickListener {
                showDiagnosticDialog(kind, itemId)
                true
            }
            container.addView(wrapperCard)
        }
    }

    private fun findRowIndexByRawY(rawY: Float): Int? {
        val rect = Rect()
        for (i in 0 until containerWatchlistEditor.childCount) {
            val child = containerWatchlistEditor.getChildAt(i)
            if (child.getGlobalVisibleRect(rect) && rawY >= rect.top && rawY <= rect.bottom) {
                return i.coerceIn(0, editorList.lastIndex)
            }
        }
        return null
    }

    private fun shiftItemLiveDuringDrag(targetIdx: Int) {
        val currentIdx = draggingIndex ?: return
        val list = editorList
        if (currentIdx == targetIdx || currentIdx !in list.indices || targetIdx !in list.indices) return
        val moved = list.removeAt(currentIdx)
        list.add(targetIdx, moved)
        draggingIndex = targetIdx
        hasMovedDuringDrag = true
        renderWatchlistEditor()
    }

    private fun finishDragAndConfirm() {
        val moved = hasMovedDuringDrag
        draggingIndex = null
        hasMovedDuringDrag = false
        scrollWatchlistConfig.requestDisallowInterceptTouchEvent(false)
        if (moved) {
            saveAllPreferences()
            refreshChartTargetSpinner()
            renderAllHomeCards()
        }
        renderWatchlistEditor()
    }

    private fun persistAndRefreshHome() {
        saveAllPreferences()
        renderAllHomeCards()
    }

    private fun makeFlagCheckBox(label: String, checked: Boolean, textCol: Int, onChange: (Boolean) -> Unit): CheckBox {
        val tc = themeColors()
        return CheckBox(this).apply {
            text = label
            textSize = 11f
            setTextColor(textCol)
            buttonTintList = ColorStateList.valueOf(tc.accent)
            minWidth = 0
            minHeight = 0
            setPadding(dp(2), dp(4), dp(8), dp(4))
            isChecked = checked
            setOnCheckedChangeListener { _, c -> onChange(c) }
        }
    }

    private fun renderWatchlistEditor() {
        containerWatchlistEditor.removeAllViews()
        val tc = themeColors()
        val en = currentLang == "EN"
        val list = editorList
        val isDark = currentTheme == "BLACK"
        val isWhite = currentTheme == "WHITE"
        val rankBg = if (isDark || isWhite) R.drawable.bg_rank_sharp else R.drawable.bg_rank_circle
        val textCol = if (isDark) Color.parseColor("#F8FAFC") else Color.parseColor("#1E293B")
        val subTextCol = if (isDark) Color.parseColor("#CBD5E1") else Color.parseColor("#64748B")
        val subBg = cardBackgroundRes()

        if (list.isEmpty()) {
            containerWatchlistEditor.addView(TextView(this).apply {
                text = if (editorKind == "INDEX") (if (en) "No watch-indices yet. Use \"Choose popular indices\" or search above." else "관심지수가 없어요. \"대표 지수 선택\"을 누르거나 위에서 검색하세요.")
                else (if (en) "No stocks yet. Search above to add one." else "관심종목이 없어요. 위에서 검색해서 추가하세요.")
                textSize = 12f
                setTextColor(subTextCol)
                setPadding(dp(4), dp(8), dp(4), dp(8))
            })
        }

        list.forEachIndexed { idx, item ->
            val isHighlighted = (draggingIndex == idx) || (isReorderMode && selectedReorderIndex == idx)
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(14, 12, 14, 12)
                setBackgroundResource(subBg)
                if (isHighlighted) alpha = 0.92f
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = 8 }
            }
            val tvOrderBadge = TextView(this).apply {
                text = if (isHighlighted) "↕" else "•"
                textSize = 12f
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(if (isHighlighted) Color.parseColor("#FDE047") else tc.accent)
                gravity = Gravity.CENTER
                setBackgroundResource(rankBg)
                layoutParams = LinearLayout.LayoutParams(44, 44)
            }
            val infoCol = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = 12 }
            }
            val tvCompany = TextView(this).apply {
                text = item.companyName
                textSize = 13f
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(textCol)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }
            val tvMeta = TextView(this).apply {
                val code = displayCode(item)
                val tgt = item.targetPrice?.let {
                    val v = if (item.kind == "INDEX") MarketRepository.formatIndexValue(item, it, currentLang) else plainNum(it)
                    if (en) " · Target $v" else " · 지정가 $v"
                } ?: ""
                text = code + tgt
                textSize = 11f
                setTextColor(subTextCol)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }
            infoCol.addView(tvCompany)
            infoCol.addView(tvMeta)

            if (isReorderMode) {
                val tvMoveHint = TextView(this).apply {
                    text = if (en) "Drag / Tap" else "누른채 이동"
                    textSize = 11f
                    setTypeface(typeface, Typeface.BOLD)
                    setTextColor(if (isHighlighted) Color.parseColor("#FDE047") else Color.parseColor("#FBBF24"))
                    setPadding(12, 6, 12, 6)
                }
                row.addView(tvOrderBadge)
                row.addView(infoCol)
                row.addView(tvMoveHint)
                row.setOnTouchListener { v, event ->
                    when (event.actionMasked) {
                        MotionEvent.ACTION_DOWN -> {
                            draggingIndex = idx
                            hasMovedDuringDrag = false
                            scrollWatchlistConfig.requestDisallowInterceptTouchEvent(true)
                            renderWatchlistEditor()
                            true
                        }
                        MotionEvent.ACTION_MOVE -> {
                            val targetIdx = findRowIndexByRawY(event.rawY)
                            if (targetIdx != null && targetIdx != draggingIndex) shiftItemLiveDuringDrag(targetIdx)
                            true
                        }
                        MotionEvent.ACTION_UP -> {
                            if (!hasMovedDuringDrag) {
                                val picked = selectedReorderIndex
                                val l = editorList
                                if (picked == null) {
                                    selectedReorderIndex = idx
                                } else if (picked != idx && picked in l.indices) {
                                    val movedItem = l.removeAt(picked)
                                    l.add(idx.coerceIn(0, l.size), movedItem)
                                    selectedReorderIndex = null
                                    saveAllPreferences()
                                    refreshChartTargetSpinner()
                                    renderAllHomeCards()
                                } else {
                                    selectedReorderIndex = null
                                }
                            } else {
                                selectedReorderIndex = null
                            }
                            finishDragAndConfirm()
                            v.performClick()
                            true
                        }
                        MotionEvent.ACTION_CANCEL -> {
                            finishDragAndConfirm()
                            true
                        }
                        else -> false
                    }
                }
            } else {
                val itemId = item.id
                fun change(f: (WatchlistItem) -> WatchlistItem) {
                    val l = editorList
                    val i = l.indexOfFirst { it.id == itemId }
                    if (i >= 0) {
                        l[i] = f(l[i])
                        persistAndRefreshHome()
                    }
                }
                val checks = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    setPadding(0, dp(2), 0, 0)
                }
                checks.addView(makeFlagCheckBox(if (en) "📺 Board" else "📺 전광판", item.showOnMarquee, textCol) { c ->
                    change { it.copy(showOnMarquee = c) }
                })
                checks.addView(makeFlagCheckBox(if (en) "🔔 Repeat" else "🔔 반복", item.alertEnabled, textCol) { c ->
                    change { it.copy(alertEnabled = c) }
                })
                checks.addView(makeFlagCheckBox(if (en) "🎯 Target" else "🎯 지정가", item.targetAlert, textCol) { c ->
                    change { it.copy(targetAlert = c, targetSide = 0) }
                })
                infoCol.addView(checks)

                val btnDel = ImageButton(this).apply {
                    layoutParams = LinearLayout.LayoutParams(68, 68).apply { marginStart = 6 }
                    if (currentTheme == "PINK") {
                        setBackgroundResource(R.drawable.btn_3d_rose)
                    } else {
                        setBackgroundResource(tc.btnSecondaryBg)
                        imageTintList = ColorStateList.valueOf(tc.down)
                    }
                    setImageResource(R.drawable.ic_action_delete)
                    scaleType = ImageView.ScaleType.FIT_CENTER
                    setPadding(14, 14, 14, 14)
                    setOnClickListener {
                        val targetItem = editorList.getOrNull(idx) ?: return@setOnClickListener
                        val isIdx = editorKind == "INDEX"
                        showThemedDialog(
                            title = if (en) (if (isIdx) "Delete watch-index" else "Delete Watchlist Item")
                            else (if (isIdx) "관심지수 삭제 확인" else "관심종목 삭제 확인"),
                            message = if (en) "Remove ${targetItem.companyName} (${targetItem.ticker}) from the list?"
                            else "'${targetItem.companyName} (${targetItem.ticker})' 항목을 삭제하시겠습니까?",
                            buttons = listOf(
                                DialogBtn(if (en) "Cancel" else "취소", false) { d, _ -> d.dismiss() },
                                DialogBtn(if (en) "Delete" else "삭제", true) { d, _ ->
                                    val l = editorList
                                    val pos = l.indexOfFirst { it.id == targetItem.id }
                                    if (pos in l.indices) {
                                        l.removeAt(pos)
                                        refreshChartTargetSpinner()
                                        saveAllPreferences()
                                        renderWatchlistEditor()
                                        renderAllHomeCards()
                                    }
                                    d.dismiss()
                                }
                            )
                        )
                    }
                }
                row.addView(tvOrderBadge)
                row.addView(infoCol)
                row.addView(btnDel)
            }
            containerWatchlistEditor.addView(row)
        }
    }

    private fun toggleAllFlag(which: String) {
        val list = editorList
        if (list.isEmpty()) return
        val allOn = when (which) {
            "BOARD" -> list.all { it.showOnMarquee }
            "REPEAT" -> list.all { it.alertEnabled }
            else -> list.all { it.targetAlert }
        }
        val newVal = !allOn
        for (i in list.indices) {
            list[i] = when (which) {
                "BOARD" -> list[i].copy(showOnMarquee = newVal)
                "REPEAT" -> list[i].copy(alertEnabled = newVal)
                else -> list[i].copy(targetAlert = newVal, targetSide = 0)
            }
        }
        persistAndRefreshHome()
        renderWatchlistEditor()
    }

    private fun updateConfigTabsUi() {
        val tc = themeColors()
        val en = currentLang == "EN"
        val onStock = editorKind == "STOCK"
        tabConfigStocks.setBackgroundResource(if (onStock) tc.btnPrimaryBg else tc.btnSecondaryBg)
        tabConfigStocks.setTextColor(if (onStock) tc.btnPrimaryText else tc.btnSecondaryText)
        tabConfigIndices.setBackgroundResource(if (!onStock) tc.btnPrimaryBg else tc.btnSecondaryBg)
        tabConfigIndices.setTextColor(if (!onStock) tc.btnPrimaryText else tc.btnSecondaryText)
        btnIndexPresets.visibility = if (onStock) View.GONE else View.VISIBLE
        findViewById<TextView>(R.id.tvWatchlistConfigTitle).text = when {
            onStock && en -> "Watchlist"
            onStock -> "관심종목 설정"
            en -> "Watch indices"
            else -> "관심지수 설정"
        }
        etNewTicker.hint = if (onStock) {
            if (en) "Search name or ticker (e.g. Apple, 005930)" else "이름·코드 검색 (예: 삼성전자, AAPL)"
        } else {
            if (en) "Search an index (e.g. Nikkei, ^N225)" else "지수 검색 (예: 니케이, ^N225)"
        }
    }

    private fun switchConfigTab(kind: String) {
        if (editorKind == kind) return
        editorKind = kind
        isReorderMode = false
        selectedReorderIndex = null
        draggingIndex = null
        hasMovedDuringDrag = false
        tvReorderGuide.visibility = View.GONE
        updateReorderButtonVisual()
        clearTickerInputs()
        updateConfigTabsUi()
        renderWatchlistEditor()
    }

    private fun addIndexPreset(preset: MarketRepository.IndexPresetRef) {
        if (indexList.any { it.ticker.equals(preset.ticker, true) }) return
        indexList.add(
            WatchlistItem(
                id = UUID.randomUUID().toString(),
                ticker = preset.ticker,
                companyName = if (currentLang == "EN") preset.nameEn else preset.nameKo,
                targetPrice = null,
                showOnMarquee = true,
                alertEnabled = true,
                kind = "INDEX"
            )
        )
    }

    private fun showIndexPresetSheet() {
        val en = currentLang == "EN"
        val tc = themeColors()
        val groups = listOf(
            "CRYPTO" to (if (en) "Crypto" else "암호화폐"),
            "KOREA" to (if (en) "Korea" else "한국"),
            "US" to (if (en) "US" else "미국"),
            "FUTURES" to (if (en) "US futures (trade almost 24h)" else "미국 선물 (거의 24시간 거래)")
        )
        showThemedSheet(
            title = if (en) "Popular indices" else "대표 지수 선택",
            build = { content, _ ->
                addSheetText(
                    content,
                    if (en) "Tap to add or remove. Search above for other indices." else "눌러서 추가/삭제합니다. 그 밖의 지수는 위 검색창에서 찾으세요.",
                    12f, false, tc.secondaryText
                )
                groups.forEach { (code, label) ->
                    addSheetText(content, label, 13.5f, true, tc.accent)
                    MarketRepository.indexPresets.filter { it.group == code }.forEach { pr ->
                        val tv = TextView(this).apply {
                            textSize = 13.5f
                            setTypeface(typeface, Typeface.BOLD)
                            setTextColor(tc.primaryText)
                            setBackgroundResource(tc.inputBg)
                            setPadding(dp(12), dp(10), dp(12), dp(10))
                            layoutParams = LinearLayout.LayoutParams(
                                LinearLayout.LayoutParams.MATCH_PARENT,
                                LinearLayout.LayoutParams.WRAP_CONTENT
                            ).apply { topMargin = dp(6) }
                            isClickable = true
                        }
                        fun refreshRow() {
                            val on = indexList.any { it.ticker.equals(pr.ticker, true) }
                            val name = if (en) pr.nameEn else pr.nameKo
                            val code2 = if (MarketRepository.isCryptoTicker(pr.ticker)) "" else "  ${pr.ticker}"
                            tv.text = (if (on) "✓  " else "○  ") + name + code2
                            tv.setTextColor(if (on) tc.accent else tc.primaryText)
                        }
                        refreshRow()
                        tv.setOnClickListener {
                            val pos = indexList.indexOfFirst { it.ticker.equals(pr.ticker, true) }
                            if (pos >= 0) {
                                indexList.removeAt(pos)
                            } else {
                                addIndexPreset(MarketRepository.IndexPresetRef(pr.ticker, pr.nameKo, pr.nameEn))
                            }
                            refreshRow()
                            refreshChartTargetSpinner()
                            saveAllPreferences()
                            renderWatchlistEditor()
                            renderAllHomeCards()
                            refreshMarket(speakOut = false, sendPush = false)
                        }
                        content.addView(tv)
                    }
                }
            },
            buttons = listOf(DialogBtn(if (en) "Close" else "닫기", false) { d, _ -> d.dismiss() }),
            maxHeightFrac = 0.7f
        )
    }

    private fun pushRealtimeTickToChart(snap: MarketSnapshot) {
        if (!::priceChartView.isInitialized) return
        val price = priceForChartKey(selectedChartTargetKey, snap)
        if (price <= 0.0) return
        val nowLabel = SimpleDateFormat("HH:mm:ss", Locale.KOREA).format(Date())
        if (selectedTimeframeKey == "realtime" && !chartCandleMode) {
            priceChartView.appendLivePoint(ChartPoint(value = price.toFloat(), axisLabel = nowLabel))
        } else {
            // the right end follows the live price in every timeframe (like an index chart)
            val cur = priceChartView.currentPoints()
            if (cur.isNotEmpty()) {
                priceChartView.replaceLive(
                    MarketRepository.applyLiveTick(cur, price.toFloat(), System.currentTimeMillis(), selectedTimeframeKey)
                )
            }
        }
    }

    private fun loadSelectedChart() {
        val tfOpt = getCurrentTimeframeOption()
        val tfLabel = if (currentLang == "EN") tfOpt.labelEn else tfOpt.labelKo
        val targetKey = selectedChartTargetKey
        val unit = chartUnitOfKey(targetKey)

        scope.launch {
            try {
                val series = withContext(Dispatchers.IO) { fetchChartSeriesBlocking(targetKey, tfOpt.key) }
                val title = chartTitleOf(targetKey, tfLabel)
                val finalSeries = if (series.size >= 2) {
                    series
                } else {
                    val snap = latestSnapshot ?: withContext(Dispatchers.IO) {
                        try { MarketRepository.fetchSnapshot(watchlist, indexList, customApiUrl, customApiKey) } catch (_: Exception) { null }
                    }?.also { latestSnapshot = it }
                    val nowLbl = SimpleDateFormat("HH:mm:ss", Locale.KOREA).format(Date())
                    val fallbackVal = if (snap == null) 0f else priceForChartKey(targetKey, snap).toFloat()
                    if (series.size == 1 && fallbackVal > 0f) {
                        series + ChartPoint(value = fallbackVal, axisLabel = nowLbl)
                    } else if (fallbackVal > 0f) {
                        listOf(
                            ChartPoint(value = fallbackVal, axisLabel = nowLbl),
                            ChartPoint(value = fallbackVal, axisLabel = nowLbl)
                        )
                    } else {
                        series
                    }
                }
                val tfPrefix = if (currentLang == "EN") "$tfLabel chart" else "$tfLabel 차트"
                priceChartView.candleMode = chartCandleMode
                priceChartView.updateSeries(finalSeries, title, unit, tfPrefix)
                if (finalSeries.isNotEmpty()) {
                    tvChartCurrentPrice.text = formatChartPrice(finalSeries.last().value.toDouble(), unit)
                    if (tvChartSelectedPrice.text.toString() == "-") {
                        tvChartSelectedPrice.text = "-"
                    }
                }
                if (tfOpt.key == "realtime") {
                    refreshMarket(speakOut = false, sendPush = false)
                }
            } catch (_: Exception) {
            }
        }
    }

    private fun getIntervalMillis(): Long {
        val h = etHours.text.toString().toLongOrNull() ?: 0L
        val m = etMinutes.text.toString().toLongOrNull() ?: 0L
        val s = etSeconds.text.toString().toLongOrNull() ?: 0L
        val totalSec = (h * 3600) + (m * 60) + s
        return (if (totalSec < 5) 5 else totalSec) * 1000L
    }

    /** copies only the market data of [fetched] into [current]; alert state and user settings of [current] are kept */
    private fun mergeMarketData(current: List<WatchlistItem>, fetched: List<WatchlistItem>): MutableList<WatchlistItem> {
        val byId = fetched.associateBy { it.id }
        return current.map { c ->
            val f = byId[c.id]
            if (f == null) c else c.copy(
                companyName = if (f.companyName.isNotBlank()) f.companyName else c.companyName,
                currentPrice = if (f.currentPrice > 0.0) f.currentPrice else c.currentPrice,
                changePercent = if (f.currentPrice > 0.0) f.changePercent else c.changePercent,
                changeAmount = if (f.currentPrice > 0.0) f.changeAmount else c.changeAmount,
                session = if (f.currentPrice > 0.0) f.session else c.session,
                diag = f.diag
            )
        }.toMutableList()
    }

    private fun persistListsQuick() {
        getAppPrefs().edit()
            .putString(MarketRepository.KEY_WATCHLIST, serializeWatchlistToJson())
            .putString(MarketRepository.KEY_INDEX_LIST, serializeIndexListToJson())
            .apply()
    }

    private fun speechOptions() = AlertEngine.SpeechOptions(
        lang = currentLang,
        indexFirst = readIndexFirst,
        marketChange = cbVoiceMarketChange.isChecked,
        prevAlertChange = cbVoicePrevAlertChange.isChecked,
        fearGreed = cbVoiceFearGreed.isChecked
    )

    private fun buildSpeechScript(snap: MarketSnapshot): String {
        val text = AlertEngine.buildRepeatSpeech(
            watchlist, indexList, snap.fearGreedValue, snap.fearGreedClass, speechOptions(), prevPrices
        )
        return text.ifBlank {
            if (currentLang == "EN") "No voice alert items selected." else "선택된 음성알림 항목이 없습니다."
        }
    }

    private fun refreshMarket(speakOut: Boolean, sendPush: Boolean) {
        scope.launch {
            try {
                val snap = withContext(Dispatchers.IO) {
                    MarketRepository.fetchSnapshot(watchlist, indexList, customApiUrl, customApiKey, latestSnapshot)
                }
                watchlist = mergeMarketData(watchlist, snap.stocks)
                indexList = mergeMarketData(indexList, snap.indices)
                latestSnapshot = snap.copy(stocks = watchlist, indices = indexList)

                // target alerts are independent from the repeat alert
                val eval = AlertEngine.evaluateTargets(watchlist, indexList, currentLang, readIndexFirst, isTargetAlertEnabled)
                val stateChanged = eval.stocks.indices.any { eval.stocks[it].targetTriggered != watchlist[it].targetTriggered } ||
                    eval.indices.indices.any { eval.indices[it].targetSide != indexList[it].targetSide }
                watchlist = eval.stocks.toMutableList()
                indexList = eval.indices.toMutableList()
                if (stateChanged) persistListsQuick()

                renderAllHomeCards()
                pushRealtimeTickToChart(snap)
                popupLiveUpdater?.invoke()

                if (eval.messages.isNotEmpty()) {
                    val msg = eval.messages.joinToString(" ")
                    if (cbPushNotification.isChecked) sendPushNotification(msg)
                    deliverAlert(msg, append = true)
                }
                if (speakOut && isAlertRunning) {
                    val script = buildSpeechScript(snap)
                    if (sendPush && cbPushNotification.isChecked) sendPushNotification(script)
                    deliverAlert(script, append = eval.messages.isNotEmpty())
                }
            } catch (_: Exception) {
            }
        }
    }

    private fun isHeadsetConnected(): Boolean {
        val audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val devices = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        return devices.any {
            it.type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
                it.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
                it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
                it.type == AudioDeviceInfo.TYPE_BLE_HEADSET
        }
    }

    private fun isVibrateOrSilentMode(): Boolean {
        val audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        return audioManager.ringerMode != AudioManager.RINGER_MODE_NORMAL
    }

    private fun triggerVibrationOnly() {
        val vibrator = getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            vibrator.vibrate(VibrationEffect.createOneShot(450L, VibrationEffect.DEFAULT_AMPLITUDE))
        } else {
            @Suppress("DEPRECATION")
            vibrator.vibrate(450L)
        }
    }

    private fun deliverAlert(text: String, append: Boolean = false) {
        if (!cbSpeakerOutput.isChecked && !isHeadsetConnected() && isVibrateOrSilentMode()) {
            triggerVibrationOnly()
            return
        }
        val audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val headsetConnected = isHeadsetConnected()
        @Suppress("DEPRECATION")
        if (headsetConnected || !cbSpeakerOutput.isChecked) {
            audioManager.isSpeakerphoneOn = false
        }
        audioManager.mode = AudioManager.MODE_NORMAL

        val audioAttrs = android.media.AudioAttributes.Builder()
            .setUsage(android.media.AudioAttributes.USAGE_MEDIA)
            .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()
        tts?.setAudioAttributes(audioAttrs)
        tts?.language = if (currentLang == "EN") Locale.US else Locale.KOREAN
        tts?.setSpeechRate(speechRate)
        val params = Bundle().apply {
            putInt(TextToSpeech.Engine.KEY_PARAM_STREAM, AudioManager.STREAM_MUSIC)
            putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, 1.0f)
        }
        tts?.speak(text, if (append) TextToSpeech.QUEUE_ADD else TextToSpeech.QUEUE_FLUSH, params, "SMART_MARKET_V10_9")
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel(
                channelId,
                "Smart Market Alerts",
                NotificationManager.IMPORTANCE_DEFAULT
            )
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.createNotificationChannel(ch)
        }
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1001)
            }
        }
    }

    private fun sendPushNotification(message: String) {
        if (!cbPushNotification.isChecked) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        val builder = NotificationCompat.Builder(this, channelId)
            .setSmallIcon(R.drawable.ic_action_volume)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)

        NotificationManagerCompat.from(this).notify(101, builder.build())
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            tts?.language = Locale.KOREAN
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        isScreenActive = false
        isAlertRunning = false
        handler.removeCallbacksAndMessages(null)
        scope.cancel()
        tts?.shutdown()
    }
}

/** ScrollView whose height never exceeds [maxHeightPx] (used inside popups). */
private class MaxHeightScrollView(context: android.content.Context, private val maxHeightPx: Int) :
    android.widget.ScrollView(context) {
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val limited = android.view.View.MeasureSpec.makeMeasureSpec(maxHeightPx, android.view.View.MeasureSpec.AT_MOST)
        super.onMeasure(widthMeasureSpec, limited)
    }
}
