package com.example.bitcoinvoicealert

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.speech.tts.TextToSpeech
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.text.NumberFormat
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

class VoiceAlertForegroundService : Service(), TextToSpeech.OnInitListener {

    private val handler = Handler(Looper.getMainLooper())
    private val serviceScope = CoroutineScope(Dispatchers.Main + SupervisorJob())

    private var tts: TextToSpeech? = null
    private var isTtsReady = false
    private var pendingSpeechText: String? = null
    private var wakeLock: PowerManager.WakeLock? = null

    private var isRunning = false
    private var repeatOn = false
    private var targetOn = false
    private var indexFirst = false
    private var intervalMillis = 60_000L
    private var currentLang = "KO"
    private var speechRate = 1.0f
    private var speakerOutput = true
    private var pushNotification = true
    private var voiceFearGreed = true
    private var customApiUrl = ""
    private var customApiKey = ""
    private var stocks: MutableList<WatchlistItem> = mutableListOf()
    private var indices: MutableList<WatchlistItem> = mutableListOf()
    private var voiceMarketChange = true
    private var voicePrevAlertChange = false
    private val prevPrices = mutableMapOf<String, Double>()
    private var lastSnapshot: MarketSnapshot? = null
    private var repeatBusy = false
    private var targetBusy = false

    /** periodic ("repeat") reading loop */
    private val repeatRunnable = object : Runnable {
        override fun run() {
            if (!isRunning || !repeatOn) return
            executeRepeatCycle()
            if (isRunning && repeatOn) {
                handler.postDelayed(this, intervalMillis)
            }
        }
    }

