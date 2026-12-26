package ai.openclaw.app

import ai.openclaw.app.i18n.nativeLocaleChanges
import ai.openclaw.app.i18n.nativeString
import ai.openclaw.app.ui.talk.talkState
import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.PowerManager
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Foreground service that keeps the Android node connection and voice capture visible to the OS. */
class NodeForegroundService : Service() {
  private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
  private var notificationJob: Job? = null
  private var voiceCaptureMode = VoiceCaptureMode.Off
  private var observedRuntime: NodeRuntime? = null
  private var wakeMicrophoneGranted = false
  private val talkWakeLock by lazy {
    getSystemService(PowerManager::class.java)
      .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "OpenClaw:TalkCall")
      .apply { setReferenceCounted(false) }
  }

  override fun onCreate() {
    super.onCreate()
    ensureChannel()
    val initial =
      buildNotification(
        title = nativeString("OpenClaw Node"),
        text = nativeString("Starting…"),
      )
    startForegroundWithTypes(notification = initial)
  }

  private fun observeRuntime(startId: Int) {
    val app = application as NodeApp
    notificationJob?.cancel()
    notificationJob =
      scope.launch {
        val runtime =
          try {
            withContext(Dispatchers.Default) {
              if (!app.nodeServiceStartAllowed) return@withContext null
              app.ensureBackgroundRuntime()
            }
          } catch (err: CancellationException) {
            throw err
          } catch (err: Throwable) {
            Log.e("OpenClawNodeService", "Failed to restore node runtime", err)
            stopSelfResult(startId)
            return@launch
          } ?: return@launch
        observedRuntime = runtime
        runtime.setReconnectWakeServiceRunning(true)
        if (app.nodeServiceStartAllowed) collectNotificationState(runtime)
      }
  }

  private suspend fun collectNotificationState(runtime: NodeRuntime) {
    // Keep the connection tuple atomic, then split connection and capture work so notification text
    // can update without restarting runtime-owned connection work.
    val notificationStates =
      combine(
        combine(
          runtime.gatewayConnectionDisplay,
          runtime.serverName,
          runtime.voiceCaptureMode,
          runtime.locationMode,
        ) { connection, server, mode, _ ->
          VoiceNotificationBase(
            connection = connection,
            server = server,
            mode = mode,
          )
        },
        combine(
          runtime.micEnabled,
          runtime.micIsListening,
          ::VoiceNotificationCapture,
        ),
      ) { base, capture ->
        base to capture
      }
    val relayCalls =
      combine(
        combine(
          runtime.talkMicrophoneMuted,
          runtime.talkModeSpeaking,
          runtime.talkAwaitingAgent,
          runtime.talkModeListening,
          runtime.talkConnecting,
          ::talkState,
        ),
        runtime.talkModeEnabled,
        runtime.talkStartedAtMs,
        runtime.talkCallToken,
      ) { state, enabled, startedAtMs, token -> TalkCall(token, state, startedAtMs.takeIf { enabled }) }
    val webRtcCalls =
      combine(runtime.webRtcTalkCall, runtime.talkMicrophoneMuted) { call, muted ->
        call?.let {
          TalkCall(it.token, talkState(muted, speaking = false, thinking = false, listening = it.connectedAtMs != null), it.connectedAtMs)
        }
      }
    refreshNotificationOnLocaleChanges(
      // Visibility changes retry foreground and microphone access that Android refused while backgrounded.
      states =
        combine(notificationStates, relayCalls, webRtcCalls, runtime.voiceWakeEnabled, runtime.isForeground) { state, relay, webRtc, _, _ ->
          state to (webRtc ?: relay.takeIf { state.first.mode == VoiceCaptureMode.TalkMode })
        },
      localeChanges = nativeLocaleChanges,
    ).collect { update ->
      ensureChannelForLocaleRevision(update.localeRevision)
      val (notificationState, talkCall) = update.state
      val (state, capture) = notificationState
      voiceCaptureMode = if (talkCall != null) VoiceCaptureMode.TalkMode else state.mode
      if (talkCall != null) {
        setTalkWakeLockHeld(startForegroundWithTypes(notification = buildTalkCallNotification(this, talkCall)))
        return@collect
      }
      setTalkWakeLockHeld(false)
      val title =
        when {
          state.connection.isConnected && state.mode == VoiceCaptureMode.TalkMode -> nativeString("OpenClaw Node · Talk")
          state.connection.isConnected -> nativeString("OpenClaw Node · Connected")
          else -> nativeString("OpenClaw Node")
        }
      val displayStatus = gatewayConnectionStatusForDisplay(state.connection.statusText)
      val text =
        (state.server?.let { nativeString("\$status · \$server", displayStatus, it) } ?: displayStatus) +
          voiceNotificationSuffix(
            mode = state.mode,
            manualMicEnabled = capture.micEnabled,
            manualMicListening = capture.micListening,
          )

      startForegroundWithTypes(
        notification = buildNotification(title = title, text = text),
      )
    }
  }

  private var channelLocaleRevision: Long? = null

  private fun ensureChannelForLocaleRevision(localeRevision: Long) {
    if (channelLocaleRevision == localeRevision) return
    ensureChannel()
    channelLocaleRevision = localeRevision
  }

  override fun onStartCommand(
    intent: Intent?,
    flags: Int,
    startId: Int,
  ): Int {
    val app = application as NodeApp
    when (intent?.action) {
      ACTION_STOP -> {
        notificationJob?.cancel()
        app.updateNodeServiceIntent(allowStart = false) { stopSelfResult(startId) }
        return START_NOT_STICKY
      }

      ACTION_SET_VOICE_CAPTURE_MODE -> {
        // A WebRTC call has no capture mode of its own. Dropping its microphone type for another
        // capture's Off could not be undone while the app is hidden.
        voiceCaptureMode =
          if (app.peekRuntime()?.webRtcTalkCall?.value != null) {
            VoiceCaptureMode.TalkMode
          } else {
            intent.getStringExtra(EXTRA_VOICE_CAPTURE_MODE).toVoiceCaptureMode()
          }
        startForegroundWithTypes(
          notification =
            buildNotification(
              title = nativeString("OpenClaw Node"),
              text =
                if (voiceCaptureMode == VoiceCaptureMode.TalkMode) {
                  nativeString("Talk mode active")
                } else {
                  nativeString("Connected")
                },
            ),
        )
      }

      ACTION_TALK_MUTE, ACTION_TALK_UNMUTE, ACTION_TALK_END -> {
        controlTalk(intent)
      }
    }
    if (!app.nodeServiceStartAllowed) {
      // A STOP can lose stopSelfResult to a newer queued start. Let the newest
      // start id close the service instead of leaving a disconnected FGS alive.
      stopSelfResult(startId)
      return START_NOT_STICKY
    }
    // START_STICKY recreates the service in a fresh process and calls this with a null intent.
    observeRuntime(startId)
    // Keep running; connection is managed by NodeRuntime (auto-reconnect + manual).
    return START_STICKY
  }

  private fun controlTalk(intent: Intent) {
    val runtime = (application as NodeApp).peekRuntime() ?: return
    // A tap can arrive after its call ended and another call or capture took the microphone.
    val token = intent.getLongExtra(EXTRA_TALK_CALL_TOKEN, 0L)
    when (intent.action) {
      ACTION_TALK_END -> runtime.endTalkCall(token)
      else -> runtime.setTalkCallMuted(token, muted = intent.action == ACTION_TALK_MUTE)
    }
  }

  /** Capture alone does not keep the CPU awake while a locked phone waits for the agent's reply. */
  @SuppressLint("WakelockTimeout")
  private fun setTalkWakeLockHeld(held: Boolean) {
    // A call has no maximum length; its end and onDestroy both release this.
    if (held && !talkWakeLock.isHeld) {
      talkWakeLock.acquire()
    } else if (!held && talkWakeLock.isHeld) {
      talkWakeLock.release()
    }
  }

  override fun onDestroy() {
    scope.cancel()
    // The runtime outlives this service, and its retries must not wake the phone without it.
    observedRuntime?.setReconnectWakeServiceRunning(false)
    setTalkWakeLockHeld(false)
    observedRuntime?.setVoiceWakeBackgroundListeningAllowed(false)
    observedRuntime = null
    super.onDestroy()
  }

  override fun onBind(intent: Intent?) = null

  private fun ensureChannel() {
    val mgr = getSystemService(NotificationManager::class.java)
    val channel =
      NotificationChannel(
        CHANNEL_ID,
        nativeString("Connection"),
        NotificationManager.IMPORTANCE_LOW,
      ).apply {
        description = nativeString("OpenClaw node connection status")
        setShowBadge(false)
      }
    mgr.createNotificationChannel(channel)
    ensureTalkCallChannel(this)
  }

  private fun buildNotification(
    title: String,
    text: String,
  ): Notification {
    val launchPending = mainActivityPendingIntent(this, requestCode = 1)
    val visibleText = text + backgroundLocationNotificationSuffix(isBackgroundLocationActive())

    val stopIntent = Intent(this, NodeForegroundService::class.java).setAction(ACTION_STOP)
    val stopPending =
      PendingIntent.getService(
        this,
        2,
        stopIntent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
      )

    return NotificationCompat
      .Builder(this, CHANNEL_ID)
      .setSmallIcon(R.drawable.ic_notification)
      .setContentTitle(title)
      .setContentText(visibleText)
      .setContentIntent(launchPending)
      .setOngoing(true)
      .setOnlyAlertOnce(true)
      .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
      .addAction(0, nativeString("Disconnect"), stopPending)
      .build()
  }

  /** Returns false when Android refuses foreground execution. The service keeps running and retries once the app is visible. */
  private fun startForegroundWithTypes(notification: Notification): Boolean {
    val wakeRequested =
      observedRuntime?.let {
        (application as NodeApp).nodeServiceStartAllowed &&
          it.voiceWakeEnabled.value && it.voiceWakeAvailable.value && hasPermission(Manifest.permission.RECORD_AUDIO) &&
          (it.isForeground.value || wakeMicrophoneGranted)
      } == true
    val baseTypes =
      foregroundServiceTypes(
        voiceMode = VoiceCaptureMode.Off,
        backgroundLocationActive = isBackgroundLocationActive(),
      )
    // Android 14+ rejects the microphone type outright without the runtime permission.
    val captureRequested = voiceCaptureMode != VoiceCaptureMode.Off && hasPermission(Manifest.permission.RECORD_AUDIO)
    val serviceTypes =
      if (wakeRequested || captureRequested) baseTypes or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE else baseTypes
    var microphoneGranted = serviceTypes != baseTypes
    if (microphoneGranted) {
      try {
        // Refresh while-in-use eligibility even if a sticky service was created in the background.
        if (wakeRequested && !wakeMicrophoneGranted) start(this)
        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, serviceTypes)
      } catch (err: RuntimeException) {
        // Neither a sticky background restart nor a late background start can acquire while-in-use
        // microphone access. The next foreground visit retries it.
        Log.w("OpenClawNodeService", "Microphone service type unavailable", err)
        microphoneGranted = false
      }
    }
    val promoted =
      microphoneGranted ||
        attemptForegroundStart { ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, baseTypes) }
    if (promoted) foregroundStartRefused = false else setTalkWakeLockHeld(false)
    wakeMicrophoneGranted = wakeRequested && microphoneGranted
    observedRuntime?.setVoiceWakeBackgroundListeningAllowed(wakeMicrophoneGranted)
    return promoted
  }

  private fun isBackgroundLocationActive(): Boolean {
    if (!SensitiveFeatureConfig.backgroundLocationEnabled) return false
    if ((application as NodeApp).prefs.locationMode.value != LocationMode.Always) return false
    val fineGranted = hasPermission(Manifest.permission.ACCESS_FINE_LOCATION)
    val coarseGranted = hasPermission(Manifest.permission.ACCESS_COARSE_LOCATION)
    val backgroundGranted = hasPermission(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
    return (fineGranted || coarseGranted) && backgroundGranted
  }

  companion object {
    private const val CHANNEL_ID = "connection"
    private const val NOTIFICATION_ID = 1

    private const val ACTION_STOP = "ai.openclaw.app.action.STOP"
    private const val ACTION_RESUME = "ai.openclaw.app.action.RESUME"
    private const val ACTION_SET_VOICE_CAPTURE_MODE = "ai.openclaw.app.action.SET_VOICE_CAPTURE_MODE"
    private const val EXTRA_VOICE_CAPTURE_MODE = "ai.openclaw.app.extra.VOICE_CAPTURE_MODE"
    internal const val ACTION_TALK_MUTE = "ai.openclaw.app.action.TALK_MUTE"
    internal const val ACTION_TALK_UNMUTE = "ai.openclaw.app.action.TALK_UNMUTE"
    internal const val ACTION_TALK_END = "ai.openclaw.app.action.TALK_END"

    @Volatile private var foregroundStartRefused = false

    /** ForegroundServiceStartNotAllowedException is an IllegalStateException; a refused service type is a SecurityException. */
    private inline fun attemptForegroundStart(start: () -> Unit): Boolean {
      val refusal =
        try {
          start()
          return true
        } catch (err: IllegalStateException) {
          err
        } catch (err: SecurityException) {
          err
        }
      Log.w("OpenClawNodeService", "Foreground service start refused", refusal)
      foregroundStartRefused = true
      return false
    }

    /** Starts the service again if Android refused it while the app was hidden. */
    internal fun retryRefusedStart(context: Context) {
      if (!foregroundStartRefused) return
      foregroundStartRefused = false
      start(context)
    }

    fun start(context: Context) {
      if (!(context.applicationContext as NodeApp).nodeServiceStartAllowed) return
      attemptForegroundStart { context.startForegroundService(Intent(context, NodeForegroundService::class.java)) }
    }

    fun stop(context: Context) {
      (context.applicationContext as NodeApp).updateNodeServiceIntent(allowStart = false) {
        context.stopService(Intent(context, NodeForegroundService::class.java))
      }
    }

    internal fun resume(
      context: Context,
      startNow: Boolean,
    ): () -> Boolean =
      (context.applicationContext as NodeApp).updateNodeServiceIntent(allowStart = true) {
        if (startNow) {
          attemptForegroundStart {
            context.startForegroundService(Intent(context, NodeForegroundService::class.java).setAction(ACTION_RESUME))
          }
        }
      }

    fun setVoiceCaptureMode(
      context: Context,
      mode: VoiceCaptureMode,
    ) {
      if (!(context.applicationContext as NodeApp).nodeServiceStartAllowed) return
      val intent =
        Intent(context, NodeForegroundService::class.java)
          .setAction(ACTION_SET_VOICE_CAPTURE_MODE)
          .putExtra(EXTRA_VOICE_CAPTURE_MODE, mode.name)
      // Android refuses background starts only while this service is not already foreground.
      // A call can now end there, and capture cleanup must still finish.
      attemptForegroundStart {
        if (mode == VoiceCaptureMode.TalkMode) {
          // Microphone foreground service type must be declared before Talk capture starts.
          ContextCompat.startForegroundService(context, intent)
        } else {
          context.startService(intent)
        }
      }
    }
  }
}

