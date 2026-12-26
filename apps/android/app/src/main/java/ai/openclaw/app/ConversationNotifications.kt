package ai.openclaw.app

import ai.openclaw.app.chat.ChatComposerOwner
import ai.openclaw.app.chat.ChatSessionEntry
import ai.openclaw.app.i18n.nativeString
import ai.openclaw.app.push.pushDedupe
import ai.openclaw.app.ui.isHomeSession
import ai.openclaw.app.ui.sessionPresentationTitle
import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationChannelGroup
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.app.Person
import androidx.core.app.RemoteInput
import androidx.core.content.IntentCompat
import androidx.core.content.LocusIdCompat
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import androidx.core.net.toUri
import androidx.core.os.BundleCompat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.security.MessageDigest
import java.util.UUID

internal const val actionOpenConversationNotification =
  "ai.openclaw.app.action.OPEN_CONVERSATION_NOTIFICATION"
internal const val actionConsumeConversationNotification =
  "ai.openclaw.app.action.CONSUME_CONVERSATION_NOTIFICATION"
internal const val actionReplyConversationNotification =
  "ai.openclaw.app.action.REPLY_CONVERSATION_NOTIFICATION"

private const val extraGatewayStableId = "ai.openclaw.app.extra.CONVERSATION_GATEWAY_ID"
private const val extraAgentId = "ai.openclaw.app.extra.CONVERSATION_AGENT_ID"
private const val extraSessionKey = "ai.openclaw.app.extra.CONVERSATION_SESSION_KEY"
private const val extraRunId = "ai.openclaw.app.extra.CONVERSATION_RUN_ID"
private const val extraLaunchToken = "ai.openclaw.app.extra.CONVERSATION_LAUNCH_TOKEN"
private const val extraPublicationGeneration = "ai.openclaw.app.extra.CONVERSATION_PUBLICATION_GENERATION"
private const val remoteInputReply = "ai.openclaw.app.remote_input.CONVERSATION_REPLY"
private const val notificationIntentScheme = "openclaw"
private const val notificationIntentAuthority = "conversation-notification"
private const val notificationIntentOpenPath = "open"
private const val notificationIntentReplyPath = "reply-v2"
private const val legacyNotificationIntentReplyPath = "reply"
private const val conversationChannelGroupId = "openclaw.chat.group"
internal const val conversationChannelId = "openclaw.chat.replies"
internal const val conversationAttentionChannelId = "openclaw.chat.attention"
private const val conversationNotificationId = 1
private const val conversationNotificationTagPrefix = "openclaw.chat."
private const val conversationShortcutPrefix = "openclaw-chat-"
private const val conversationGroup = "openclaw.chat"
private const val replyTimeoutMs = 5_000L
private const val replyRecoveryTimeoutMs = 1_000L
private const val maxTargetPartLength = 2_048
private const val maxReplyLength = 16_000
private const val maxPendingConversationLaunches = 32
private const val conversationLaunchRequestCode = 0
private const val conversationReplyRequestCode = 1
private const val conversationGenerationRequestCode = 2
private const val actionMarkRead = "ai.openclaw.app.action.MARK_READ_CONVERSATION_NOTIFICATION"
private const val actionDismiss = "ai.openclaw.app.action.DISMISS_CONVERSATION_NOTIFICATION"

internal data class ConversationNotificationTarget(
  val gatewayStableId: String,
  val agentId: String,
  val sessionKey: String,
  val runId: String,
) {
  val conversationDigest: String
    get() = stableDigest(gatewayStableId, agentId, sessionKey)

  val intentIdentityDigest: String
    get() = fullStableDigest(gatewayStableId, agentId, sessionKey, runId)

  val shortcutId: String
    get() = conversationShortcutPrefix + conversationDigest

  val notificationTag: String
    get() = conversationNotificationTagPrefix + conversationDigest

  fun toComposerOwner(): ChatComposerOwner =
    ChatComposerOwner(
      gatewayStableId = gatewayStableId,
      agentId = agentId,
      sessionKey = sessionKey,
    )

  companion object {
    fun from(
      owner: ChatComposerOwner,
      runId: String,
    ): ConversationNotificationTarget? {
      if (!owner.routingVerified) return null
      return ConversationNotificationTarget(
        gatewayStableId = owner.gatewayStableId.validTargetPart() ?: return null,
        agentId = owner.agentId.validTargetPart() ?: return null,
        sessionKey = owner.sessionKey.validTargetPart() ?: return null,
        runId = runId.validTargetPart() ?: return null,
      )
    }
  }
}

internal fun conversationNotificationLaunchIntent(
  context: Context,
  target: ConversationNotificationTarget,
): Intent =
  Intent()
    .setClass(context, ConversationNotificationLaunchActivity::class.java)
    .setAction(actionOpenConversationNotification)
    .setData(conversationNotificationIntentData(notificationIntentOpenPath, target))
    .putConversationTarget(target)

internal fun parseConversationNotificationTrampolineIntent(intent: Intent?): ConversationNotificationTarget? {
  if (intent?.action != actionOpenConversationNotification) return null
  val target = intent.readConversationTarget() ?: return null
  return target.takeIf { intent.data == conversationNotificationIntentData(notificationIntentOpenPath, target) }
}

internal fun conversationNotificationMainIntent(
  context: Context,
  launchToken: String,
): Intent =
  Intent(context, MainActivity::class.java)
    .setAction(actionConsumeConversationNotification)
    .setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
    .putExtra(extraLaunchToken, launchToken)

