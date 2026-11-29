package com.itimetable.lab.integration

import android.app.*
import android.content.*
import android.content.pm.ServiceInfo
import android.media.*
import android.os.*
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.itimetable.lab.LabApplication
import com.itimetable.lab.R
import com.itimetable.lab.data.AgendaEvent
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

data class AgendaAlarmState(
    val count: Int = 0,
    val ringing: Boolean = false,
    val vibrating: Boolean = false,
)

class AgendaAlarmService : Service() {
    private data class Active(val event: AgendaEvent, val start: Long, val expires: Long)

    private val active = linkedMapOf<String, Active>()
    private val handler = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var player: MediaPlayer? = null
    private var vibrating = false
    private var focusRequest: AudioFocusRequest? = null
    private var hasFocus = false
    private var focusAttempts = 0
    private val audio by lazy { getSystemService(AudioManager::class.java) }
    private val focusListener =
        AudioManager.OnAudioFocusChangeListener { change ->
            hasFocus = change == AudioManager.AUDIOFOCUS_GAIN
            if (
                hasFocus &&
                    !destroyed &&
                    active.values.any { it.event.details.alarmMode == "RING_VIBRATE" }
            ) {
                if (player == null) startSound()
                else
                    runCatching {
                        player?.start()
                        publishState()
                    }
            } else if (change < 0) {
                runCatching { player?.pause() }
                publishState()
            }
        }
    private val fallbackSent = mutableSetOf<String>()
    private var loading = 0
    private var destroyed = false
    private var validRevisions: Set<String>? = null
    private var wake: PowerManager.WakeLock? = null
    private val attributes =
        AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
    private val vibrator
        get(): Vibrator {
            val legacy = getSystemService(Vibrator::class.java)
            if (Build.VERSION.SDK_INT >= 31) {
                val manager = getSystemService(VibratorManager::class.java)
                val default = manager.defaultVibrator
                if (default.hasVibrator()) return default
                manager.vibratorIds.firstOrNull()?.let {
                    return manager.getVibrator(it)
                }
            }
            return legacy
        }

    companion object {
        @Volatile private var running = false
        private val mutableState = MutableStateFlow(AgendaAlarmState())
        val state = mutableState.asStateFlow()

        fun reconcile(
            context: Context,
            events: List<AgendaEvent>,
            completions: List<com.itimetable.lab.data.AgendaCompletionRecord> = emptyList(),
        ) {
            if (running)
                runCatching {
                    context.startService(
                        Intent(context, AgendaAlarmService::class.java)
                            .setAction("RECONCILE")
                            .putExtra(
                                "completed",
                                completions
                                    .map { "${it.eventId}/${it.occurrenceDate}" }
                                    .toTypedArray(),
                            )
                            .putExtra(
                                "valid",
                                events
                                    .filter {
                                        it.details.alarmEnabled && it.details.alarmMode != "SILENT"
                                    }
                                    .map { "${it.id}/${it.revision}" }
                                    .toTypedArray(),
                            )
                    )
                }
        }
    }