    /** target price watcher: independent from the repeat interval */
    private val targetRunnable = object : Runnable {
        override fun run() {
            if (!isRunning || !targetOn) return
            executeTargetCycle()
            if (isRunning && targetOn) {
                handler.postDelayed(this, TARGET_POLL_MS)
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        ensureChannels()
        acquireWakeLock()
        tts = TextToSpeech(this, this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action ?: ACTION_START
        if (action == ACTION_STOP) {
            isRunning = false
            pendingSpeechText = null
            handler.removeCallbacksAndMessages(null)
            tts?.stop()
            stopAlertService()
            return START_NOT_STICKY
        }

        applyConfigFromIntent(intent)
        val watchTargets = targetOn && AlertEngine.hasAnyTarget(stocks, indices)
        if (!repeatOn && !watchTargets) {
            stopAlertService()
            return START_NOT_STICKY
        }
        targetOn = watchTargets
        startAsForeground(foregroundText())
        renewWakeLock()

        isRunning = true
        handler.removeCallbacks(repeatRunnable)
        handler.removeCallbacks(targetRunnable)
        if (repeatOn) handler.post(repeatRunnable)
        if (targetOn) handler.post(targetRunnable)

        return START_STICKY
    }

    private fun foregroundText(): String {
        val en = currentLang == "EN"
        return when {
            repeatOn && targetOn -> if (en) "Background alerts running (repeat + target price)" else "백그라운드 알림 실행 중 (반복·지정가)"
            targetOn -> if (en) "Watching target prices" else "지정가 감시 중"
            else -> if (en) "Smart Market voice alert running in background" else "백그라운드 음성알림 실행 중"
        }
    }

    private fun applyConfigFromIntent(intent: Intent?) {
        intent ?: return
        repeatOn = intent.getBooleanExtra(EXTRA_REPEAT_ON, false)
        targetOn = intent.getBooleanExtra(EXTRA_TARGET_ON, false)
        indexFirst = intent.getBooleanExtra(EXTRA_INDEX_FIRST, false)
        intervalMillis = intent.getLongExtra(EXTRA_INTERVAL_MS, 60_000L).coerceAtLeast(5_000L)
        currentLang = intent.getStringExtra(EXTRA_LANG) ?: "KO"
        speechRate = intent.getFloatExtra(EXTRA_SPEECH_RATE, 1.0f).coerceIn(0.5f, 2.5f)
        speakerOutput = intent.getBooleanExtra(EXTRA_SPEAKER_OUTPUT, true)
        pushNotification = intent.getBooleanExtra(EXTRA_PUSH_NOTIFICATION, true)
        voiceFearGreed = intent.getBooleanExtra(EXTRA_VOICE_FNG, true)
        customApiUrl = intent.getStringExtra(EXTRA_CUSTOM_API_URL) ?: ""
        customApiKey = intent.getStringExtra(EXTRA_CUSTOM_API_KEY) ?: ""
        voiceMarketChange = intent.getBooleanExtra(EXTRA_VOICE_MARKET_CHANGE, true)
        voicePrevAlertChange = intent.getBooleanExtra(EXTRA_VOICE_PREV_ALERT_CHANGE, false)

        MarketRepository.initKisFromPrefs(getSharedPreferences(MarketRepository.PREFS_NAME, Context.MODE_PRIVATE))

        val stockJson = intent.getStringExtra(EXTRA_WATCHLIST_JSON)
        if (!stockJson.isNullOrBlank()) stocks = WatchlistJson.parse(stockJson)
        val indexJson = intent.getStringExtra(EXTRA_INDEX_JSON)
        if (!indexJson.isNullOrBlank()) indices = WatchlistJson.parse(indexJson)
    }

    private fun speechOptions() = AlertEngine.SpeechOptions(
        lang = currentLang,
        indexFirst = indexFirst,
        marketChange = voiceMarketChange,
        prevAlertChange = voicePrevAlertChange,
        fearGreed = voiceFearGreed
    )

    /** copies only the market data of [fetched] into [current] (alert state of [current] is kept) */
    private fun mergePrices(current: List<WatchlistItem>, fetched: List<WatchlistItem>): MutableList<WatchlistItem> {
        val byId = fetched.associateBy { it.id }
        return current.map { c ->
            val f = byId[c.id]
            if (f == null || f.currentPrice <= 0.0) c else c.copy(
                companyName = f.companyName.ifBlank { c.companyName },
                currentPrice = f.currentPrice,
                changePercent = f.changePercent,
                changeAmount = f.changeAmount,
                session = f.session,
                diag = f.diag
            )
        }.toMutableList()
    }

    private fun persistLists() {
        getSharedPreferences(MarketRepository.PREFS_NAME, Context.MODE_PRIVATE).edit()
            .putString(MarketRepository.KEY_WATCHLIST, WatchlistJson.toJson(stocks))
            .putString(MarketRepository.KEY_INDEX_LIST, WatchlistJson.toJson(indices))
            .apply()
    }

    private fun executeRepeatCycle() {
        if (!isRunning || repeatBusy) return
        repeatBusy = true
        serviceScope.launch {
            try {
                if (!isRunning) return@launch
                val snap = withContext(Dispatchers.IO) {
                    MarketRepository.fetchSnapshot(stocks, indices, customApiUrl, customApiKey, lastSnapshot)
                }
                lastSnapshot = snap
                stocks = mergePrices(stocks, snap.stocks)
                indices = mergePrices(indices, snap.indices)
                val text = AlertEngine.buildRepeatSpeech(
                    stocks, indices, snap.fearGreedValue, snap.fearGreedClass, speechOptions(), prevPrices
                )
                val message = text.ifBlank {
                    if (currentLang == "EN") "No voice alert items selected." else "선택된 음성알림 항목이 없습니다."
                }
                if (!isRunning) return@launch
                updateForegroundNotification(message)
                if (pushNotification) sendPushNotification(message)
                deliverSpeech(message)
            } catch (_: Exception) {
                val fallback = if (currentLang == "EN") "Market check failed in background." else "백그라운드 시세 조회 중 오류가 발생했습니다."
                deliverSpeech(fallback)
            } finally {
                repeatBusy = false
            }
        }
    }

    private fun executeTargetCycle() {
        if (!isRunning || targetBusy) return
        targetBusy = true
        serviceScope.launch {
            try {
                renewWakeLock()
                val subStocks = stocks.filter { it.targetPrice != null && it.targetAlert }
                val subIndices = indices.filter { it.targetPrice != null && it.targetAlert }
                if (subStocks.isEmpty() && subIndices.isEmpty()) return@launch
                val snap = withContext(Dispatchers.IO) {
                    MarketRepository.fetchSnapshot(
                        subStocks, subIndices, customApiUrl, customApiKey, lastSnapshot, includeFearGreed = false
                    )
                }
                if (!isRunning) return@launch
                stocks = mergePrices(stocks, snap.stocks)
                indices = mergePrices(indices, snap.indices)
                val eval = AlertEngine.evaluateTargets(stocks, indices, currentLang, indexFirst, true)
                val changed = eval.stocks.indices.any { eval.stocks[it].targetTriggered != stocks[it].targetTriggered } ||
                    eval.indices.indices.any { eval.indices[it].targetSide != indices[it].targetSide }
                stocks = eval.stocks.toMutableList()
                indices = eval.indices.toMutableList()
                if (changed) persistLists()
                if (eval.messages.isNotEmpty()) {
                    val message = eval.messages.joinToString(" ")
                    if (pushNotification) sendPushNotification(message)
                    deliverSpeech(message, append = true)
                }
            } catch (_: Exception) {
            } finally {
                targetBusy = false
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

    private fun deliverSpeech(text: String, append: Boolean = false) {
        if (!speakerOutput && !isHeadsetConnected() && isVibrateOrSilentMode()) {
            triggerVibrationOnly()
            return
        }
        if (!isTtsReady || tts == null) {
            pendingSpeechText = text
            if (tts == null) {
                tts = TextToSpeech(this, this)
            }
            return
        }
        speakNowInternal(text, append)
    }

    private fun speakNowInternal(text: String, append: Boolean = false) {
        val engine = tts ?: return
        val audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val headsetConnected = isHeadsetConnected()

        // Ensure speakerphone is explicitly disabled so audio never leaks to external speaker while earphones are connected
        @Suppress("DEPRECATION")
        if (headsetConnected || !speakerOutput) {
            audioManager.isSpeakerphoneOn = false
        }
        audioManager.mode = AudioManager.MODE_NORMAL

        engine.language = if (currentLang == "EN") Locale.US else Locale.KOREAN
        engine.setSpeechRate(speechRate)
        val audioAttrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()
        engine.setAudioAttributes(audioAttrs)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val focusReq = android.media.AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                .setAudioAttributes(audioAttrs)
                .build()
            audioManager.requestAudioFocus(focusReq)
        } else {
            @Suppress("DEPRECATION")
            audioManager.requestAudioFocus(null, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
        }

        val params = Bundle().apply {
            putInt(TextToSpeech.Engine.KEY_PARAM_STREAM, AudioManager.STREAM_MUSIC)
            putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, 1.0f)
        }
        engine.speak(text, if (append) TextToSpeech.QUEUE_ADD else TextToSpeech.QUEUE_FLUSH, params, "BG_VOICE_ALERT")
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            isTtsReady = true
            tts?.language = if (currentLang == "EN") Locale.US else Locale.KOREAN
            tts?.setSpeechRate(speechRate)
            pendingSpeechText?.let { queued ->
                pendingSpeechText = null
                speakNowInternal(queued)
            }
        }
    }

    private fun ensureChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val fgChannel = NotificationChannel(
                FG_CHANNEL_ID,
                "Background Voice Alert Service",
                NotificationManager.IMPORTANCE_LOW
            )
            val alertChannel = NotificationChannel(
                ALERT_CHANNEL_ID,
                "Smart Market Alerts",
                NotificationManager.IMPORTANCE_DEFAULT
            )
            nm.createNotificationChannel(fgChannel)
            nm.createNotificationChannel(alertChannel)
        }
    }

    private fun buildForegroundNotification(contentText: String): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingOpen = PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, FG_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_action_volume)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(contentText)
            .setStyle(NotificationCompat.BigTextStyle().bigText(contentText))
            .setContentIntent(pendingOpen)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    private fun startAsForeground(contentText: String) {
        val notification = buildForegroundNotification(contentText)
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(
                FG_NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK or ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                FG_NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
            )
        } else {
            startForeground(FG_NOTIFICATION_ID, notification)
        }
    }