internal fun parseConversationNotificationLaunchIntent(
  intent: Intent?,
  takeTarget: (String) -> ConversationNotificationTarget?,
): ConversationNotificationTarget? {
  if (intent?.action != actionConsumeConversationNotification) return null
  val launchToken = intent.getStringExtra(extraLaunchToken).validLaunchToken() ?: return null
  return takeTarget(launchToken)
}

internal fun conversationNotificationReplyIntent(
  context: Context,
  target: ConversationNotificationTarget,
): Intent =
  Intent()
    .setClass(context, ConversationReplyReceiver::class.java)
    .setAction(actionReplyConversationNotification)
    .setData(conversationNotificationIntentData(notificationIntentReplyPath, target))
    .putConversationTarget(target)

internal data class ConversationNotificationReply(
  val target: ConversationNotificationTarget,
  val generation: PendingIntent?,
)

internal fun parseConversationNotificationReplyIntent(intent: Intent?): ConversationNotificationReply? {
  if (intent?.action != actionReplyConversationNotification) return null
  val target = intent.readConversationTarget() ?: return null
  val generation =
    when (intent.data) {
      conversationNotificationIntentData(notificationIntentReplyPath, target) -> {
        IntentCompat.getParcelableExtra(intent, extraPublicationGeneration, PendingIntent::class.java)
      }

      // v2026.9.1's mutable Reply envelope cannot authenticate a generation added by its sender.
      conversationNotificationIntentData(legacyNotificationIntentReplyPath, target) -> {
        null
      }

      else -> {
        return null
      }
    }
  return ConversationNotificationReply(target, generation)
}

internal fun conversationNotificationReplyIdempotencyKey(target: ConversationNotificationTarget): String =
  "android-notification-reply-" +
    stableDigest(
      target.gatewayStableId,
      target.agentId,
      target.sessionKey,
      target.runId,
    )

private fun Intent.putConversationTarget(target: ConversationNotificationTarget): Intent =
  putExtra(extraGatewayStableId, target.gatewayStableId)
    .putExtra(extraAgentId, target.agentId)
    .putExtra(extraSessionKey, target.sessionKey)
    .putExtra(extraRunId, target.runId)

private fun Intent.readConversationTarget(): ConversationNotificationTarget? {
  return ConversationNotificationTarget(
    gatewayStableId = getStringExtra(extraGatewayStableId).validTargetPart() ?: return null,
    agentId = getStringExtra(extraAgentId).validTargetPart() ?: return null,
    sessionKey = getStringExtra(extraSessionKey).validTargetPart() ?: return null,
    runId = getStringExtra(extraRunId).validTargetPart() ?: return null,
  )
}

private fun conversationNotificationIntentData(
  identityPath: String,
  target: ConversationNotificationTarget,
): Uri =
  Uri
    .Builder()
    .scheme(notificationIntentScheme)
    .authority(notificationIntentAuthority)
    .appendPath(identityPath)
    .appendPath(target.intentIdentityDigest)
    .build()

private fun String?.validTargetPart(): String? =
  this
    ?.trim()
    ?.takeIf { value -> value.isNotEmpty() && value.length <= maxTargetPartLength }

private fun String?.validLaunchToken(): String? {
  val value = this ?: return null
  return runCatching { UUID.fromString(value).toString() }
    .getOrNull()
    ?.takeIf { normalized -> normalized == value }
}

internal fun fullStableDigest(vararg parts: String): String {
  val digest = MessageDigest.getInstance("SHA-256")
  parts.forEach { part ->
    digest.update(part.toByteArray(Charsets.UTF_8))
    digest.update(0)
  }
  return digest.digest().joinToString(separator = "") { byte -> "%02x".format(byte) }
}

private fun stableDigest(vararg parts: String): String = fullStableDigest(*parts).take(24)

internal class ConversationNotificationLaunchStore(
  private val capacity: Int = maxPendingConversationLaunches,
) {
  private val targets = LinkedHashMap<String, ConversationNotificationTarget>()

  init {
    require(capacity > 0)
  }

  @Synchronized
  fun put(target: ConversationNotificationTarget): String {
    var token: String
    do {
      token = UUID.randomUUID().toString()
    } while (targets.containsKey(token))
    while (targets.size >= capacity) {
      targets.remove(targets.keys.first())
    }
    targets[token] = target
    return token
  }

  @Synchronized
  fun take(token: String): ConversationNotificationTarget? = targets.remove(token)
}

// This non-exported activity is a notification security boundary, not a launch screen.
// It replaces private target extras with a process-local one-shot token before opening MainActivity.
@SuppressLint("CustomSplashScreen")
class ConversationNotificationLaunchActivity : Activity() {
  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    if (savedInstanceState == null) {
      val target = parseConversationNotificationTrampolineIntent(intent)
      val app = application as? NodeApp
      if (target != null && app != null) {
        val launchToken = app.conversationNotificationLaunchStore.put(target)
        startActivity(conversationNotificationMainIntent(this, launchToken))
      }
    }
    finish()
  }
}

