package ai.openclaw.app.push

import ai.openclaw.app.ChatNotificationScope
import ai.openclaw.app.ConversationReplyNotifier
import ai.openclaw.app.MainActivity
import ai.openclaw.app.NodeApp
import ai.openclaw.app.R
import ai.openclaw.app.conversationAttentionChannelId
import ai.openclaw.app.conversationChannelId
import ai.openclaw.app.fullStableDigest
import ai.openclaw.app.hasPermission
import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.edit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.unifiedpush.android.connector.FailedReason
import org.unifiedpush.android.connector.PushService
import org.unifiedpush.android.connector.data.PushEndpoint
import org.unifiedpush.android.connector.data.PushMessage
import java.util.UUID

private const val pushAction = "ai.openclaw.app.action.OPEN_GATEWAY_PUSH"

@Serializable
internal class PushTap(
  val gateway: String,
  val path: String,
  val viewer: String?,
  val expires: Long,
)

/** MainActivity is exported. Only accept one-use, locally minted identifiers, including after process death. */
internal class PushTapStore(
  private val encrypted: () -> SharedPreferences,
) {
  private val key = "gateway.push.taps.v1"

  private fun read(): Map<String, PushTap> =
    encrypted()
      .getString(key, null)
      ?.let { Json.decodeFromString<Map<String, PushTap>>(it) }
      .orEmpty()
      .filterValues { it.expires > System.currentTimeMillis() }

  private fun write(taps: Map<String, PushTap>) {
    encrypted().edit { putString(key, Json.encodeToString(taps)) }
  }

  @Synchronized
  fun mint(
    gateway: String,
    path: String,
    viewer: String?,
  ): String {
    val token = UUID.randomUUID().toString()
    val tap = PushTap(gateway, path, viewer, System.currentTimeMillis() + 86_400_000L)
    write(read().toList().takeLast(63).toMap() + (token to tap))
    return token
  }

  @Synchronized
  fun take(intent: Intent?): PushTap? {
    if (intent?.action != pushAction) return null
    val token = intent.identifier?.takeIf { it.length == 36 } ?: return null
    val taps = read()
    return taps[token]?.also { write(taps - token) }
  }

  @Synchronized
  fun forget(id: String) = write(read().filterValues { it.gateway != id })
}

class GatewayPushService : PushService() {
  private val prefs get() = (application as NodeApp).prefs
  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

  override fun onNewEndpoint(
    endpoint: PushEndpoint,
    instance: String,
  ) {
    if (endpoint.temporary) return
    val keys = endpoint.pubKeySet
    if (keys == null) {
      prefs.gatewayPush.failed(instance)
    } else {
      prefs.gatewayPush.endpoint(instance, endpoint.url, keys.pubKey, keys.auth)
    }
  }

  override fun onRegistrationFailed(
    reason: FailedReason,
    instance: String,
  ) {
    prefs.gatewayPush.failed(instance)
  }

  override fun onTempUnavailable(instance: String) {
    prefs.gatewayPush.failed(instance)
  }

  override fun onUnregistered(instance: String) {
    prefs.gatewayPush.revoked(instance)
  }

  override fun onMessage(
    message: PushMessage,
    instance: String,
  ) {
    if (!message.decrypted) return
    scope.launch {
      runCatching {
        val payload = GatewayPushPayload.parse(message.content) ?: return@launch
        val registrar = prefs.gatewayPush
        val registration = registrar.registration(instance) ?: return@launch
        val policy = prefs.loadChatNotificationPreferences(ChatNotificationScope(instance, registration.viewer))
        if (!payload.allowed(policy)) return@launch
        val live = payload.route != null && registrar.liveReady(instance)
        if (registrar.registration(instance) != registration) return@launch
        post(instance, registration.viewer, payload, live)
      }
    }
  }

  @SuppressLint("MissingPermission")
  private fun post(
    id: String,
    viewer: String?,
    payload: GatewayPushPayload,
    live: Boolean,
  ) {
    if (Build.VERSION.SDK_INT >= 33 && !hasPermission(Manifest.permission.POST_NOTIFICATIONS)) return
    val manager = getSystemService(NotificationManager::class.java)
    if (!manager.areNotificationsEnabled()) return
    ConversationReplyNotifier(this).ensureChannels()
    val attention = payload.route is PushRoute.Question || payload.route is PushRoute.Approval
    val channel = if (attention) conversationAttentionChannelId else conversationChannelId
    if (manager.getNotificationChannel(channel)?.importance == NotificationManager.IMPORTANCE_NONE) return
    if (payload.route != null && !pushDedupe().claim(id, payload.tag, push = true, liveReady = live)) return
    val intent = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
    payload.path?.let { intent.setAction(pushAction).setIdentifier(prefs.pushTaps.mint(id, it, viewer)) }
    val open = PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE)
    val notice =
      NotificationCompat
        .Builder(this, channel)
        .setSmallIcon(R.drawable.ic_notification)
        .setContentTitle(payload.title)
        .setContentText(payload.body)
        .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
        .setAllowSystemGeneratedContextualActions(false)
        .setContentIntent(open)
        .setOnlyAlertOnce(!payload.renotify)
        .setAutoCancel(true)
        .setTimeoutAfter(if (attention) 300_000L else 86_400_000L)
        .build()
    manager.notify(pushPrefix(id) + fullStableDigest(payload.tag), 1, notice)
  }
}

private fun pushPrefix(id: String) = "openclaw.push." + fullStableDigest(id) + "."

internal fun Context.cancelPushNotices(id: String) {
  val manager = getSystemService(NotificationManager::class.java)
  val prefix = pushPrefix(id)
  manager.activeNotifications.filter { it.tag?.startsWith(prefix) == true }.forEach { manager.cancel(it.tag, it.id) }
}
