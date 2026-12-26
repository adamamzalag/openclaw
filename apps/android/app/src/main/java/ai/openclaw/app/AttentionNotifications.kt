package ai.openclaw.app

import ai.openclaw.app.chat.ChatComposerOwner
import ai.openclaw.app.chat.ChatQuestionPrompt
import ai.openclaw.app.chat.ChatQuestionStatus
import ai.openclaw.app.chat.resolveChatComposerRoutingOwner
import ai.openclaw.app.i18n.nativeString
import ai.openclaw.app.push.pushDedupe
import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.core.app.NotificationCompat
import androidx.core.net.toUri
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import java.util.UUID

private const val attentionTag = "openclaw.chat.attention."
private const val attentionId = 2
private const val openAttention = "ai.openclaw.app.action.OPEN_ATTENTION"
private const val consumeAttention = "ai.openclaw.app.action.CONSUME_ATTENTION"
private const val dismissAttention = "ai.openclaw.app.action.DISMISS_ATTENTION"

internal data class AttentionRequest(
  val kind: GatewayApprovalKind?,
  val id: String,
  val created: Long,
)

internal data class AttentionTarget(
  val request: AttentionRequest,
  val gateway: String,
  val viewer: String,
  val expires: Long,
  val owner: ChatComposerOwner?,
) {
  val tag: String
    get() = attentionTag + fullStableDigest(gateway, viewer, request.kind?.wireValue ?: "question", request.id, request.created.toString())
}

internal fun attentionTargets(
  connection: NotificationConnection,
  approvals: List<GatewayExecApprovalSummary>,
  questions: List<ChatQuestionPrompt>,
  defaultAgent: String?,
  mainKey: String,
): Map<AttentionRequest, AttentionTarget> {
  val gateway = connection.lease.endpointStableId
  val now = System.currentTimeMillis()
  val targets = mutableMapOf<AttentionRequest, AttentionTarget>()

  fun add(
    request: AttentionRequest,
    expires: Long,
    key: String?,
    agent: String?,
  ) {
    if (expires <= now || request.created < 0 || request.created >= expires || request.id.isBlank() || request.id.length > 2048) return
    val owner =
      if (key == null) {
        if (request.kind == null) return
        null
      } else {
        if (key.isBlank() || key.length > 2048 || key != key.trim()) return
        val resolved = resolveChatComposerRoutingOwner(gateway, defaultAgent, if (key == "main") mainKey else key, mainKey) ?: return
        if (agent != null && agent != resolved.agentId) return
        resolved
      }
    targets[request] = AttentionTarget(request, gateway, connection.viewer, expires, owner)
  }
  for (row in approvals) {
    if (row.allowedDecisions.isEmpty() || row.conflictingSession) continue
    add(AttentionRequest(row.kind, row.id, row.createdAtMs ?: continue), row.expiresAtMs ?: continue, row.sessionKey, row.agentId)
  }
  for (prompt in questions) {
    val record = prompt.record
    if (record.status != "pending" || prompt.status(now) !in setOf(ChatQuestionStatus.Pending, ChatQuestionStatus.Submitting)) continue
    add(AttentionRequest(null, record.id, record.createdAtMs), record.expiresAtMs, record.sessionKey, record.agentId)
  }
  return targets
}