internal suspend fun routeConversationNotificationTarget(
  target: ConversationNotificationTarget,
  switchGateway: suspend (String) -> GatewayTargetSelection,
  awaitGatewayReady: suspend (GatewayTargetSelection.Selected) -> Boolean = { true },
  isCurrent: () -> Boolean,
): GatewayTargetSelection {
  if (!isCurrent()) return GatewayTargetSelection.Retired
  val selection = switchGateway(target.gatewayStableId)
  if (!isCurrent()) return GatewayTargetSelection.Retired
  if (selection !is GatewayTargetSelection.Selected) return selection
  if (!selection.isCurrent()) return GatewayTargetSelection.Retired
  val ready = awaitGatewayReady(selection)
  if (!isCurrent() || !selection.isCurrent()) return GatewayTargetSelection.Retired
  if (!ready) return GatewayTargetSelection.Unavailable
  if (!selection.selectSession(target.sessionKey, target.agentId, isCurrent)) return GatewayTargetSelection.Retired
  return selection
}

internal suspend fun routeConversationNotificationReply(
  target: ConversationNotificationTarget,
  reply: String,
  idempotencyKey: String,
  switchGateway: suspend (String) -> GatewayTargetSelection,
  isCurrent: () -> Boolean,
  send: suspend (owner: ChatComposerOwner, message: String, idempotencyKey: String, canAdmit: () -> Boolean) -> Boolean,
): Boolean {
  val selection =
    routeConversationNotificationTarget(
      target = target,
      switchGateway = switchGateway,
      awaitGatewayReady = { it.awaitReady() },
      isCurrent = isCurrent,
    )
  return selection is GatewayTargetSelection.Selected &&
    isCurrent() && selection.isCurrent() &&
    send(target.toComposerOwner(), reply, idempotencyKey) { isCurrent() && selection.isCurrent() }
}

internal enum class ConversationNotificationReplyOutcome {
  Admitted,
  NotAdmitted,
  Unknown,
}

internal suspend fun sendConversationNotificationReplyWithRecovery(
  timeoutMs: Long,
  send: suspend () -> Boolean,
  wasAdmitted: suspend () -> Boolean?,
): ConversationNotificationReplyOutcome {
  if (boundedConversationReplyStep(timeoutMs, send) == true) {
    return ConversationNotificationReplyOutcome.Admitted
  }
  return when (boundedConversationReplyStep(replyRecoveryTimeoutMs, wasAdmitted)) {
    true -> ConversationNotificationReplyOutcome.Admitted
    false -> ConversationNotificationReplyOutcome.NotAdmitted
    null -> ConversationNotificationReplyOutcome.Unknown
  }
}

// Only this step's timeout is an unknown result; caller cancellation still ends the Reply.
private suspend fun boundedConversationReplyStep(
  timeoutMs: Long,
  operation: suspend () -> Boolean?,
): Boolean? =
  try {
    withTimeoutOrNull(timeoutMs) { operation() }
  } catch (err: CancellationException) {
    throw err
  } catch (_: Throwable) {
    null
  }

private data class NotificationLine(
  val runId: String,
  val text: String,
  val timestamp: Long,
)

internal class ConversationPublication(
  val target: ConversationNotificationTarget,
  val generation: PendingIntent,
  val connection: NotificationConnection?,
  val session: NotificationSession?,
  val nonce: String = UUID.randomUUID().toString(),
) {
  var observedUnread = session?.unread == true && !session.endsWithAnotherRun(target.runId)
  var claimed = false
  var retired = false
}

private data class ConversationHistoryKey(
  val owner: ChatComposerOwner,
  val viewer: String?,
  val sessionId: String?,
)

private data class ConversationHistory(
  val publication: ConversationPublication,
  val key: ConversationHistoryKey,
  val lines: List<NotificationLine>,
  val seen: List<String>,
  val awaitingBrief: ChatNotificationSettings?,
)

