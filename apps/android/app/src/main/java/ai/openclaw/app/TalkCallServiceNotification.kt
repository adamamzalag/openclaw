package ai.openclaw.app

import ai.openclaw.app.i18n.nativeString
import ai.openclaw.app.ui.talk.TalkState
import ai.openclaw.app.voice.LiveCameraSession
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import java.util.concurrent.atomic.AtomicLong

/** Opens MainActivity on the running Talk call, even if the call was minimized to chat. */
internal const val ACTION_RETURN_TO_TALK = "ai.openclaw.app.action.RETURN_TO_TALK"

/** The call a notification control was built for. */
internal const val EXTRA_TALK_CALL_TOKEN = "ai.openclaw.app.extra.TALK_CALL_TOKEN"

private const val TALK_CALL_CHANNEL_ID = "talk_call"

// A PendingIntent can outlive this process but not a reboot, so the boot clock keeps a restarted process from reusing tokens.
private val talkCallTokens = AtomicLong(SystemClock.elapsedRealtimeNanos())

/** Identifies one Talk call on any transport. Never zero, and never reused. */
internal fun nextTalkCallToken(): Long = talkCallTokens.incrementAndGet()

/** A continuous Talk call as the shade shows it. [startedAtMs] is elapsed realtime, or null before the call starts. */
internal data class TalkCall(
  val token: Long,
  val state: TalkState,
  val startedAtMs: Long?,
)

/** A WebRTC Talk call. The call screen's WebView owns its media and closes once [session] stops. */
internal data class WebRtcTalkCall(
  val session: LiveCameraSession,
  val token: Long,
  val connectedAtMs: Long? = null,
)

internal fun ensureTalkCallChannel(context: Context) {
  // Default importance keeps the call on the lock screen; it stays silent because Talk owns the audio.
  val channel =
    NotificationChannel(TALK_CALL_CHANNEL_ID, nativeString("Talk"), NotificationManager.IMPORTANCE_DEFAULT).apply {
      setSound(null, null)
      enableVibration(false)
      setShowBadge(false)
      lockscreenVisibility = Notification.VISIBILITY_PUBLIC
    }
  context.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
}

internal fun buildTalkCallNotification(
  context: Context,
  call: TalkCall,
): Notification {
  val muted = call.state == TalkState.Muted
  val returnToTalk =
    PendingIntent.getActivity(
      context,
      3,
      Intent(context, MainActivity::class.java)
        .setAction(ACTION_RETURN_TO_TALK)
        .setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
      PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

  // The requested state travels in the action, so a repeated tap cannot toggle the microphone back.
  // Android ignores extras when it matches PendingIntents, so the data URI keeps each call's controls separate.
  fun control(action: String) =
    PendingIntent.getService(
      context,
      4,
      Intent(context, NodeForegroundService::class.java)
        .setAction(action)
        .setData(Uri.fromParts("openclaw-talk-call", call.token.toString(), null))
        .putExtra(EXTRA_TALK_CALL_TOKEN, call.token),
      PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

  return NotificationCompat
    .Builder(context, TALK_CALL_CHANNEL_ID)
    .setSmallIcon(R.drawable.ic_notification)
    .setContentTitle("${nativeString("Talk")} · ${call.state.label()}")
    .setContentText(nativeString("Return to Talk"))
    .setContentIntent(returnToTalk)
    .setCategory(NotificationCompat.CATEGORY_CALL)
    .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
    .setOngoing(true)
    .setOnlyAlertOnce(true)
    .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
    .addAction(
      0,
      if (muted) nativeString("Unmute") else nativeString("Mute"),
      control(if (muted) NodeForegroundService.ACTION_TALK_UNMUTE else NodeForegroundService.ACTION_TALK_MUTE),
    ).addAction(0, nativeString("End"), control(NodeForegroundService.ACTION_TALK_END))
    .apply {
      call.startedAtMs?.let { started ->
        setWhen(System.currentTimeMillis() - (SystemClock.elapsedRealtime() - started))
        setUsesChronometer(true)
      } ?: setShowWhen(false)
    }.build()
}