    override fun onCreate() {
        super.onCreate()
        running = true
        AgendaNotifications.channels(this)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent == null || intent.action == "STOP") {
            stopSelf()
            return START_NOT_STICKY
        }
        if (intent.action == "RECONCILE") {
            val valid = intent.getStringArrayExtra("valid").orEmpty().toSet()
            validRevisions = valid
            val completed = intent.getStringArrayExtra("completed").orEmpty().toSet()
            active.entries.removeAll {
                it.value.event.id > 0 &&
                    ("${it.value.event.id}/${it.value.event.revision}" !in valid ||
                        "${it.value.event.id}/${java.time.Instant.ofEpochMilli(it.value.start).atZone(java.time.ZoneId.systemDefault()).toLocalDate()}" in
                            completed)
            }
            refresh()
            return START_NOT_STICKY
        }
        foreground("日程提醒", "正在准备提醒…")
        if (intent.action == "TEST") {
            focusAttempts = 0
            runCatching { vibrator.cancel() }
            vibrating = false
            player?.release()
            player = null
            abandonFocus()
            val event =
                AgendaEvent(
                    id = -1,
                    details =
                        com.itimetable.lab.domain.AgendaDraft(
                            title = "提醒测试",
                            startTime =
                                java.time.LocalTime.now().withSecond(0).withNano(0).toString(),
                            alarmMode = "RING_VIBRATE",
                            alarmEnabled = true,
                        ),
                )
            active["test"] =
                Active(event, System.currentTimeMillis(), SystemClock.elapsedRealtime() + 10000)
            refresh()
            return START_NOT_STICKY
        }
        if (intent.action == "COURSE") {
            val id = intent.getIntExtra("notificationId", 1)
            val event =
                AgendaEvent(
                    id = -2L - id.toLong().and(0x7fffffffL),
                    details =
                        com.itimetable.lab.domain.AgendaDraft(
                            title = intent.getStringExtra("title") ?: "课程提醒",
                            location = intent.getStringExtra("body").orEmpty(),
                            startTime =
                                java.time.LocalTime.now().withSecond(0).withNano(0).toString(),
                            alarmEnabled = true,
                            alarmMode =
                                if (intent.getIntExtra("silenceMode", 0) == 2) "VIBRATE"
                                else "RING_VIBRATE",
                        ),
                )
            active["course/$id"] =
                Active(event, System.currentTimeMillis(), SystemClock.elapsedRealtime() + 15000)
            refresh()
            return START_NOT_STICKY
        }
        val eventId = intent.getLongExtra("eventId", -1)
        val revision = intent.getLongExtra("revision", -1)
        val start = intent.getLongExtra("start", 0)
        loading++
        scope.launch {
            try {
                val event =
                    withContext(Dispatchers.IO) {
                        (application as LabApplication).repository.dao.agendaEvent(eventId)
                    }
                val completed =
                    withContext(Dispatchers.IO) {
                        (application as LabApplication)
                            .repository
                            .dao
                            .agendaCompletion(
                                eventId,
                                java.time.Instant.ofEpochMilli(start)
                                    .atZone(java.time.ZoneId.systemDefault())
                                    .toLocalDate()
                                    .toString(),
                            ) != null
                    }
                if (
                    event != null &&
                        !completed &&
                        event.revision == revision &&
                        event.details.alarmEnabled &&
                        event.details.alarmMode != "SILENT" &&
                        (validRevisions == null || "$eventId/$revision" in validRevisions!!) &&
                        AgendaNotifications.allowed(this@AgendaAlarmService)
                ) {
                    val key = "$eventId/$start"
                    if (key !in active)
                        active[key] = Active(event, start, SystemClock.elapsedRealtime() + 120000)
                }
            } finally {
                loading--
                refresh()
            }
        }
        return START_NOT_STICKY
    }

    private fun foreground(
        title: String,
        body: String,
        item: Active? = active.values.lastOrNull(),
    ) {
        val stop =
            PendingIntent.getService(
                this,
                0,
                Intent(this, AgendaAlarmService::class.java).setAction("STOP"),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        val notification =
            NotificationCompat.Builder(this, "agenda_active")
                .setSmallIcon(R.drawable.ic_twotone_event_note_24)
                .setContentTitle(title)
                .setContentText(body)
                .setStyle(NotificationCompat.BigTextStyle().bigText(body))
                .setCategory(NotificationCompat.CATEGORY_ALARM)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setOngoing(true)
                .setSilent(true)
                .setOnlyAlertOnce(true)
                .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
                .addAction(0, "停止提醒", stop)
                .apply {
                    item?.let {
                        setContentIntent(
                            AgendaNotifications.open(this@AgendaAlarmService, it.event, it.start)
                        )
                    }
                }
                .build()
        val playsAudio = active.values.any { it.event.details.alarmMode == "RING_VIBRATE" }
        ServiceCompat.startForeground(
            this,
            AgendaNotifications.ACTIVE_ID,
            notification,
            if (Build.VERSION.SDK_INT >= 34)
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE or
                    (if (playsAudio) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK else 0)
            else 0,
        )
    }

    private fun refresh() {
        if (destroyed) return
        handler.removeCallbacksAndMessages(null)
        active.entries.removeAll { it.value.expires <= SystemClock.elapsedRealtime() }
        if (active.isEmpty()) {
            if (loading == 0) stopSelf()
            return
        }
        val ring = active.values.any { it.event.details.alarmMode == "RING_VIBRATE" }
        foreground(
            if (active.size == 1) active.values.first().event.details.title
            else "${active.size} 项日程提醒",
            active.values.joinToString("\n") {
                "${if (it.event.details.allDay) "全天" else it.event.details.startTime}  ${it.event.details.title}  ${it.event.details.location}"
            },
        )
        if (wake == null)
            wake =
                getSystemService(PowerManager::class.java)
                    .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "iTimeTable:agenda-alarm")
                    .apply { setReferenceCounted(false) }
        wake?.acquire(125000)
        val strength = ReminderFeedback.strength(this)
        if (strength == 0 && vibrating) {
            vibrator.cancel()
            vibrating = false
        }
        if (!vibrating && strength > 0) {
            val pattern = ReminderFeedback.timings(strength)
            runCatching {
                    val output = vibrator
                    if (!output.hasVibrator()) error("设备未提供可用震动器")
                    if (Build.VERSION.SDK_INT >= 26) {
                        val effect =
                            if (output.hasAmplitudeControl())
                                VibrationEffect.createWaveform(
                                    pattern,
                                    ReminderFeedback.amplitudes(strength),
                                    0,
                                )
                            else VibrationEffect.createWaveform(pattern, 0)
                        if (Build.VERSION.SDK_INT >= 33)
                            output.vibrate(
                                effect,
                                VibrationAttributes.Builder()
                                    .setUsage(VibrationAttributes.USAGE_ALARM)
                                    .build(),
                            )
                        else output.vibrate(effect, attributes)
                    } else @Suppress("DEPRECATION") output.vibrate(pattern, 0, attributes)
                }
                .onSuccess {
                    vibrating = true
                    AlarmDiagnostics.record(this, "已请求闹钟震动")
                }
                .onFailure {
                    AlarmDiagnostics.record(this, "震动输出失败，已请求系统通知震动：" + it.javaClass.simpleName)
                    systemFallback(true)
                }
        }
        if (ring && player == null) startSound()
        if (!ring) {
            player?.release()
            player = null
            abandonFocus()
        }
        publishState()
        handler.postDelayed(
            { refresh() },
            (active.values.minOf { it.expires } - SystemClock.elapsedRealtime()).coerceAtLeast(1),
        )
    }

    private fun systemFallback(vibrationOnly: Boolean = false) {
        active.values.forEach { item ->
            val key = "${item.event.id}/${item.start}/$vibrationOnly"
            if (item.event.id > 0 && fallbackSent.add(key))
                AgendaNotifications.notifyEvent(
                    this,
                    if (vibrationOnly)
                        item.event.copy(details = item.event.details.copy(alarmMode = "VIBRATE"))
                    else item.event,
                    item.start,
                )
        }
    }

    private fun publishState() {
        mutableState.value =
            AgendaAlarmState(
                active.size,
                runCatching { player?.isPlaying == true }.getOrDefault(false),
                vibrating,
            )
    }

    private fun abandonFocus() {
        if (Build.VERSION.SDK_INT >= 26) focusRequest?.let { audio.abandonAudioFocusRequest(it) }
        else @Suppress("DEPRECATION") audio.abandonAudioFocus(focusListener)
        hasFocus = false
        focusRequest = null
    }

    private fun startSound(fallback: Boolean = false) {
        if (!hasFocus) {
            val result =
                if (Build.VERSION.SDK_INT >= 26) {
                    val request =
                        focusRequest
                            ?: AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                                .setAudioAttributes(attributes)
                                .setOnAudioFocusChangeListener(focusListener, handler)
                                .setAcceptsDelayedFocusGain(true)
                                .build()
                                .also { focusRequest = it }
                    audio.requestAudioFocus(request)
                } else
                    @Suppress("DEPRECATION")
                    audio.requestAudioFocus(
                        focusListener,
                        AudioManager.STREAM_ALARM,
                        AudioManager.AUDIOFOCUS_GAIN_TRANSIENT,
                    )
            hasFocus = result == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
            if (!hasFocus) {
                AlarmDiagnostics.record(this, "系统暂未授予音频焦点，等待前台播放状态就绪")
                // Foreground service eligibility reaches the audio service asynchronously.
                if (result == AudioManager.AUDIOFOCUS_REQUEST_FAILED && focusAttempts < 3) {
                    val delay = longArrayOf(150, 350, 700)[focusAttempts++]
                    handler.postDelayed(
                        {
                            if (
                                !destroyed &&
                                    player == null &&
                                    active.values.any {
                                        it.event.details.alarmMode == "RING_VIBRATE"
                                    }
                            )
                                startSound(fallback)
                        },
                        delay,
                    )
                } else if (result == AudioManager.AUDIOFOCUS_REQUEST_FAILED) systemFallback()
                return
            }
            focusAttempts = 0
        }
        if (audio.getStreamVolume(AudioManager.STREAM_ALARM) == 0)
            AlarmDiagnostics.record(this, "闹钟音量为 0，请在系统中提高闹钟音量")
        val sound = MediaPlayer()
        player = sound
        runCatching {
                sound.setAudioAttributes(attributes)
                if (fallback)
                    resources.openRawResourceFd(R.raw.ios_tritone).use {
                        sound.setDataSource(it.fileDescriptor, it.startOffset, it.length)
                    }
                else sound.setDataSource(this, ReminderFeedback.tone(this))
                sound.isLooping = true
                sound.setOnPreparedListener { media ->
                    if (player === media) {
                        runCatching {
                                if (hasFocus) media.start()
                                publishState()
                            }
                            .onSuccess {
                                AlarmDiagnostics.record(
                                    this,
                                    if (!hasFocus) "已准备音频，等待系统音频焦点"
                                    else if (audio.getStreamVolume(AudioManager.STREAM_ALARM) == 0)
                                        "音频已启动，但闹钟音量为 0"
                                    else "闹钟音频已启动，震动请求：$vibrating",
                                )
                            }
                            .onFailure {
                                media.release()
                                player = null
                                AlarmDiagnostics.record(this, "铃声启动失败，尝试内置提示音")
                                if (!fallback) startSound(true) else systemFallback()
                            }
                    }
                }
                sound.setOnErrorListener { media, _, _ ->
                    if (player === media) {
                        player = null
                        media.release()
                        if (!fallback && active.isNotEmpty()) startSound(true)
                        else {
                            systemFallback()
                            AlarmDiagnostics.record(this, "音频引擎失败，已回退系统提醒")
                        }
                        publishState()
                    }
                    true
                }
                sound.prepareAsync()
            }
            .onFailure {
                sound.release()
                if (player === sound) player = null
                if (!fallback) startSound(true)
                else {
                    systemFallback()
                    AlarmDiagnostics.record(this, "提示音加载失败，已回退系统提醒")
                }
            }
    }

    override fun onDestroy() {
        destroyed = true
        active.clear()
        running = false
        mutableState.value = AgendaAlarmState()
        scope.cancel()
        handler.removeCallbacksAndMessages(null)
        player?.release()
        player = null
        runCatching { vibrator.cancel() }
        abandonFocus()
        wake?.let { if (it.isHeld) it.release() }
        if (Build.VERSION.SDK_INT >= 24) stopForeground(STOP_FOREGROUND_REMOVE)
        else @Suppress("DEPRECATION") stopForeground(true)
        super.onDestroy()
    }
}