internal fun foregroundServiceTypes(
  voiceMode: VoiceCaptureMode,
  backgroundLocationActive: Boolean,
): Int {
  var types = ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
  if (voiceMode != VoiceCaptureMode.Off) types = types or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
  if (backgroundLocationActive) types = types or ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
  return types
}

internal fun backgroundLocationNotificationSuffix(active: Boolean): String =
  if (active) {
    nativeString(" · Location: Always")
  } else {
    ""
  }

internal fun voiceNotificationSuffix(
  mode: VoiceCaptureMode,
  manualMicEnabled: Boolean,
  manualMicListening: Boolean,
): String =
  when (mode) {
    VoiceCaptureMode.ManualMic -> {
      when {
        !manualMicEnabled -> ""
        manualMicListening -> nativeString(" · Mic: Listening")
        else -> nativeString(" · Mic: Pending")
      }
    }

    // A Talk call has its own notification.
    VoiceCaptureMode.TalkMode, VoiceCaptureMode.Off -> {
      ""
    }
  }

private fun String?.toVoiceCaptureMode(): VoiceCaptureMode =
  VoiceCaptureMode.entries.firstOrNull {
    it.name == this
  } ?: VoiceCaptureMode.Off

private data class VoiceNotificationBase(
  val connection: GatewayConnectionDisplay,
  val server: String?,
  val mode: VoiceCaptureMode,
)

private data class VoiceNotificationCapture(
  val micEnabled: Boolean,
  val micListening: Boolean,
)

/** Re-emits stable runtime state when app-owned notification copy changes locale. */
internal data class LocaleAwareNotificationState<T>(
  val state: T,
  val localeRevision: Long,
)

internal fun <T> refreshNotificationOnLocaleChanges(
  states: Flow<T>,
  localeChanges: Flow<Long>,
): Flow<LocaleAwareNotificationState<T>> =
  combine(states, localeChanges) { state, localeRevision ->
    LocaleAwareNotificationState(state = state, localeRevision = localeRevision)
  }