internal class ConversationReplyNotifier(
  private val context: Context,
) {
  fun show(
    owner: ChatComposerOwner,
    runId: String,
    assistantText: String,
    session: ChatSessionEntry? = null,
    agentDisplayName: String? = null,
    connection: NotificationConnection? = null,
    facts: NotificationSession? = null,
    arrival: Long? = null,
    settings: ChatNotificationSettings? = null,
    isCurrent: () -> Boolean = { true },
  ): Boolean =
    synchronized(publicationLock) {
      val target = ConversationNotificationTarget.from(owner, runId) ?: return@synchronized false
      val text = assistantText.trim().takeIf(String::isNotEmpty) ?: return@synchronized false
      if (!isCurrent() || !canPostNotifications()) return@synchronized false
      val sessionId = facts?.sessionId ?: session?.sessionId
      val key = ConversationHistoryKey(owner, connection?.viewer, sessionId)
      val isStillPosted =
        runCatching {
          notificationManager().activeNotifications.any {
            it.tag == target.notificationTag && it.id == conversationNotificationId
          }
        }.getOrDefault(false)
      val prior =
        histories[target.conversationDigest]?.takeIf {
          isStillPosted && it.key == key
        }
      val lines = prior?.lines.orEmpty().toMutableList()
      val index = lines.indexOfFirst { it.runId == target.runId }
      if (index < 0 && (target.runId in prior?.seen.orEmpty() || target.runId in dismissedRuns[key].orEmpty())) {
        return@synchronized false
      }
      if (!context.pushDedupe().claim(
          target.gatewayStableId,
          ai.openclaw.app.push
            .replyTag(runId),
          push = false,
        )
      ) {
        return@synchronized false
      }
      val bounded = text.take(2_048)
      val preview = bounded.substring(0, bounded.offsetByCodePoints(0, minOf(1_024, bounded.codePointCount(0, bounded.length))))
      if (index < 0) {
        lines.add(NotificationLine(target.runId, preview, System.currentTimeMillis()))
      } else {
        lines[index] = lines[index].copy(text = preview)
      }
      val history = lines.takeLast(5)
      val agentName = agentDisplayName?.trim()?.takeIf(String::isNotEmpty) ?: nativeString("OpenClaw")
      val generation = checkNotNull(publicationGeneration(target, PendingIntent.FLAG_CANCEL_CURRENT))
      val publication = ConversationPublication(target, generation, connection, facts)
      publication.retired = (arrival != null && arrival != arrivals[target.conversationDigest]) || (facts?.endsWithAnotherRun(target.runId) == true && !facts.isRead)
      try {
        val contentIntent = contentPendingIntent(target)
        val assistant = assistantPerson(agentName)
        val title = conversationTitle(target, session, fallback = agentName)
        val style =
          NotificationCompat
            .MessagingStyle(Person.Builder().setName(nativeString("You")).build())
            .setConversationTitle(title)
            .setGroupConversation(false)
        history.forEach { style.addMessage(it.text, it.timestamp, assistant) }
        runCatching { ensureConversationShortcut(target, title, assistant) }
        post(
          target,
          baseBuilder(target, title, contentIntent, generation)
            .setStyle(style)
            .setContentText(history.last().text)
            .setDeleteIntent(publicationIntent(publication, dismiss = true))
            .addPerson(assistant)
            .addAction(replyAction(target, generation))
            .apply {
              // The Gateway publishes a final reply before it stores the activity that makes the chat unread.
              if (!publication.retired && connection?.supportsMarkRead == true && facts?.owner == owner) {
                addAction(
                  NotificationCompat.Action
                    .Builder(0, nativeString("Mark as read"), publicationIntent(publication))
                    .setShowsUserInterface(false)
                    .setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_MARK_AS_READ)
                    .setAuthenticationRequired(true)
                    .setAllowGeneratedReplies(false)
                    .build(),
                )
              }
            }.build()
            .apply {
              // MessagingStyle may choose an earlier line for the collapsed summary when timestamps tie.
              extras.putCharSequence(Notification.EXTRA_TEXT, history.last().text)
            },
        )
        histories.remove(target.conversationDigest)
        histories[target.conversationDigest] =
          ConversationHistory(
            publication,
            key,
            history,
            (prior?.seen.orEmpty() + target.runId).distinct().takeLast(32),
            settings?.takeIf { it.preferences.compactPreviewsEnabled && facts != null && facts.briefFor(runId) == null },
          )
        if (histories.size > 64) histories.remove(histories.keys.first())
        true
      } catch (err: Throwable) {
        histories.remove(target.conversationDigest)
        // Cancel only this token: cancelling an obsolete token can remove its replacement's lookup key.
        if (generation == publicationGeneration(target, PendingIntent.FLAG_NO_CREATE)) generation.cancel()
        throw err
      }
    }

  fun cancel(
    owner: ChatComposerOwner,
    isCurrent: () -> Boolean = { true },
  ) {
    synchronized(publicationLock) {
      val target = ConversationNotificationTarget.from(owner, runId = "any") ?: return
      if (!isCurrent()) return
      // Reading the conversation ends its message history even while a Reply still holds the notice.
      histories.remove(target.conversationDigest)
      val generation = publicationGeneration(target, PendingIntent.FLAG_NO_CREATE)
      val replies = repliesInFlight[target.conversationDigest]
      if (replies == null) {
        clear(target, generation)
      } else {
        replies.deferredCancel = DeferredCancel(generation, isCurrent)
      }
    }
  }

  fun syncSession(
    source: NotificationConnection,
    update: NotificationSession,
    settings: () -> ChatNotificationSettings?,
    isCurrent: () -> Boolean,
  ) {
    val owner = update.owner
    if (owner.gatewayStableId != source.lease.endpointStableId || !source.isCurrent()) return
    val digest = ConversationNotificationTarget.from(owner, "any")?.conversationDigest ?: return
    synchronized(publicationLock) {
      val history = histories[digest] ?: return
      val publication = history.publication
      if (!isCurrent() || history.key != ConversationHistoryKey(owner, source.viewer, update.sessionId)) return
      val initial = publication.session ?: return
      val sameRun = !update.endsWithAnotherRun(publication.target.runId)
      if (sameRun && update.unread == true) publication.observedUnread = true
      if (!update.isRead) {
        val policy = history.awaitingBrief ?: return
        if (publication.connection !== source || publication.claimed || publication.retired || digest in repliesInFlight) return
        if (settings() != policy || (update.worker && !policy.preferences.helperWorkerAlertsEnabled) ||
          (update.startedAt != null && initial.startedAt != null && update.startedAt > initial.startedAt && update.lastRunId != publication.target.runId)
        ) {
          histories[digest] = history.copy(awaitingBrief = null)
          return
        }
        val brief = update.briefFor(publication.target.runId) ?: return
        histories[digest] = history.copy(awaitingBrief = null)
        runCatching { upgradeBrief(history, brief) { isCurrent() && settings() == policy } }
        return
      }
      val advanced = update.lastReadAt != null && update.lastReadAt > (initial.lastReadAt ?: 0) && update.lastReadAt >= (initial.startedAt ?: 0)
      val readAfterReply = advanced && (sameRun || initial.lastRunId == publication.target.runId)
      val transitioned = sameRun && publication.observedUnread && update.lastReadAt == null && initial.lastReadAt == null
      if (readAfterReply || transitioned) cancel(owner, isCurrent)
    }
  }

  private fun upgradeBrief(
    history: ConversationHistory,
    text: String,
    isCurrent: () -> Boolean,
  ) {
    val publication = history.publication
    val target = publication.target
    val digest = target.conversationDigest
    val last = history.lines.last()
    if (last.runId != target.runId || last.text == text) return
    if (!canPostNotifications() || publicationGeneration(target, PendingIntent.FLAG_NO_CREATE) != publication.generation) return
    val posted =
      notificationManager()
        .activeNotifications
        .singleOrNull {
          it.tag == target.notificationTag && it.id == conversationNotificationId
        }?.notification ?: return
    if (BundleCompat.getParcelable(posted.extras, extraPublicationGeneration, PendingIntent::class.java) != publication.generation) return
    val builder = Notification.Builder.recoverBuilder(context, posted.clone())
    val original = builder.style as? Notification.MessagingStyle ?: return
    val messages = original.messages
    if (messages.size != history.lines.size || messages.last().timestamp != last.timestamp) return
    val style =
      Notification
        .MessagingStyle(original.user)
        .setConversationTitle(original.conversationTitle)
        .setGroupConversation(original.isGroupConversation)
    messages.dropLast(1).forEach { style.addMessage(it) }
    style.addMessage(text, last.timestamp, messages.last().senderPerson)
    val updated =
      builder
        .setOnlyAlertOnce(true)
        .setGroupAlertBehavior(Notification.GROUP_ALERT_SUMMARY)
        .setStyle(style)
        .setContentText(text)
        .build()
    updated.extras.putCharSequence(Notification.EXTRA_TEXT, text)
    if (!isCurrent() || publication.connection?.lease?.isCurrent() != true) return
    notificationManager().notify(target.notificationTag, conversationNotificationId, updated)
    histories[digest] = history.copy(lines = history.lines.dropLast(1) + last.copy(text = text), awaitingBrief = null)
  }

  fun beginReply(target: ConversationNotificationTarget) {
    synchronized(publicationLock) { repliesInFlight.getOrPut(target.conversationDigest) { RepliesInFlight() }.count++ }
  }

  /** A null [outcome] means the Reply never settled, so its notice is kept like a failed one. */
  fun endReply(
    notificationReply: ConversationNotificationReply,
    outcome: ConversationNotificationReplyOutcome?,
  ) {
    synchronized(publicationLock) {
      val target = notificationReply.target
      val replies = repliesInFlight[target.conversationDigest] ?: return
      val generation = publicationGeneration(target, PendingIntent.FLAG_NO_CREATE)
      if (outcome != ConversationNotificationReplyOutcome.Admitted && notificationReply.generation == generation) {
        replies.unsentGeneration = generation
      }
      replies.count--
      if (replies.count > 0) return
      repliesInFlight.remove(target.conversationDigest)
      val deferred = replies.deferredCancel ?: return
      if (deferred.generation != generation || replies.unsentGeneration == generation || !deferred.isCurrent()) return
      clear(target, generation)
    }
  }

  private fun clear(
    target: ConversationNotificationTarget,
    generation: PendingIntent?,
  ) {
    generation?.cancel()
    notificationManager().cancel(target.notificationTag, conversationNotificationId)
  }

  fun completeReply(
    notificationReply: ConversationNotificationReply,
    reply: String,
    outcome: ConversationNotificationReplyOutcome,
    isCurrent: () -> Boolean,
  ): Boolean =
    synchronized(publicationLock) {
      val target = notificationReply.target
      val generation = notificationReply.generation ?: return@synchronized false
      if (!isCurrent() || generation != publicationGeneration(target, PendingIntent.FLAG_NO_CREATE)) {
        return@synchronized false
      }
      histories.remove(target.conversationDigest)
      if (!canPostNotifications()) return@synchronized false
      val contentIntent = contentPendingIntent(target)
      val text =
        when (outcome) {
          ConversationNotificationReplyOutcome.Admitted -> nativeString("Reply queued")
          ConversationNotificationReplyOutcome.NotAdmitted -> nativeString("Could not queue message for later delivery.")
          ConversationNotificationReplyOutcome.Unknown -> nativeString("Reply status is unknown. Open the conversation before sending again.")
        }
      val action =
        if (outcome == ConversationNotificationReplyOutcome.NotAdmitted) {
          replyAction(target, generation)
        } else {
          NotificationCompat.Action.Builder(0, nativeString("Open conversation"), contentIntent).build()
        }
      // Reply outcomes update the notice; Android may retain and re-enqueue a canceled direct reply.
      post(
        target,
        baseBuilder(target, conversationTitle(target), contentIntent, generation)
          .setSilent(outcome == ConversationNotificationReplyOutcome.Admitted)
          .setContentText(text)
          .setStyle(NotificationCompat.BigTextStyle().bigText("$text\n\n${reply.take(maxReplyLength)}"))
          .addAction(action)
          .build(),
      )
      true
    }

  private fun publicationIntent(
    publication: ConversationPublication,
    dismiss: Boolean = false,
  ): PendingIntent {
    val intent =
      Intent(context, ConversationMarkReadReceiver::class.java)
        .setAction(if (dismiss) actionDismiss else actionMarkRead)
        .setData(conversationNotificationIntentData(if (dismiss) "dismiss-v1" else "mark-read-v1", publication.target))
        .setIdentifier(publication.nonce)
        .putConversationTarget(publication.target)
        .putExtra(extraPublicationGeneration, publication.generation)
    val flags = if (dismiss) PendingIntent.FLAG_ONE_SHOT or PendingIntent.FLAG_IMMUTABLE else PendingIntent.FLAG_IMMUTABLE
    return PendingIntent.getBroadcast(context, if (dismiss) 4 else 3, intent, flags)
  }

  /** Numbers a reply before it queues, so no earlier reply in its chat can mark it read. */
  fun recordArrival(owner: ChatComposerOwner): Long? {
    val digest = ConversationNotificationTarget.from(owner, "any")?.conversationDigest ?: return null
    return synchronized(publicationLock) {
      histories[digest]?.publication?.retired = true
      val arrival = ++lastArrival
      arrivals.remove(digest)
      arrivals[digest] = arrival
      if (arrivals.size > 64) arrivals.remove(arrivals.keys.first())
      arrival
    }
  }

  fun retire(gatewayId: String) {
    synchronized(publicationLock) {
      val owners =
        (
          histories.values.map { it.key.owner } +
            dismissedRuns.keys.map { it.owner }
        ).filter { it.gatewayStableId == gatewayId }.toSet()
      dismissedRuns.keys.removeAll { it.owner.gatewayStableId == gatewayId }
      owners.forEach { owner ->
        val target = ConversationNotificationTarget.from(owner, "any") ?: return@forEach
        histories.remove(target.conversationDigest)
        publicationGeneration(target, PendingIntent.FLAG_NO_CREATE)?.cancel()
        notificationManager().cancel(target.notificationTag, conversationNotificationId)
      }
    }
  }

  fun isOrphanedMark(intent: Intent): Boolean {
    if (intent.action != actionMarkRead) return false
    val target = intent.readConversationTarget() ?: return false
    if (intent.data != conversationNotificationIntentData("mark-read-v1", target)) return false
    val generation = IntentCompat.getParcelableExtra(intent, extraPublicationGeneration, PendingIntent::class.java) ?: return false
    return synchronized(publicationLock) {
      target.conversationDigest !in histories && publicationGeneration(target, PendingIntent.FLAG_NO_CREATE) == generation
    }
  }

  fun claim(intent: Intent): ConversationPublication? =
    synchronized(publicationLock) {
      val dismiss = intent.action == actionDismiss
      if (!dismiss && intent.action != actionMarkRead) return null
      val target = intent.readConversationTarget() ?: return null
      val publication = histories[target.conversationDigest]?.publication ?: return null
      if (publication.target != target || publication.nonce != intent.identifier) return null
      if (intent.data != conversationNotificationIntentData(if (dismiss) "dismiss-v1" else "mark-read-v1", target)) return null
      if (IntentCompat.getParcelableExtra(intent, extraPublicationGeneration, PendingIntent::class.java) != publication.generation) return null
      if (publicationGeneration(target, PendingIntent.FLAG_NO_CREATE) != publication.generation) return null
      if (dismiss) {
        histories.remove(target.conversationDigest)?.let { dismissed ->
          val runs = dismissedRuns.remove(dismissed.key) ?: linkedSetOf()
          runs.addAll(dismissed.seen)
          while (runs.size > 32) runs.remove(runs.first())
          dismissedRuns[dismissed.key] = runs
          if (dismissedRuns.size > 64) dismissedRuns.remove(dismissedRuns.keys.first())
        }
        notificationManager().cancel(target.notificationTag, conversationNotificationId)
        return null
      }
      if (publication.retired) {
        cancel(target.toComposerOwner())
        return null
      }
      if (publication.claimed || publication.session == null || publication.connection?.supportsMarkRead != true) return null
      publication.claimed = true
      publication
    }

  /** Returns whether the failed action still belongs to the notice on screen. */
  fun releaseMark(publication: ConversationPublication): Boolean =
    synchronized(publicationLock) {
      publication.claimed = false
      if (histories[publication.target.conversationDigest]?.publication !== publication) return false
      if (publication.retired) cancel(publication.target.toComposerOwner())
      !publication.retired
    }

  suspend fun markRead(publication: ConversationPublication): NotificationMarkResult {
    val connection = publication.connection ?: return NotificationMarkResult.Failed
    val target = publication.target

    fun admit(effect: () -> Unit): Boolean =
      synchronized(publicationLock) {
        if (publication.retired || !publication.claimed || histories[target.conversationDigest]?.publication !== publication ||
          publication.generation != publicationGeneration(target, PendingIntent.FLAG_NO_CREATE) ||
          target.conversationDigest in repliesInFlight
        ) {
          return false
        }
        effect()
        true
      }
    val result = connection.markRead(publication.session ?: return NotificationMarkResult.Failed, target.runId, ::admit)
    if (result != NotificationMarkResult.Read) return result
    if (!connection.isCurrent() || !admit { cancel(target.toComposerOwner()) }) return NotificationMarkResult.Failed
    return NotificationMarkResult.Read
  }

  private fun post(
    target: ConversationNotificationTarget,
    notification: Notification,
  ) {
    ensureChannels()
    notificationManager().notify(target.notificationTag, conversationNotificationId, notification)
  }

  // An inert Android token owns publication identity, never permission to send a Reply.
  private fun publicationGeneration(
    target: ConversationNotificationTarget,
    flags: Int,
  ): PendingIntent? =
    PendingIntent.getBroadcast(
      context,
      conversationGenerationRequestCode,
      Intent()
        .setClass(context, ConversationReplyReceiver::class.java)
        .setAction("ai.openclaw.app.action.CONVERSATION_PUBLICATION_GENERATION")
        .setData("$notificationIntentScheme://$notificationIntentAuthority/generation/${target.conversationDigest}".toUri()),
      flags or PendingIntent.FLAG_IMMUTABLE,
    )

  private fun baseBuilder(
    target: ConversationNotificationTarget,
    title: CharSequence,
    contentIntent: PendingIntent,
    generation: PendingIntent,
  ): NotificationCompat.Builder =
    NotificationCompat
      .Builder(context, conversationChannelId)
      .setSmallIcon(R.drawable.ic_notification)
      .setCategory(NotificationCompat.CATEGORY_MESSAGE)
      .setPriority(NotificationCompat.PRIORITY_HIGH)
      .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
      .setContentTitle(title)
      .setContentIntent(contentIntent)
      .setPublicVersion(publicVersion(contentIntent))
      .addExtras(Bundle().apply { putParcelable(extraPublicationGeneration, generation) })
      .setAutoCancel(true)
      .setOnlyAlertOnce(false)
      .setGroup(conversationGroup)
      .setShortcutId(target.shortcutId)
      .setLocusId(LocusIdCompat(target.shortcutId))
      .setAllowSystemGeneratedContextualActions(false)

  // Shown on a locked screen, so it must never name the chat or its agent.
  private fun publicVersion(contentIntent: PendingIntent): Notification =
    NotificationCompat
      .Builder(context, conversationChannelId)
      .setSmallIcon(R.drawable.ic_notification)
      .setContentTitle(nativeString("OpenClaw"))
      .setContentText(nativeString("Chat"))
      .setContentIntent(contentIntent)
      .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
      .build()

  private fun replyAction(
    target: ConversationNotificationTarget,
    generation: PendingIntent,
  ): NotificationCompat.Action {
    // A repost must not update the generation extras held by an older Reply action.
    val intent =
      conversationNotificationReplyIntent(context, target)
        .setIdentifier(UUID.randomUUID().toString())
        .putExtra(extraPublicationGeneration, generation)
    val pendingIntent =
      PendingIntent.getBroadcast(
        context,
        conversationReplyRequestCode,
        intent,
        PendingIntent.FLAG_ONE_SHOT or PendingIntent.FLAG_MUTABLE,
      )
    val remoteInput =
      RemoteInput
        .Builder(remoteInputReply)
        .setLabel(nativeString("Reply to OpenClaw…"))
        .build()
    return NotificationCompat.Action
      .Builder(0, nativeString("Reply"), pendingIntent)
      .addRemoteInput(remoteInput)
      .setAllowGeneratedReplies(true)
      .setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_REPLY)
      .build()
  }

  private fun contentPendingIntent(target: ConversationNotificationTarget): PendingIntent =
    PendingIntent.getActivity(
      context,
      conversationLaunchRequestCode,
      conversationNotificationLaunchIntent(context, target),
      PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

  private fun conversationTitle(
    target: ConversationNotificationTarget,
    session: ChatSessionEntry? = null,
    fallback: String = nativeString("OpenClaw"),
  ): CharSequence {
    val home = isHomeSession(target.sessionKey, session)
    return session?.let { sessionPresentationTitle(it) { if (home) nativeString("Main thread") else nativeString("New chat") } }
      ?: runCatching {
        context
          .getSystemService(ShortcutManager::class.java)
          .dynamicShortcuts
          .firstOrNull { it.id == target.shortcutId }
          ?.shortLabel
      }.getOrNull()
      ?: if (home) nativeString("Main thread") else fallback
  }

  private fun ensureConversationShortcut(
    target: ConversationNotificationTarget,
    title: CharSequence,
    assistant: Person,
  ) {
    val id = target.shortcutId
    val shortcut =
      ShortcutInfoCompat
        .Builder(context, id)
        .setShortLabel(title)
        .setLongLived(true)
        .setPerson(assistant)
        .setLocusId(LocusIdCompat(id))
        .setIcon(IconCompat.createWithResource(context, R.mipmap.ic_launcher))
        .setIntent(conversationNotificationLaunchIntent(context, target))
        .build()
    ShortcutManagerCompat.pushDynamicShortcut(context, shortcut)
  }

  private fun assistantPerson(name: String): Person =
    Person
      .Builder()
      .setName(name)
      .setBot(true)
      .build()

  private fun canPostNotifications(): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
    return context.hasPermission(Manifest.permission.POST_NOTIFICATIONS)
  }

  internal fun ensureChannels() {
    val manager = notificationManager()
    manager.createNotificationChannelGroup(NotificationChannelGroup(conversationChannelGroupId, nativeString("Chats")))
    manager.createNotificationChannels(
      listOf(
        conversationChannel(conversationChannelId, nativeString("Agent replies")),
        conversationChannel(conversationAttentionChannelId, nativeString("Approvals & questions")).apply { enableVibration(true) },
      ),
    )
  }

  private fun conversationChannel(
    id: String,
    name: String,
  ): NotificationChannel =
    NotificationChannel(id, name, NotificationManager.IMPORTANCE_HIGH).apply {
      group = conversationChannelGroupId
      lockscreenVisibility = Notification.VISIBILITY_PRIVATE
      setShowBadge(true)
    }

  private fun notificationManager(): NotificationManager = context.getSystemService(NotificationManager::class.java)

  private class DeferredCancel(
    val generation: PendingIntent?,
    val isCurrent: () -> Boolean,
  )

  private class RepliesInFlight {
    var count = 0
    var unsentGeneration: PendingIntent? = null
    var deferredCancel: DeferredCancel? = null
  }

  companion object {
    // Android enqueues notifications asynchronously; rotate and check generations in the same owner as every effect.
    private val publicationLock = Any()
    private val histories = linkedMapOf<String, ConversationHistory>()
    private val dismissedRuns = linkedMapOf<ConversationHistoryKey, LinkedHashSet<String>>()
    private val arrivals = linkedMapOf<String, Long>()
    private var lastArrival = 0L

    // Guarded by publicationLock.
    private val repliesInFlight = mutableMapOf<String, RepliesInFlight>()

    internal fun resetForTesting() {
      synchronized(publicationLock) {
        histories.clear()
        dismissedRuns.clear()
        arrivals.clear()
        repliesInFlight.clear()
      }
    }
  }
}