/** Only live request edges create candidates. Snapshots can hydrate or withdraw them, never replay them. */
internal class AttentionNotifications(
  private val context: Context,
  private val scope: CoroutineScope,
  private val connection: () -> NotificationConnection?,
  private val foreground: () -> Boolean,
  private val pending: (NotificationConnection) -> Map<AttentionRequest, AttentionTarget>,
  private val allowed: suspend (NotificationConnection, AttentionTarget) -> Boolean,
  private val snapshotReady: (GatewayApprovalKind?) -> Boolean = { true },
  private val ready: (AttentionRequest) -> Boolean,
) {
  private val manager get() = context.getSystemService(NotificationManager::class.java)
  private val candidates = linkedMapOf<AttentionRequest, Long>()
  private val seen = linkedMapOf<Pair<Pair<String, String>, AttentionRequest>, Long>()
  private val checking = mutableMapOf<AttentionRequest, AttentionTarget>()
  private val posted = mutableMapOf<String, AttentionTarget>()
  private val launches = linkedMapOf<String, AttentionTarget>()

  fun sweep() {
    manager.activeNotifications
      .filter { it.id == attentionId && it.tag?.startsWith(attentionTag) == true }
      .forEach { manager.cancel(it.tag, it.id) }
  }

  @Synchronized
  fun requested(
    request: AttentionRequest,
    expires: Long,
  ) {
    val source = connection() ?: return
    val now = System.currentTimeMillis()
    if (expires <= now) return
    val key = (source.lease.endpointStableId to source.viewer) to request
    if (seen.putIfAbsent(key, expires) != null) return
    if (!foreground()) candidates[request] = minOf(now + 15_000, expires)
    reconcile()
  }

  @Synchronized
  fun resolved(
    kind: GatewayApprovalKind?,
    id: String,
  ) {
    candidates.keys.removeAll { it.kind == kind && it.id == id }
    remove { it.request.kind == kind && it.request.id == id }
  }

  @Synchronized
  fun reconcile() {
    val source = connection() ?: return
    val now = System.currentTimeMillis()
    val loaded = (GatewayApprovalKind.entries + null).filter(snapshotReady)
    val rows = pending(source)
    remove { it.request.kind in loaded && rows[it.request] != it }
    seen.entries.removeAll { it.value <= now }
    candidates.entries.removeAll { it.value <= now || foreground() }
    for ((request, target) in rows) {
      seen[(target.gateway to target.viewer) to request] = target.expires
      if (candidates.remove(request) == null || !ready(request)) continue
      checking[request] = target
      scope.launch {
        val permitted = runCatching { allowed(source, target) }.getOrDefault(false)
        val current = permitted && source.isCurrent()
        synchronized(this@AttentionNotifications) {
          if (checking[request] !== target) return@synchronized
          checking.remove(request)
          if (current && source === connection() && !foreground() && pending(source)[request] == target && ready(request)) {
            runCatching { post(target) }
          }
        }
      }
    }
    while (seen.size > 512) seen.remove(seen.keys.first())
    while (candidates.size > 128) candidates.remove(candidates.keys.first())
  }

  @Synchronized
  fun discardCandidates() {
    candidates.clear()
    checking.clear()
  }

  /** [isCurrent] runs under this object's monitor, so it must not take another lock. */
  @Synchronized
  fun opened(
    owner: ChatComposerOwner?,
    isCurrent: () -> Boolean = { true },
  ) {
    if (!foreground() || !isCurrent()) return
    remove { if (owner == null) it.request.kind != null else it.owner == owner }
  }

  @Synchronized
  fun retire() {
    discardCandidates()
    remove { true }
    launches.clear()
    seen.clear()
  }

  private fun remove(matches: (AttentionTarget) -> Boolean) {
    checking.values.removeAll(matches)
    posted.entries.removeAll { (_, target) ->
      if (!matches(target)) return@removeAll false
      manager.cancel(target.tag, attentionId)
      true
    }
  }

  @Synchronized
  fun consume(intent: Intent): String? {
    if (intent.action != openAttention && intent.action != dismissAttention) return null
    val target = posted.remove(intent.dataString) ?: return null
    if (intent.action == dismissAttention) return null
    manager.cancel(target.tag, attentionId)
    if (launches.size >= 32) launches.remove(launches.keys.first())
    return UUID.randomUUID().toString().also { launches[it] = target }
  }

  @Synchronized
  fun take(intent: Intent?): AttentionTarget? = if (intent?.action == consumeAttention) launches.remove(intent.identifier) else null

  private fun post(target: AttentionTarget) {
    val ttl = target.expires - System.currentTimeMillis()
    if (ttl <= 0 || !manager.areNotificationsEnabled()) return
    if (Build.VERSION.SDK_INT >= 33 && !context.hasPermission(Manifest.permission.POST_NOTIFICATIONS)) return
    ConversationReplyNotifier(context).ensureChannels()
    if (manager.getNotificationChannel(conversationAttentionChannelId)?.importance == NotificationManager.IMPORTANCE_NONE) return
    val uri = "openclaw://attention/${target.tag}/${UUID.randomUUID()}".toUri()
    val open = PendingIntent.getActivity(context, 0, Intent(context, AttentionLaunchActivity::class.java).setAction(openAttention).setData(uri), PendingIntent.FLAG_IMMUTABLE)
    val delete = PendingIntent.getBroadcast(context, 0, Intent(context, AttentionDismissReceiver::class.java).setAction(dismissAttention).setData(uri), PendingIntent.FLAG_IMMUTABLE)

    fun base() =
      NotificationCompat
        .Builder(context, conversationAttentionChannelId)
        .setSmallIcon(R.drawable.ic_notification)
        .setContentTitle(nativeString("OpenClaw"))
        .setAllowSystemGeneratedContextualActions(false)

    val notice =
      base()
        .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
        .setPublicVersion(base().setContentText(nativeString("Needs attention")).setVisibility(NotificationCompat.VISIBILITY_PUBLIC).build())
        .setContentText(if (target.request.kind == null) nativeString("Waiting for answer") else nativeString("Waiting for approval"))
        .setPriority(NotificationCompat.PRIORITY_HIGH)
        .setContentIntent(open)
        .setDeleteIntent(delete)
        .setTimeoutAfter(ttl)
        .setAutoCancel(true)
        .addAction(0, nativeString("Review"), open)
        .build()
    val tag =
      ai.openclaw.app.push
        .attentionTag(target.request.id, target.request.kind == null)
    if (!context.pushDedupe().claim(target.gateway, tag, push = false)) return
    manager.notify(target.tag, attentionId, notice)
    posted[uri.toString()] = target
  }
}

@SuppressLint("CustomSplashScreen")
class AttentionLaunchActivity : Activity() {
  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    if (savedInstanceState == null) {
      val key = (application as? NodeApp)?.peekRuntime()?.attention?.consume(intent)
      val main = Intent(this, MainActivity::class.java).setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
      if (key != null) main.setAction(consumeAttention).setIdentifier(key)
      startActivity(main)
    }
    finish()
  }
}

class AttentionDismissReceiver : BroadcastReceiver() {
  override fun onReceive(
    context: Context,
    intent: Intent,
  ) {
    (context.applicationContext as? NodeApp)?.peekRuntime()?.attention?.consume(intent)
  }
}
