package ai.openclaw.app

import ai.openclaw.app.chat.ChatComposerOwner
import ai.openclaw.app.chat.ChatQuestionPrompt
import ai.openclaw.app.chat.chatTerminalPayload
import ai.openclaw.app.gateway.GatewaySession
import ai.openclaw.app.gateway.Question
import ai.openclaw.app.gateway.QuestionOption
import ai.openclaw.app.gateway.QuestionRecord
import ai.openclaw.app.i18n.verbatimText
import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import android.content.Intent
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AttentionNotificationsTest {
  private val context = RuntimeEnvironment.getApplication()
  private val manager = context.getSystemService(NotificationManager::class.java)
  private val owner = ChatComposerOwner("gateway", "main", "agent:main:private")
  private val expires = 4_000_000_000_000L
  private var foreground = false
  private var hidden = false
  private val approvals = mutableListOf<GatewayExecApprovalSummary>()
  private val questions = mutableListOf<ChatQuestionPrompt>()
  private val lease =
    GatewaySession.RequestLease("gateway") { _, _, _, _ ->
      """{"sessions":[{"key":"${owner.sessionKey}","sessionId":"durable","hiddenFromInvolvingMe":$hidden}]}"""
    }
  private val connection = NotificationConnection("viewer", lease) { true }
  private val alerts =
    AttentionNotifications(
      context,
      CoroutineScope(Dispatchers.Unconfined),
      { connection },
      { foreground },
      { attentionTargets(it, approvals, questions, "main", "agent:main:main") },
      allowed = { source, target -> target.owner == null || source.session(target.owner) != null },
      ready = { true },
    )
  private val approval =
    GatewayExecApprovalSummary(
      id = "review",
      commandText = verbatimText("secret command"),
      allowedDecisions = listOf("deny"),
      createdAtMs = 100,
      expiresAtMs = expires,
      sessionKey = owner.sessionKey,
    )
  private val question =
    QuestionRecord(
      id = "ask",
      questions = listOf(Question("q", "header", "Secret question?", options = listOf(QuestionOption("one"), QuestionOption("two")), multiSelect = false, isOther = false)),
      agentId = owner.agentId,
      sessionKey = owner.sessionKey,
      createdAtMs = 101,
      expiresAtMs = expires,
      status = "pending",
    )

  @Before
  fun grant() {
    shadowOf(context).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
  }

  private fun tap(label: String): AttentionTarget {
    val notice = manager.activeNotifications.single().notification
    assertEquals("openclaw.chat.attention", notice.channelId)
    assertEquals(Notification.VISIBILITY_PRIVATE, notice.visibility)
    assertEquals(label, notice.extras.getString(Notification.EXTRA_TEXT))
    assertEquals("OpenClaw", notice.publicVersion.extras.getString(Notification.EXTRA_TITLE))
    assertEquals("Needs attention", notice.publicVersion.extras.getString(Notification.EXTRA_TEXT))
    assertTrue(notice.publicVersion.actions.isNullOrEmpty())
    assertEquals(notice.contentIntent, notice.actions.single().actionIntent)
    assertTrue(notice.contentIntent.isImmutable)
    assertNull(notice.actions.single().remoteInputs)
    val intent = shadowOf(notice.contentIntent).savedIntent
    assertEquals(AttentionLaunchActivity::class.java.name, intent.component?.className)
    assertFalse(intent.dataString.orEmpty().contains("private"))
    val token = requireNotNull(alerts.consume(intent))
    assertNull(alerts.consume(intent))
    val main = Intent("ai.openclaw.app.action.CONSUME_ATTENTION").setIdentifier(token)
    val target = requireNotNull(alerts.take(main))
    assertNull(alerts.take(main))
    return target
  }

  @Test
  fun operatorEventsWaitForReviewDetailsAndWithdrawOnResolution() = verifyOperatorEvents(reconnect = false)

  @Test
  fun reconnectKeepsNoticesUntilEachListReloadsAndPreservesReplyHistory() = verifyOperatorEvents(reconnect = true)

  private fun verifyOperatorEvents(reconnect: Boolean) =
    runBlocking {
      val runtime = NodeRuntime(context, SecurePrefs(context, context.getSharedPreferences("attention-test", android.content.Context.MODE_PRIVATE)), initialForeground = false, initialReconnectSuppressed = true)
      val gateway = NodeRuntimeGatewayTestFixture(runtime)
      val record = Json.encodeToString(question)
      val review = """{"id":"approval","createdAtMs":100,"expiresAtMs":$expires}"""
      var waiting = false
      var answered = false
      var reconnecting = false
      val reloadApprovals = CompletableDeferred<Unit>()
      val reloadQuestions = CompletableDeferred<Unit>()
      gateway.respond = { request ->
        when (request.method) {
          "users.self" -> {
            """{"profile":{"id":"viewer"}}"""
          }

          "exec.approval.list" -> {
            if (reconnecting) reloadApprovals.await()
            "[]"
          }

          "approval.get" -> {
            """{"approval":{"id":"approval","urlPath":"/approve/approval","status":"pending","createdAtMs":100,"expiresAtMs":$expires,"sourceSessionKey":"${owner.sessionKey}","presentation":{"kind":"exec","commandText":"private","commandPreview":"private","warningText":null,"host":"gateway","nodeId":null,"agentId":"main","allowedDecisions":["allow-once","deny"]}}}"""
          }

          "sessions.list" -> {
            """{"sessions":[{"key":"${owner.sessionKey}","sessionId":"durable","hiddenFromInvolvingMe":false}]}"""
          }

          "question.get" -> {
            """{"question":${Json.encodeToString(question.copy(status = "answered"))}}"""
          }

          "question.list" -> {
            if (reconnecting) reloadQuestions.await()
            if (waiting && !answered) """{"questions":[$record]}""" else """{"questions":[]}"""
          }

          else -> {
            null
          }
        }
      }

      fun event(
        name: String,
        payload: String,
      ) {
        runtime.javaClass
          .getDeclaredMethod("handleGatewayEvent", String::class.java, String::class.java)
          .apply { isAccessible = true }
          .invoke(runtime, name, payload)
      }
      try {
        val methods = setOf("agents.list", "approval.get", "approval.resolve", "exec.approval.list", "question.list", "sessions.list")
        gateway.connect(methods)
        gateway.await { runtime.chat.reactionViewerId.value == "viewer" && !runtime.execApprovalInbox.value.refreshing }
        val socket = gateway.request("exec.approval.list").socket
        gateway.awaitWire()
        event("exec.approval.requested", review)
        gateway.await { manager.activeNotifications.size == 1 }
        waiting = true
        event("question.requested", record)
        gateway.await { manager.activeNotifications.size == 2 }
        if (!reconnect) {
          answered = true
          event("question.resolved", """{"id":"ask","status":"answered"}""")
          gateway.await { manager.activeNotifications.size == 1 }
          event("exec.approval.resolved", """{"id":"approval","decision":"deny"}""")
          gateway.await { manager.activeNotifications.isEmpty() }
          assertFalse(gateway.requests.any { it.method.endsWith(".resolve") })
          return@runBlocking
        }
        event("chat", chatTerminalPayload(owner.sessionKey, "first", seq = 1, assistantText = "First"))
        gateway.await { manager.activeNotifications.size == 3 }
        reconnecting = true
        answered = true
        assertTrue(socket.close(1001, "network drop"))
        gateway.await { runtime.chat.reactionViewerId.value == null }
        assertEquals(3, manager.activeNotifications.size)
        gateway.await { runtime.chat.reactionViewerId.value == "viewer" && runtime.execApprovalInbox.value.refreshing }
        runtime.attention.reconcile()
        assertEquals(3, manager.activeNotifications.size)
        reloadApprovals.complete(Unit)
        gateway.await { manager.activeNotifications.size == 2 }
        assertTrue(manager.activeNotifications.any { it.notification.extras.getString(Notification.EXTRA_TEXT) == "Waiting for answer" })
        reloadQuestions.complete(Unit)
        gateway.await { manager.activeNotifications.size == 1 }
        event("chat", chatTerminalPayload(owner.sessionKey, "second", seq = 1, assistantText = "Second"))
        gateway.await {
          manager.activeNotifications
            .single()
            .notification.extras
            .getString(Notification.EXTRA_TEXT) == "Second"
        }
        val style = requireNotNull(NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(manager.activeNotifications.single().notification))
        assertEquals(listOf("First", "Second"), style.messages.map { it.text.toString() })
        assertFalse(gateway.requests.any { it.method.endsWith(".resolve") })
      } finally {
        reloadApprovals.complete(Unit)
        reloadQuestions.complete(Unit)
        gateway.close()
      }
    }

  @Test
  fun expiredAttentionHandoffOpensMainWithoutARoutingTarget() {
    questions.add(ChatQuestionPrompt(question))
    alerts.requested(AttentionRequest(null, question.id, 101), expires)
    val intent =
      shadowOf(
        manager.activeNotifications
          .single()
          .notification.contentIntent,
      ).savedIntent
    val activity = Robolectric.buildActivity(AttentionLaunchActivity::class.java, intent).create().get()
    val launched = requireNotNull(shadowOf(activity).nextStartedActivity)
    assertEquals(MainActivity::class.java.name, launched.component?.className)
    assertNull(launched.identifier)
    assertNull(launched.data)
    assertNull(launched.action)
  }

  @Test
  fun liveHydratedApprovalsRouteToChatOrInboxWithoutDecisions() {
    for (kind in GatewayApprovalKind.entries) {
      val request = AttentionRequest(kind, approval.id, 100)
      alerts.requested(request, expires)
      assertTrue(manager.activeNotifications.isEmpty())
      approvals.add(approval.copy(kind = kind))
      alerts.reconcile()
      val target = tap("Waiting for approval")
      assertEquals(owner, target.owner)
      assertEquals(request, target.request)
    }
    approvals.add(approval.copy(id = "inbox", sessionKey = null))
    alerts.requested(AttentionRequest(approval.kind, "inbox", 100), expires)
    assertNull(tap("Waiting for approval").owner)
  }

  @Test
  fun questionsRouteToTheirOwnChatAndWithdrawWhenAnsweredElsewhere() {
    questions.add(ChatQuestionPrompt(question))
    alerts.requested(AttentionRequest(null, question.id, 101), expires)
    assertEquals(owner, tap("Waiting for answer").owner)
    val next = question.copy(id = "next")
    questions.add(ChatQuestionPrompt(next))
    alerts.requested(AttentionRequest(null, next.id, 101), expires)
    assertEquals(1, manager.activeNotifications.size)
    questions[1] = ChatQuestionPrompt(next.copy(status = "answered"))
    alerts.reconcile()
    assertTrue(manager.activeNotifications.isEmpty())
  }

  @Test
  fun foregroundOpenOnlyAcknowledgesMatchingRequestsAndNeverReplays() {
    val review = AttentionRequest(approval.kind, approval.id, 100)
    val ask = AttentionRequest(null, question.id, 101)
    alerts.requested(review, expires)
    alerts.requested(ask, expires)
    approvals.add(approval.copy(sessionKey = null))
    questions.add(ChatQuestionPrompt(question))
    alerts.reconcile()
    assertEquals(2, manager.activeNotifications.size)
    alerts.opened(owner)
    assertEquals(2, manager.activeNotifications.size)
    foreground = true
    alerts.opened(owner)
    assertEquals(
      "Waiting for approval",
      manager.activeNotifications
        .single()
        .notification.extras
        .getString(Notification.EXTRA_TEXT),
    )
    alerts.opened(null)
    assertTrue(manager.activeNotifications.isEmpty())
    foreground = false
    alerts.requested(review, expires)
    alerts.requested(ask, expires)
    assertTrue(manager.activeNotifications.isEmpty())
  }

  @Test
  fun snapshotsConflictsHiddenRowsAndTerminalRacesStaySilent() {
    approvals.add(approval)
    alerts.reconcile()
    alerts.requested(AttentionRequest(approval.kind, approval.id, 100), expires)
    assertTrue(manager.activeNotifications.isEmpty())
    val conflict = approval.withAttribution(approval.copy(sessionKey = "other"), null)
    assertTrue(conflict.conflictingSession)
    assertNull(approval.copy(createdAtMs = 102, sessionKey = null).withAttribution(null, approval).sessionKey)
    alerts.requested(AttentionRequest(approval.kind, approval.id, 102), expires)
    alerts.resolved(approval.kind, approval.id)
    approvals[0] = approval.copy(createdAtMs = 102)
    alerts.reconcile()
    assertTrue(manager.activeNotifications.isEmpty())
    hidden = true
    questions.add(ChatQuestionPrompt(question))
    alerts.requested(AttentionRequest(null, question.id, 101), expires)
    assertTrue(manager.activeNotifications.isEmpty())
  }

  @Test
  fun approvalRemovalAndForegroundChatClearOnlyTheirOwnNotices() {
    alerts.requested(AttentionRequest(approval.kind, approval.id, 100), expires)
    alerts.requested(AttentionRequest(approval.kind, "other", 100), expires)
    approvals.add(approval)
    approvals.add(approval.copy(id = "other"))
    alerts.reconcile()
    assertEquals(2, manager.activeNotifications.size)
    approvals.removeAt(0)
    alerts.reconcile()
    assertEquals(1, manager.activeNotifications.size)
    foreground = true
    alerts.opened(owner)
    assertTrue(manager.activeNotifications.isEmpty())
  }
}