class ConversationMarkReadReceiver : BroadcastReceiver() {
  override fun onReceive(
    context: Context,
    intent: Intent,
  ) {
    val notifier = ConversationReplyNotifier(context.applicationContext)
    val publication = runCatching { notifier.claim(intent) }.getOrNull()
    if (publication == null) {
      if (runCatching { notifier.isOrphanedMark(intent) }.getOrDefault(false)) showMarkFailure(context, NotificationMarkResult.Failed)
      return
    }
    val app = context.applicationContext as? NodeApp ?: return
    val pending = goAsync()
    app
      .launchRuntimeTask {
        val result = runCatching { withTimeoutOrNull(5_000) { notifier.markRead(publication) } }.getOrNull()
        if (result != NotificationMarkResult.Read) {
          withContext(Dispatchers.Main) {
            if (notifier.releaseMark(publication)) showMarkFailure(app, result)
          }
        }
      }.invokeOnCompletion { pending.finish() }
  }

  private fun showMarkFailure(
    context: Context,
    result: NotificationMarkResult?,
  ) {
    val message =
      if (result == NotificationMarkResult.Superseded) {
        nativeString("This chat has newer activity. Open it to review.")
      } else {
        nativeString("Could not mark as read. Open the chat instead.")
      }
    Toast.makeText(context, message, Toast.LENGTH_LONG).show()
  }
}