    private fun updateForegroundNotification(contentText: String) {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(FG_NOTIFICATION_ID, buildForegroundNotification(contentText))
    }

    private fun sendPushNotification(message: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                this,
                android.Manifest.permission.POST_NOTIFICATIONS
            ) == android.content.pm.PackageManager.PERMISSION_GRANTED
            if (!granted) return
        }
        val builder = NotificationCompat.Builder(this, ALERT_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_action_volume)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)

        NotificationManagerCompat.from(this).notify(ALERT_NOTIFICATION_ID, builder.build())
    }

    private fun acquireWakeLock() {
        try {
            val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "SmartMarket:VoiceAlertWakeLock").apply {
                setReferenceCounted(false)
                acquire(6 * 60 * 60 * 1000L)
            }
        } catch (_: Exception) {
        }
    }

    private fun renewWakeLock() {
        try {
            if (wakeLock?.isHeld != true) acquireWakeLock() else wakeLock?.acquire(6 * 60 * 60 * 1000L)
        } catch (_: Exception) {
        }
    }

    private fun releaseWakeLock() {
        try {
            if (wakeLock?.isHeld == true) {
                wakeLock?.release()
            }
            wakeLock = null
        } catch (_: Exception) {
        }
    }

    private fun stopAlertService() {
        isRunning = false
        handler.removeCallbacksAndMessages(null)
        tts?.stop()
        tts?.shutdown()
        tts = null
        releaseWakeLock()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } else {
            @Suppress("DEPRECATION")
            stopForeground(true)
        }
        stopSelf()
    }

    override fun onDestroy() {
        isRunning = false
        handler.removeCallbacksAndMessages(null)
        serviceScope.cancel()
        tts?.stop()
        tts?.shutdown()
        tts = null
        releaseWakeLock()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val ACTION_START = "com.example.bitcoinvoicealert.action.START_VOICE_ALERT"
        const val ACTION_STOP = "com.example.bitcoinvoicealert.action.STOP_VOICE_ALERT"

        const val EXTRA_INTERVAL_MS = "extra_interval_ms"
        const val EXTRA_LANG = "extra_lang"
        const val EXTRA_SPEECH_RATE = "extra_speech_rate"
        const val EXTRA_SPEAKER_OUTPUT = "extra_speaker_output"
        const val EXTRA_PUSH_NOTIFICATION = "extra_push_notification"
        const val EXTRA_VOICE_FNG = "extra_voice_fng"
        const val EXTRA_CUSTOM_API_URL = "extra_custom_api_url"
        const val EXTRA_CUSTOM_API_KEY = "extra_custom_api_key"
        const val EXTRA_WATCHLIST_JSON = "extra_watchlist_json"
        const val EXTRA_INDEX_JSON = "extra_index_json"
        const val EXTRA_VOICE_MARKET_CHANGE = "extra_voice_market_change"
        const val EXTRA_VOICE_PREV_ALERT_CHANGE = "extra_voice_prev_alert_change"
        const val EXTRA_REPEAT_ON = "extra_repeat_on"
        const val EXTRA_TARGET_ON = "extra_target_on"
        const val EXTRA_INDEX_FIRST = "extra_index_first"

        private const val TARGET_POLL_MS = 10_000L

        private const val FG_CHANNEL_ID = "smart_market_fg_service_v1"
        private const val ALERT_CHANNEL_ID = "smart_market_alert_v8_6"
        private const val FG_NOTIFICATION_ID = 2001
        private const val ALERT_NOTIFICATION_ID = 101
    }
}