class ConversationReplyReceiver : BroadcastReceiver() {
  override fun onReceive(
    context: Context,
    intent: Intent,
  ) {
    val notificationReply = parseConversationNotificationReplyIntent(intent) ?: return
    val target = notificationReply.target
    val reply =
      RemoteInput
        .getResultsFromIntent(intent)
        ?.getCharSequence(remoteInputReply)
        ?.toString()
        ?.trim()
        ?.takeIf { value -> value.isNotEmpty() && value.length <= maxReplyLength }
        ?: return
    val pendingResult = goAsync()
    val app = context.applicationContext as? NodeApp
    if (app == null) {
      pendingResult.finish()
      return
    }
    val notifier = ConversationReplyNotifier(context.applicationContext)
    notifier.beginReply(target)
    try {
      val isCurrent = NodeForegroundService.resume(context, startNow = false)
      runCatching { NodeForegroundService.start(context) }
      app.launchRuntimeTask { deliver(app, notifier, notificationReply, reply, isCurrent, pendingResult) }
    } catch (err: Throwable) {
      notifier.endReply(notificationReply, outcome = null)
      pendingResult.finish()
      throw err
    }
  }

  private suspend fun deliver(
    app: NodeApp,
    notifier: ConversationReplyNotifier,
    notificationReply: ConversationNotificationReply,
    reply: String,
    isCurrent: () -> Boolean,
    pendingResult: PendingResult,
  ) {
    val target = notificationReply.target
    var settled: ConversationNotificationReplyOutcome? = null
    try {
      val idempotencyKey = conversationNotificationReplyIdempotencyKey(target)
      var runtime: NodeRuntime? = null
      val outcome =
        sendConversationNotificationReplyWithRecovery(
          timeoutMs = replyTimeoutMs,
          send = {
            if (!isCurrent()) {
              false
            } else {
              val resolvedRuntime = app.ensureBackgroundRuntime()
              runtime = resolvedRuntime
              resolvedRuntime.sendConversationNotificationReply(
                target = target,
                reply = reply,
                idempotencyKey = idempotencyKey,
                isCurrent = isCurrent,
              )
            }
          },
          wasAdmitted = {
            runtime?.chat?.wasOutboxCommandAdmitted(idempotencyKey)
          },
        )
      settled = outcome
      runCatching {
        if (!notifier.completeReply(notificationReply, reply, outcome, isCurrent)) {
          Log.i("OpenClaw", "Inline Reply ${outcome.name}: notification update skipped")
        }
      }.onFailure {
        Log.w("OpenClaw", "Inline Reply notification update failed")
      }
    } finally {
      notifier.endReply(notificationReply, settled)
      pendingResult.finish()
    }
  }
}
