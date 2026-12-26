package ai.openclaw.app

import ai.openclaw.app.chat.ChatSessionEntry
import ai.openclaw.app.chat.SESSION_UNREAD_ACK_CAPABILITY
import ai.openclaw.app.chat.chatTerminalPayload
import ai.openclaw.app.gateway.ErrorShape
import ai.openclaw.app.gateway.GatewayRequestRejected
import ai.openclaw.app.gateway.GatewaySession
import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Person
import android.app.RemoteInput
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ShortcutManager
import android.net.Uri
import android.os.Bundle
import android.os.Looper
import android.os.Parcel
import androidx.core.app.NotificationCompat
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.annotation.RealObject
import org.robolectric.shadows.ShadowPendingIntent
import org.robolectric.shadows.ShadowToast
import org.robolectric.util.ReflectionHelpers
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], shadows = [ConversationNotificationPendingIntentShadow::class])
@GraphicsMode(GraphicsMode.Mode.LEGACY)
class ConversationNotificationsTest {
  private val context = ApplicationProvider.getApplicationContext<Context>()
  private val target =
    ConversationNotificationTarget(
      gatewayStableId = "gateway-a",
      agentId = "main",
      sessionKey = "agent:main:main",
      runId = "run-42",
    )

  @Test
  fun replyReceiverIsNotExported() {
    val packageManager = context.packageManager
    val receiverInfo =
      packageManager.getReceiverInfo(
        ComponentName(context, ConversationReplyReceiver::class.java),
        PackageManager.ComponentInfoFlags.of(0),
      )

    assertFalse(receiverInfo.exported)
  }

  @Test
  fun launchIntentTargetsPrivateTrampolineInsteadOfExportedMainActivity() {
    val intent = conversationNotificationLaunchIntent(context, target)
    val component = requireNotNull(intent.component)

    assertEquals(ConversationNotificationLaunchActivity::class.java.name, component.className)
    assertNotEquals(MainActivity::class.java.name, component.className)
  }

  @Test
  fun replyIntentTargetsPrivateReceiver() {
    val intent = conversationNotificationReplyIntent(context, target)
    val component = requireNotNull(intent.component)

    assertEquals(ConversationReplyReceiver::class.java.name, component.className)
  }

  @Test
  fun launchIntentIdentityDiffersAcrossConversationTargets() {
    val first = conversationNotificationLaunchIntent(context, target)
    val second =
      conversationNotificationLaunchIntent(
        context,
        target.copy(sessionKey = "agent:main:other", runId = "run-43"),
      )

    assertEquals(64, first.data?.lastPathSegment?.length)
    assertFalse(first.filterEquals(second))
  }

  @Test
  fun replyIntentIdentityDiffersAcrossConversationTargets() {
    val first = conversationNotificationReplyIntent(context, target)
    val second =
      conversationNotificationReplyIntent(
        context,
        target.copy(sessionKey = "agent:main:other", runId = "run-43"),
      )

    assertEquals(64, first.data?.lastPathSegment?.length)
    assertFalse(first.filterEquals(second))
  }

  @Test
  fun sameRequestCodeStillProducesDistinctPendingIntentsAcrossTargets() {
    val first =
      PendingIntent.getActivity(
        context,
        0,
        conversationNotificationLaunchIntent(context, target),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
      )
    val second =
      PendingIntent.getActivity(
        context,
        0,
        conversationNotificationLaunchIntent(
          context,
          target.copy(sessionKey = "agent:main:other", runId = "run-43"),
        ),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
      )

    assertNotEquals(first, second)
    first.cancel()
    second.cancel()
  }

  @Test
  fun sameRequestCodeStillProducesDistinctReplyPendingIntentsAcrossTargets() {
    val first =
      PendingIntent.getBroadcast(
        context,
        1,
        conversationNotificationReplyIntent(context, target),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
      )
    val second =
      PendingIntent.getBroadcast(
        context,
        1,
        conversationNotificationReplyIntent(
          context,
          target.copy(sessionKey = "agent:main:other", runId = "run-43"),
        ),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
      )

    assertNotEquals(first, second)
    first.cancel()
    second.cancel()
  }

  @Test
  fun privateTrampolineRejectsAlteredTargetIdentity() {
    val intent = conversationNotificationLaunchIntent(context, target)
    val forged = Intent(intent).putExtra("ai.openclaw.app.extra.CONVERSATION_RUN_ID", "forged-run")

    assertEquals(target, parseConversationNotificationTrampolineIntent(intent))
    assertNull(parseConversationNotificationTrampolineIntent(forged))
    assertEquals(
      null,
      parseConversationNotificationTrampolineIntent(Intent(intent).setAction(Intent.ACTION_VIEW)),
    )
  }

  @Test
  fun exportedMainActivityRejectsRawConversationTargetExtras() {
    val store = ConversationNotificationLaunchStore()
    val forged =
      Intent(conversationNotificationLaunchIntent(context, target))
        .setClass(context, MainActivity::class.java)

    assertNull(parseConversationNotificationLaunchIntent(forged, store::take))
  }

  @Test
  fun privateTrampolineForwardsOnlyAnOpaqueOneShotHandoff() {
    val app = RuntimeEnvironment.getApplication() as NodeApp
    val controller =
      Robolectric
        .buildActivity(
          ConversationNotificationLaunchActivity::class.java,
          conversationNotificationLaunchIntent(context, target),
        ).create()
    val activity = controller.get()
    val forwarded = requireNotNull(shadowOf(activity).nextStartedActivity)

    assertEquals(MainActivity::class.java.name, forwarded.component?.className)
    assertEquals(target, parseConversationNotificationLaunchIntent(forwarded, app.conversationNotificationLaunchStore::take))
    assertNull(parseConversationNotificationLaunchIntent(forwarded, app.conversationNotificationLaunchStore::take))
    assertTrue(activity.isFinishing)
    controller.destroy()
  }

  @Test
  fun trustedMainActivityHandoffIsExactAndOneShot() {
    val store = ConversationNotificationLaunchStore()
    val launchToken = store.put(target)
    val intent = conversationNotificationMainIntent(context, launchToken)

    assertEquals(target, parseConversationNotificationLaunchIntent(intent, store::take))
    assertNull(parseConversationNotificationLaunchIntent(intent, store::take))
    assertNull(
      parseConversationNotificationLaunchIntent(
        conversationNotificationMainIntent(context, UUID.randomUUID().toString()),
        store::take,
      ),
    )
  }

  @After
  fun clearConversationNotification() {
    ConversationReplyNotifier.resetForTesting()
    notificationManager()
      .activeNotifications
      .filter { it.tag == target.notificationTag }
      .forEach { notificationManager().cancel(it.tag, it.id) }
  }

  @Test
  fun backgroundRepliesNameLauncherShortcutsForTheirOwnChats() =
    runBlocking {
      shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
      val prefs = SecurePrefs(context, context.getSharedPreferences("shortcut-test", Context.MODE_PRIVATE))
      val runtime = NodeRuntime(context, prefs, initialForeground = false, initialReconnectSuppressed = true)
      val gateway = NodeRuntimeGatewayTestFixture(runtime)
      val chat = runtime.chat
      val shortcuts = context.getSystemService(ShortcutManager::class.java)
      val trip = "agent:main:travel"
      val garden = "agent:main:garden"
      val sessions = """{"sessions":[{"key":"$trip","label":"Trip plans","displayName":"Travel"},{"key":"$garden","displayName":"Garden"}]}"""

      suspend fun reply(
        key: String,
        run: String,
      ): String {
        val target = ConversationNotificationTarget(gateway.endpoint.stableId, "main", key, run)
        notificationManager().cancelAll()
        chat.handleGatewayEvent("chat", chatTerminalPayload(key, run, seq = 1, assistantText = "Done"))
        gateway.await { isPosted(target) }
        val shortcut = shortcuts.dynamicShortcuts.single { it.id == target.shortcutId }
        return shortcut.shortLabel.toString()
      }

      try {
        gateway.respond = { if (it.method == "sessions.list") sessions else null }
        gateway.connect()
        chat.refreshSessions()
        gateway.await { chat.sessions.value.any { it.key == trip } && runtime.chatNotificationSettings.value != null }
        assertEquals("Trip plans", reply(trip, "one"))
        assertEquals("Garden", reply(garden, "two"))
        runtime.switchChatSession("agent:other:main", "other")
        assertEquals("Trip plans", reply(trip, "three"))
      } finally {
        gateway.close()
      }
    }

  @Test
  fun missingFactsKeepReplyOnlyWhileExcludedSessionsStaySilent() =
    runBlocking {
      shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
      val runtime = NodeRuntime(context, SecurePrefs(context, context.getSharedPreferences("reply-facts", Context.MODE_PRIVATE)), initialForeground = false, initialReconnectSuppressed = true)
      val gateway = NodeRuntimeGatewayTestFixture(runtime)
      val methods = setOf("agents.list", "users.self", "sessions.list", "sessions.patch")
      val caps = setOf(SESSION_UNREAD_ACK_CAPABILITY)
      var viewer: String? = null
      var failList = false
      val visible = "agent:main:visible"
      val hidden = "agent:main:hidden"

      fun notice() = notificationManager().activeNotifications.singleOrNull()?.notification

      fun reply(
        key: String,
        run: String,
      ) {
        runtime.chat.handleGatewayEvent("chat", chatTerminalPayload(key, run, seq = 1, assistantText = run))
      }
      gateway.respond = { request ->
        when (request.method) {
          "users.self" -> {
            viewer?.let { """{"profile":{"id":"$it"}}""" } ?: throw GatewayRequestRejected(ErrorShape("FORBIDDEN", "Unavailable"))
          }

          "sessions.list" -> {
            // Only the facts lookup asks for archived chats; the policy lookup still answers.
            if (failList && "archived" in request.params) {
              throw GatewayRequestRejected(ErrorShape("UNAVAILABLE", "Unavailable"))
            } else {
              """{"sessions":[{"key":"$hidden","sessionId":"h","hiddenFromInvolvingMe":true},{"key":"$visible","sessionId":"v","hiddenFromInvolvingMe":false,"updatedAt":42,"unread":true}]}"""
            }
          }

          else -> {
            null
          }
        }
      }
      try {
        gateway.connect(methods, capabilities = caps)
        gateway.request("users.self")
        gateway.awaitWire()
        reply(visible, "no-profile")
        gateway.await { notice() != null }
        assertNotNull(notice()?.actions?.single()?.remoteInputs)
        viewer = "one"
        gateway.connect(methods, capabilities = caps)
        gateway.await { runtime.chat.reactionViewerId.value == "one" }
        reply(hidden, "hidden")
        reply("agent:main:excluded", "excluded")
        reply(visible, "visible")
        gateway.await { notificationManager().activeNotifications.any { it.notification.actions.size == 2 } }
        assertEquals(1, notificationManager().activeNotifications.size)
        failList = true
        reply(visible, "no-list")
        gateway.await { notice()?.actions?.size == 1 }
        assertNotNull(notice()?.actions?.single()?.remoteInputs)
        viewer = "two"
        gateway.connect(methods, capabilities = caps)
        gateway.await { runtime.chat.reactionViewerId.value == "two" && notificationManager().activeNotifications.isEmpty() }
        reply(visible, "another")
        gateway.await { notificationManager().activeNotifications.size == 1 }
        gateway.connect(methods, endpoint = gateway.addGateway(), capabilities = caps)
        gateway.await { notificationManager().activeNotifications.isEmpty() }
      } finally {
        gateway.close()
      }
    }

  @Test
  fun disconnectDuringFactsLookupPostsReplyOnlyWhileGatewayOrViewerChangeStaysSilent() =
    runBlocking {
      shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
      val runtime = NodeRuntime(context, SecurePrefs(context, context.getSharedPreferences("reply-lookup-race", Context.MODE_PRIVATE)), initialForeground = false, initialReconnectSuppressed = true)
      val gateway = NodeRuntimeGatewayTestFixture(runtime)
      val methods = setOf("agents.list", "users.self", "sessions.list", "sessions.patch")
      val caps = setOf(SESSION_UNREAD_ACK_CAPABILITY)
      var viewer = "one"
      val visible = "agent:main:visible"
      var lookupStarted = kotlinx.coroutines.CompletableDeferred<Unit>()
      var releaseLookup = kotlinx.coroutines.CompletableDeferred<Unit>()

      fun reply(run: String) {
        runtime.chat.handleGatewayEvent("chat", chatTerminalPayload(visible, run, seq = 1, assistantText = run))
      }
      gateway.respond = { request ->
        when (request.method) {
          "users.self" -> {
            """{"profile":{"id":"$viewer"}}"""
          }

          "sessions.list" -> {
            // The policy lookup answers first; only the facts lookup of an allowed reply waits.
            if ("archived" in request.params) {
              lookupStarted.complete(Unit)
              releaseLookup.await()
            }
            """{"sessions":[{"key":"$visible","sessionId":"v","hiddenFromInvolvingMe":false,"updatedAt":42,"unread":true}]}"""
          }

          else -> {
            null
          }
        }
      }
      try {
        gateway.connect(methods, capabilities = caps)
        gateway.await { runtime.chat.reactionViewerId.value == "one" }
        reply("drop-mid-lookup")
        lookupStarted.await()
        runtime.disconnect()
        releaseLookup.complete(Unit)
        gateway.await { notificationManager().activeNotifications.size == 1 }
        val posted = notificationManager().activeNotifications.single().notification
        assertEquals(1, posted.actions.size)
        assertNotNull(posted.actions.single().remoteInputs)

        ConversationReplyNotifier.resetForTesting()
        notificationManager().cancelAll()
        lookupStarted = kotlinx.coroutines.CompletableDeferred()
        releaseLookup = kotlinx.coroutines.CompletableDeferred()
        gateway.connect(methods, capabilities = caps)
        gateway.await { runtime.chat.reactionViewerId.value == "one" }
        reply("viewer-switch-mid-lookup")
        lookupStarted.await()
        viewer = "two"
        gateway.connect(methods, capabilities = caps)
        gateway.await { runtime.chat.reactionViewerId.value == "two" }
        releaseLookup.complete(Unit)
        gateway.awaitWire()
        assertTrue(notificationManager().activeNotifications.isEmpty())
      } finally {
        releaseLookup.complete(Unit)
        gateway.close()
      }
    }

  @Test
  fun privateHistoryKeepsOnlyLastFiveRunsAndClearsOnOpen() {
    for (i in 1..6) postAssistantReply(target.copy(runId = "run-$i"), "Private $i")
    val notice = postAssistantReply(target.copy(runId = "run-6"), "Edited")
    assertEquals(listOf("Private 2", "Private 3", "Private 4", "Private 5", "Edited"), messagingStyle(notice).messages.map { it.text.toString() })
    assertFalse(notice.publicVersion.extras.containsKey(Notification.EXTRA_MESSAGES))
    ConversationReplyNotifier(context).cancel(target.toComposerOwner())
    assertEquals(
      "Fresh",
      messagingStyle(postAssistantReply(target, "Fresh"))
        .messages
        .single()
        .text
        .toString(),
    )
  }

  @Test
  fun assistantReplyBuildsPrivateConversationNotificationWithRemoteInput() {
    val notification = postAssistantReply(target, "The task is complete.")
    val action = notification.actions.single()

    assertEquals(Notification.CATEGORY_MESSAGE, notification.category)
    assertEquals(Notification.VISIBILITY_PRIVATE, notification.visibility)
    assertEquals(target.shortcutId, notification.shortcutId)
    assertNotNull(notification.publicVersion)
    assertEquals(Notification.VISIBILITY_PUBLIC, notification.publicVersion.visibility)
    assertEquals(1, notification.actions.size)
    assertEquals("Reply", action.title.toString())
    assertEquals(1, action.remoteInputs.size)
  }

  @Test
  fun chatNotificationUsesMonochromeIconOnPrivateAndLockScreenVersions() {
    val notification = postAssistantReply(target, "Synthetic reply")

    assertEquals(R.drawable.ic_notification, notification.smallIcon.resId)
    assertEquals(R.drawable.ic_notification, notification.publicVersion.smallIcon.resId)
  }

  @Test
  fun chatNotificationNamesItsChatAndAgentOnlyWhenUnlocked() {
    shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
    val notifier = ConversationReplyNotifier(context)
    val travel = target.copy(sessionKey = "agent:main:travel")
    val session = ChatSessionEntry(key = travel.sessionKey, updatedAtMs = null, label = "Trip plans")

    assertTrue(notifier.show(travel.toComposerOwner(), travel.runId, "Private itinerary", session, agentDisplayName = " Arlona "))

    val notification = notificationFor(travel)
    assertEquals("Trip plans", conversationTitle(notification))
    assertEquals("Arlona", senderName(notification))
    assertRedacted(notification.publicVersion)

    assertTrue(notifier.completeReply(replyFrom(notification), "Continue", ConversationNotificationReplyOutcome.Admitted) { true })
    val outcome = notificationFor(travel)
    assertEquals("Trip plans", outcome.extras.getCharSequence(Notification.EXTRA_TITLE).toString())
    assertRedacted(outcome.publicVersion)
  }

  @Test
  fun chatNotificationFallsBackWhenMetadataIsMissing() {
    shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
    val notifier = ConversationReplyNotifier(context)
    val unnamed = target.copy(sessionKey = "agent:main:unnamed")
    val agentOnly = target.copy(sessionKey = "agent:main:agent-only")

    assertTrue(notifier.show(unnamed.toComposerOwner(), unnamed.runId, "Synthetic reply", agentDisplayName = " "))
    assertTrue(notifier.show(agentOnly.toComposerOwner(), agentOnly.runId, "Synthetic reply", agentDisplayName = "Arlona"))
    val home = postAssistantReply(target, "Synthetic reply")

    assertEquals("OpenClaw", conversationTitle(notificationFor(unnamed)))
    assertEquals("OpenClaw", senderName(notificationFor(unnamed)))
    assertEquals("Arlona", conversationTitle(notificationFor(agentOnly)))
    assertEquals("Arlona", senderName(notificationFor(agentOnly)))
    assertEquals("Main thread", conversationTitle(home))
  }

  @Test
  fun chatChannelsShareOneGroupAndUpgradeTheExistingRepliesChannel() {
    val manager = notificationManager()
    // Android keeps an existing channel's visibility, so start from the one earlier releases created.
    manager.createNotificationChannel(
      NotificationChannel("openclaw.chat.replies", "Chat", NotificationManager.IMPORTANCE_HIGH).apply {
        lockscreenVisibility = Notification.VISIBILITY_PRIVATE
        setShowBadge(true)
      },
    )

    val notification = postAssistantReply(target, "Synthetic reply")

    assertEquals("openclaw.chat.replies", notification.channelId)
    assertEquals("Chats", manager.getNotificationChannelGroup("openclaw.chat.group").name.toString())
    for ((id, name) in mapOf("openclaw.chat.replies" to "Agent replies", "openclaw.chat.attention" to "Approvals & questions")) {
      val channel = manager.getNotificationChannel(id)
      assertEquals(name, channel.name.toString())
      assertEquals("openclaw.chat.group", channel.group)
      assertEquals(NotificationManager.IMPORTANCE_HIGH, channel.importance)
      assertEquals(Notification.VISIBILITY_PRIVATE, channel.lockscreenVisibility)
      assertTrue(channel.canShowBadge())
    }
    assertTrue(manager.getNotificationChannel("openclaw.chat.attention").shouldVibrate())
  }

  @Test
  fun cancelClearsOnlyItsConversationAndRetiresThePublication() {
    val notifier = ConversationReplyNotifier(context)
    val others =
      listOf(
        target.copy(gatewayStableId = "gateway-b"),
        target.copy(agentId = "other"),
        target.copy(sessionKey = "agent:main:other"),
      )
    val reply = replyFrom(postAssistantReply(target, "Synthetic reply"))
    others.forEach { assertTrue(notifier.show(it.toComposerOwner(), it.runId, "Unrelated reply")) }

    notifier.cancel(target.toComposerOwner()) { false }
    assertTrue(isPosted(target))
    notifier.cancel(target.toComposerOwner())

    assertFalse(isPosted(target))
    assertTrue(shadowOf(requireNotNull(reply.generation)).isCanceled)
    for (outcome in ConversationNotificationReplyOutcome.entries) {
      assertFalse(notifier.completeReply(reply, "Continue", outcome) { true })
    }
    assertFalse(isPosted(target))
    for (other in others) {
      val otherReply = replyFrom(notificationFor(other))
      assertFalse(shadowOf(requireNotNull(otherReply.generation)).isCanceled)
      assertTrue(notifier.completeReply(otherReply, "Continue", ConversationNotificationReplyOutcome.Admitted) { true })
    }
  }

  @Test
  fun openingConversationCannotDiscardTheTextOfAnInFlightReply() {
    val notifier = ConversationReplyNotifier(context)
    val reply = replyFrom(postAssistantReply(target, "Synthetic reply"))

    notifier.beginReply(target)
    ConversationReplyNotifier(context).cancel(target.toComposerOwner())
    assertTrue(notifier.completeReply(reply, "Keep this submitted reply", ConversationNotificationReplyOutcome.NotAdmitted) { true })
    notifier.endReply(reply, ConversationNotificationReplyOutcome.NotAdmitted)

    assertTrue(expandedText().contains("Keep this submitted reply"))
    notifier.cancel(target.toComposerOwner())
    assertFalse(isPosted(target))
  }

  @Test
  fun deferredCancelRunsOnceTheLastOverlappingReplyIsAdmitted() {
    val notifier = ConversationReplyNotifier(context)
    val reply = replyFrom(postAssistantReply(target, "Synthetic reply"))
    repeat(2) { notifier.beginReply(target) }
    notifier.cancel(target.toComposerOwner())

    assertTrue(notifier.completeReply(reply, "Continue", ConversationNotificationReplyOutcome.Admitted) { true })
    notifier.endReply(reply, ConversationNotificationReplyOutcome.Admitted)
    assertTrue(isPosted(target))
    notifier.endReply(reply, ConversationNotificationReplyOutcome.Admitted)

    assertFalse(isPosted(target))
    assertTrue(shadowOf(requireNotNull(reply.generation)).isCanceled)
  }

  @Test
  fun deferredCancelKeepsTheTextOfAnUnsentReply() {
    val notifier = ConversationReplyNotifier(context)
    for (outcome in listOf(ConversationNotificationReplyOutcome.NotAdmitted, ConversationNotificationReplyOutcome.Unknown)) {
      val reply = replyFrom(postAssistantReply(target, "Synthetic reply"))
      notifier.beginReply(target)
      notifier.cancel(target.toComposerOwner())
      assertTrue(notifier.completeReply(reply, "Keep this submitted reply", outcome) { true })
      notifier.endReply(reply, outcome)

      assertTrue(expandedText().contains("Keep this submitted reply"))
    }
  }

  @Test
  fun deferredCancelSkipsNewerRepliesAndClosedConversations() {
    val notifier = ConversationReplyNotifier(context)
    val replaced = replyFrom(postAssistantReply(target, "Earlier assistant reply"))
    notifier.beginReply(target)
    notifier.cancel(target.toComposerOwner())
    val newer = replyFrom(postAssistantReply(target.copy(runId = "run-43"), "Newer assistant reply"))
    notifier.endReply(replaced, ConversationNotificationReplyOutcome.Admitted)
    assertEquals("Newer assistant reply", currentNotification().extras.getCharSequence(Notification.EXTRA_TEXT).toString())

    var open = true
    notifier.beginReply(newer.target)
    notifier.cancel(target.toComposerOwner()) { open }
    open = false
    notifier.endReply(newer, ConversationNotificationReplyOutcome.Admitted)
    assertTrue(isPosted(target))
  }

  @Test
  fun failureOfAnOlderReplyDoesNotKeepTheNewerNoticeThatWasRead() {
    val notifier = ConversationReplyNotifier(context)
    val older = replyFrom(postAssistantReply(target, "Earlier assistant reply"))
    notifier.beginReply(target)
    postAssistantReply(target.copy(runId = "run-43"), "Newer assistant reply")
    notifier.cancel(target.toComposerOwner())
    notifier.endReply(older, ConversationNotificationReplyOutcome.NotAdmitted)

    assertFalse(isPosted(target))
  }

  @Test
  fun receiverHoldsTheNoticeBeforeItsReplyIsDispatched() {
    val app = RuntimeEnvironment.getApplication() as NodeApp
    val scheduler = TestCoroutineScheduler()
    val originalScope = ReflectionHelpers.getField<CoroutineScope>(app, "runtimeScope")
    val notification = postAssistantReply(target, "Synthetic reply")
    try {
      ReflectionHelpers.setField(app, "runtimeScope", CoroutineScope(StandardTestDispatcher(scheduler)))
      sendInlineReply(notification)
      ConversationReplyNotifier(context).cancel(target.toComposerOwner())
      assertTrue(isPosted(target))

      NodeForegroundService.stop(app)
      scheduler.advanceUntilIdle()
      assertTrue("A Reply that never settled keeps its notice", isPosted(target))
      ConversationReplyNotifier(context).cancel(target.toComposerOwner())
      assertFalse(isPosted(target))
    } finally {
      ReflectionHelpers.setField(app, "runtimeScope", originalScope)
    }
  }

  @Test
  fun receiverReleasesTheNoticeWhenDispatchFails() {
    val app = RuntimeEnvironment.getApplication() as NodeApp
    val originalScope = ReflectionHelpers.getField<CoroutineScope>(app, "runtimeScope")
    val notification = postAssistantReply(target, "Synthetic reply")
    try {
      ReflectionHelpers.setField(app, "runtimeScope", null)
      assertTrue(runCatching { sendInlineReply(notification) }.isFailure)
    } finally {
      ReflectionHelpers.setField(app, "runtimeScope", originalScope)
    }

    assertTrue(isPosted(target))
    ConversationReplyNotifier(context).cancel(target.toComposerOwner())
    assertFalse(isPosted(target))
  }

  @Test
  fun replyFinishingAfterConversationOpenedIsNotPosted() {
    shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)

    assertFalse(ConversationReplyNotifier(context).show(target.toComposerOwner(), target.runId, "Synthetic reply", isCurrent = { false }))
    assertFalse(isPosted(target))
  }

  @Test
  fun onlyTheVisibleChatClearsItsNotification() =
    runBlocking {
      shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
      val prefs = SecurePrefs(context, context.getSharedPreferences("auto-clear-test", Context.MODE_PRIVATE))
      val runtime = NodeRuntime(context, prefs, initialForeground = false, initialReconnectSuppressed = true)
      val gateway = NodeRuntimeGatewayTestFixture(runtime)
      gateway.respond = {
        if (it.method == "agents.list") """{"defaultId":"main","mainKey":"main","agents":[{"id":"main","name":"Arlona"}]}""" else null
      }

      fun targetFor(name: String) = ConversationNotificationTarget(gateway.endpoint.stableId, "main", "agent:main:$name", "run-$name")

      fun reply(target: ConversationNotificationTarget) = runtime.chat.handleGatewayEvent("chat", chatTerminalPayload(target.sessionKey, target.runId, seq = 1, assistantText = "Done"))
      val trip = targetFor("travel")
      val garden = targetFor("garden")
      val recipes = targetFor("recipes")
      val foreign = trip.copy(gatewayStableId = "another-gateway")

      try {
        gateway.connect()
        gateway.await { runtime.gatewayAgents.value.any { it.name == "Arlona" } && runtime.chatNotificationSettings.value != null }
        runtime.switchChatSession(trip.sessionKey, "main")
        listOf(trip, garden, recipes).forEach(::reply)
        gateway.await { listOf(trip, garden, recipes).all(::isPosted) }
        assertTrue(ConversationReplyNotifier(context).show(foreign.toComposerOwner(), foreign.runId, "Another Gateway"))
        assertEquals("Arlona", senderName(notificationFor(trip)))

        runtime.switchChatSession(garden.sessionKey, "main")
        runtime.switchChatSession(trip.sessionKey, "main")
        assertTrue(listOf(trip, garden, recipes, foreign).all(::isPosted))

        runtime.setForeground(true)
        runtime.switchChatSession(recipes.sessionKey, "main")
        delay(200)
        assertTrue("Another tab is not the chat", listOf(trip, garden, recipes, foreign).all(::isPosted))

        runtime.setChatVisible(true)
        gateway.await { !isPosted(recipes) }
        assertTrue(listOf(trip, garden, foreign).all(::isPosted))

        runtime.switchChatSession(garden.sessionKey, "main")
        gateway.await { !isPosted(garden) }
        assertTrue(listOf(trip, foreign).all(::isPosted))

        runtime.setChatVisible(false)
        runtime.switchChatSession(trip.sessionKey, "main")
        delay(200)
        assertTrue(listOf(trip, foreign).all(::isPosted))
      } finally {
        gateway.close()
      }
    }

  @Test
  fun oldReplyOutcomeDoesNotReplaceNewerConversationNotification() {
    for (outcome in listOf(ConversationNotificationReplyOutcome.Admitted, ConversationNotificationReplyOutcome.NotAdmitted)) {
      val reply = replyFrom(postAssistantReply(target, "Earlier assistant reply"))
      val newer = postAssistantReply(target.copy(runId = "run-43"), "Newer assistant reply")

      assertFalse(ConversationReplyNotifier(context).completeReply(reply, "Continue", outcome) { true })

      val retained = currentNotification()
      assertEquals(newer.contentIntent, retained.contentIntent)
      assertEquals("Newer assistant reply", retained.extras.getCharSequence(Notification.EXTRA_TEXT).toString())
    }
  }

  @Test
  fun sameRunRepostRetiresEveryOldReplyOutcomeAcrossNotifierInstances() {
    for (outcome in ConversationNotificationReplyOutcome.entries) {
      val oldReply = replyFrom(postAssistantReply(target, "Earlier assistant reply"))
      val newReply = replyFrom(postAssistantReply(target, "Newer assistant reply"))

      assertFalse(ConversationReplyNotifier(context).completeReply(oldReply, "Continue", outcome) { true })
      assertEquals("Newer assistant reply", currentNotification().extras.getCharSequence(Notification.EXTRA_TEXT).toString())
      assertTrue(ConversationReplyNotifier(context).completeReply(newReply, "Continue", ConversationNotificationReplyOutcome.Admitted) { true })
      assertEquals("Reply queued", currentNotification().extras.getCharSequence(Notification.EXTRA_TEXT).toString())
    }
  }

  @Test
  fun sameRunRepostDoesNotUpgradeRetainedReplyActionPublication() {
    for (outcome in ConversationNotificationReplyOutcome.entries) {
      val retainedAction = postAssistantReply(target, "Earlier assistant reply").actions.single().actionIntent
      val newer = postAssistantReply(target, "Newer assistant reply")

      assertFalse("Reposting must not revoke an older holder's ability to submit its reply", shadowOf(retainedAction).isCanceled)
      // Read after repost: UPDATE_CURRENT changes extras on the token held by the old notice.
      val delivered = Intent(shadowOf(retainedAction).savedIntent)
      val oldReply = requireNotNull(parseConversationNotificationReplyIntent(delivered))
      assertEquals(target, oldReply.target)
      assertFalse(ConversationReplyNotifier(context).completeReply(oldReply, "Continue", outcome) { true })
      assertEquals("Newer assistant reply", currentNotification().extras.getCharSequence(Notification.EXTRA_TEXT).toString())

      val currentReply = replyFrom(newer)
      assertTrue(ConversationReplyNotifier(context).completeReply(currentReply, "Continue", ConversationNotificationReplyOutcome.Admitted) { true })
      assertEquals("Reply queued", currentNotification().extras.getCharSequence(Notification.EXTRA_TEXT).toString())
    }
  }

  @Test
  fun replyGenerationSurvivesIntentParcelReconstruction() {
    val notification = postAssistantReply(target, "Synthetic reply")
    val original = shadowOf(notification.actions.single().actionIntent).savedIntent
    val parcel = Parcel.obtain()
    val delivered =
      try {
        original.writeToParcel(parcel, 0)
        parcel.setDataPosition(0)
        Intent.CREATOR.createFromParcel(parcel)
      } finally {
        parcel.recycle()
      }
    val reply = requireNotNull(parseConversationNotificationReplyIntent(delivered))

    assertEquals(target, reply.target)
    assertTrue(ConversationReplyNotifier(context).completeReply(reply, "Continue", ConversationNotificationReplyOutcome.Admitted) { true })
    assertEquals(notification.contentIntent, currentNotification().contentIntent)
    assertEquals("Reply queued", currentNotification().extras.getCharSequence(Notification.EXTRA_TEXT).toString())
  }

  @Test
  fun replyFillInCannotReplaceCreatorTargetOrGeneration() {
    val original = postAssistantReply(target, "Earlier assistant reply")
    val pendingReply = shadowOf(original.actions.single().actionIntent)
    val originalIntent = pendingReply.savedIntent
    val originalReply = requireNotNull(parseConversationNotificationReplyIntent(originalIntent))
    val newer = postAssistantReply(target.copy(runId = "run-43"), "Newer assistant reply")
    val newerIntent = shadowOf(newer.actions.single().actionIntent).savedIntent
    val newerReply = requireNotNull(parseConversationNotificationReplyIntent(newerIntent))
    val delivered =
      Intent(originalIntent).apply {
        fillIn(
          Intent().setData(newerIntent.data).putExtra("ai.openclaw.app.extra.CONVERSATION_PUBLICATION_GENERATION", newerReply.generation),
          pendingReply.flags,
        )
      }
    val reply = requireNotNull(parseConversationNotificationReplyIntent(delivered))

    assertEquals(target, reply.target)
    assertEquals(originalReply.generation, reply.generation)
    assertFalse(ConversationReplyNotifier(context).completeReply(reply, "Continue", ConversationNotificationReplyOutcome.Admitted) { true })
    assertEquals(newer.contentIntent, currentNotification().contentIntent)
  }

  @Test
  fun unknownReplyKeepsPrivateSubmittedTextAndOnlyOffersConversationCheck() {
    val original = postAssistantReply(target, "Synthetic reply")
    val reply = replyFrom(original)

    assertTrue(ConversationReplyNotifier(context).completeReply(reply, "Keep this submitted reply", ConversationNotificationReplyOutcome.Unknown) { true })

    val notification = currentNotification()
    assertEquals(Notification.VISIBILITY_PRIVATE, notification.visibility)
    assertEquals("Reply status is unknown. Open the conversation before sending again.", notification.extras.getCharSequence(Notification.EXTRA_TEXT).toString())
    assertTrue(
      notification.extras
        .getCharSequence(Notification.EXTRA_BIG_TEXT)
        .toString()
        .contains("Keep this submitted reply"),
    )
    assertEquals(original.contentIntent, notification.contentIntent)
    assertEquals(
      "Open conversation",
      notification.actions
        .single()
        .title
        .toString(),
    )
    assertTrue(
      notification.actions
        .single()
        .remoteInputs
        .isNullOrEmpty(),
    )
    assertEquals(Notification.VISIBILITY_PUBLIC, notification.publicVersion.visibility)
    assertEquals(
      "Chat",
      notification.publicVersion.extras
        .getCharSequence(Notification.EXTRA_TEXT)
        .toString(),
    )
    assertNull(notification.publicVersion.extras.getCharSequence(Notification.EXTRA_BIG_TEXT))
  }

  @Test
  fun retiredServiceIntentCannotPublishAnyReplyOutcome() {
    for (outcome in ConversationNotificationReplyOutcome.entries) {
      val original = postAssistantReply(target, "Synthetic reply")
      val reply = replyFrom(original)

      assertFalse(ConversationReplyNotifier(context).completeReply(reply, "Continue", outcome) { false })
      assertEquals("Synthetic reply", currentNotification().extras.getCharSequence(Notification.EXTRA_TEXT).toString())
      assertTrue(ConversationReplyNotifier(context).completeReply(reply, "Continue", ConversationNotificationReplyOutcome.Admitted) { true })
    }
  }

  @Test
  @Config(sdk = [31])
  fun preTiramisuPostsWithoutRuntimeNotificationPermission() {
    shadowOf(RuntimeEnvironment.getApplication()).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)

    assertTrue(ConversationReplyNotifier(context).show(target.toComposerOwner(), target.runId, "Synthetic reply"))
    assertEquals("Synthetic reply", currentNotification().extras.getCharSequence(Notification.EXTRA_TEXT).toString())
  }

  @Test
  fun deniedNotificationPermissionDoesNotRetireExistingPublication() {
    val reply = replyFrom(postAssistantReply(target, "Synthetic reply"))
    shadowOf(RuntimeEnvironment.getApplication()).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)

    assertFalse(ConversationReplyNotifier(context).show(target.toComposerOwner(), "run-43", "Blocked reply"))
    assertFalse(ConversationReplyNotifier(context).completeReply(reply, "Continue", ConversationNotificationReplyOutcome.Admitted) { true })
    assertEquals("Synthetic reply", currentNotification().extras.getCharSequence(Notification.EXTRA_TEXT).toString())
    shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
    assertTrue(ConversationReplyNotifier(context).completeReply(reply, "Continue", ConversationNotificationReplyOutcome.Admitted) { true })
    assertEquals("Reply queued", currentNotification().extras.getCharSequence(Notification.EXTRA_TEXT).toString())
  }

  @Test
  fun replyOutcomeCanRenotifyAfterOriginalNotificationWasDismissed() {
    for (outcome in listOf(ConversationNotificationReplyOutcome.Unknown, ConversationNotificationReplyOutcome.Admitted)) {
      val reply = replyFrom(postAssistantReply(target, "Synthetic reply"))
      val original = notificationManager().activeNotifications.single { it.tag == target.notificationTag }
      notificationManager().cancel(original.tag, original.id)

      assertTrue(ConversationReplyNotifier(context).completeReply(reply, "Keep this submitted reply", outcome) { true })
      val notification = currentNotification()
      assertEquals(
        "Open conversation",
        notification.actions
          .single()
          .title
          .toString(),
      )
      assertNotNull(notification.group)
      assertEquals(0, notification.flags and Notification.FLAG_GROUP_SUMMARY)
      assertEquals(
        if (outcome == ConversationNotificationReplyOutcome.Admitted) Notification.GROUP_ALERT_SUMMARY else Notification.GROUP_ALERT_ALL,
        notification.groupAlertBehavior,
      )
    }
  }

  @Test
  fun missingGenerationKeepsTargetButCannotClaimNotificationEffects() {
    val legacyIntent =
      conversationNotificationReplyIntent(context, target)
        .setData(Uri.parse("openclaw://conversation-notification/reply/${target.intentIdentityDigest}"))
    val legacyReply = requireNotNull(parseConversationNotificationReplyIntent(legacyIntent))
    postAssistantReply(target.copy(runId = "run-43"), "Newer assistant reply")

    assertEquals(target, legacyReply.target)
    assertNull(legacyReply.generation)
    assertFalse(ConversationReplyNotifier(context).completeReply(legacyReply, "Continue", ConversationNotificationReplyOutcome.Unknown) { true })
    assertEquals("Newer assistant reply", currentNotification().extras.getCharSequence(Notification.EXTRA_TEXT).toString())
  }

  @Test
  fun sendFailureNotificationKeepsRemoteInputForRetry() {
    val reply = replyFrom(postAssistantReply(target, "Synthetic reply"))
    assertTrue(ConversationReplyNotifier(context).completeReply(reply, "Retry this reply", ConversationNotificationReplyOutcome.NotAdmitted) { true })
    val notification = currentNotification()
    val action = notification.actions.single()

    assertEquals(Notification.CATEGORY_MESSAGE, notification.category)
    assertEquals(Notification.VISIBILITY_PRIVATE, notification.visibility)
    assertEquals(1, notification.actions.size)
    assertEquals("Reply", action.title.toString())
    assertEquals(1, action.remoteInputs.size)
    val notice = "Could not queue message for later delivery."
    assertEquals(notice, notification.extras.getCharSequence(Notification.EXTRA_TEXT).toString())
    assertEquals("$notice\n\nRetry this reply", notification.extras.getCharSequence(Notification.EXTRA_BIG_TEXT).toString())
  }

  @Test
  fun markReadRequiresCurrentPublicationAndConfirmedReadback() =
    runBlocking {
      shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
      val notifier = ConversationReplyNotifier(context)
      val owner = target.toComposerOwner()
      var marker: Long? = null
      var unread = true
      var applyPatch = false
      var duringPatch: () -> Unit = {}
      var patches = 0
      val lease =
        GatewaySession.RequestLease(
          target.gatewayStableId,
          advertisedMethods = setOf("sessions.patch"),
          advertisedCapabilities = setOf(SESSION_UNREAD_ACK_CAPABILITY),
        ) { method, params, _, admit ->
          when (method) {
            "sessions.list" -> {
              assertEquals(JsonPrimitive(true), Json.parseToJsonElement(requireNotNull(params)).jsonObject["involvingMe"])
              """{"sessions":[{"key":"${target.sessionKey}","agentId":"main","sessionId":"durable","updatedAt":10,"unread":$unread,"markedUnreadAt":$marker,"hiddenFromInvolvingMe":false}]}"""
            }

            "sessions.patch" -> {
              admit { patches++ }
              assertEquals(
                Json.parseToJsonElement("""{"key":"${target.sessionKey}","agentId":"main","expectedSessionId":"durable","unread":false,"expectedMarkedUnreadAt":$marker}"""),
                Json.parseToJsonElement(requireNotNull(params)),
              )
              if (applyPatch) {
                unread = false
                marker = null
              }
              duringPatch()
              """{"ok":true,"key":"${target.sessionKey}"}"""
            }

            else -> {
              error(method)
            }
          }
        }
      val connection = NotificationConnection("viewer", lease) { true }

      suspend fun publish(): Intent {
        val facts = requireNotNull(connection.session(owner))
        assertTrue(ConversationReplyNotifier(context).show(owner, target.runId, "Private", connection = connection, facts = facts))
        val notification = currentNotification()
        assertEquals(2, notification.actions.size)
        val action = notification.actions.single { it.semanticAction == Notification.Action.SEMANTIC_ACTION_MARK_AS_READ }
        assertFalse(requireNotNull(NotificationCompat.getAction(notification, notification.actions.indexOf(action))).showsUserInterface)
        assertTrue(action.isAuthenticationRequired)
        assertTrue(action.actionIntent.isImmutable)
        assertNull(action.remoteInputs)
        return shadowOf(action.actionIntent).savedIntent
      }
      val stale = publish()
      val fresh = publish()
      assertNull(notifier.claim(stale))
      assertNull(notifier.claim(Intent(fresh).setIdentifier("forged")))
      assertNull(notifier.claim(Intent(fresh).setData(Uri.parse("openclaw://altered"))))
      assertNull(notifier.claim(Intent(fresh).apply { removeExtra("ai.openclaw.app.extra.CONVERSATION_PUBLICATION_GENERATION") }))
      assertNull(notifier.claim(Intent(fresh).putExtra("ai.openclaw.app.extra.CONVERSATION_RUN_ID", "other")))
      val claim = requireNotNull(notifier.claim(fresh))
      assertNull(notifier.claim(fresh))
      assertEquals(NotificationMarkResult.Failed, notifier.markRead(claim))
      assertTrue(isPosted(target))
      val oldMarker = requireNotNull(notifier.claim(publish()))
      marker = 21
      assertEquals(NotificationMarkResult.Superseded, notifier.markRead(oldMarker))
      assertEquals(1, patches)
      applyPatch = true
      duringPatch = { postAssistantReply(target.copy(runId = "new"), "Newer") }
      assertEquals(NotificationMarkResult.Failed, notifier.markRead(requireNotNull(notifier.claim(publish()))))
      assertTrue(isPosted(target))
      unread = true
      duringPatch = {}
      assertEquals(NotificationMarkResult.Read, notifier.markRead(requireNotNull(notifier.claim(publish()))))
      assertFalse(isPosted(target))
      assertEquals(3, patches)
    }

  private fun ConversationReplyNotifier.syncRecap(
    gatewayDataScopeLock: Any = Any(),
    leaseCurrent: () -> Boolean = { true },
    beforeNotify: () -> Unit,
  ) {
    shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
    val lease = GatewaySession.RequestLease(target.gatewayStableId, isCurrentImpl = leaseCurrent) { _, _, _, _ -> error("Unexpected request") }
    val source = NotificationConnection("viewer", lease) { synchronized(gatewayDataScopeLock) { true } }
    val owner = target.toComposerOwner()
    val facts = NotificationSession(owner, "session", markedUnreadAt = null, unread = true, lastRunId = target.runId)
    val settings = ChatNotificationSettings(ChatNotificationScope(target.gatewayStableId, source.viewer), ChatNotificationPreferences())
    assertTrue(show(owner, target.runId, "Preview", connection = source, facts = facts, settings = settings))
    var checkedPublication = false
    syncSession(source, facts.copy(activityBrief = "Recap"), settings = { settings }) {
      if (checkedPublication) beforeNotify()
      checkedPublication = true
      true
    }
  }

  @Test
  fun recapFinishesWhileAnotherThreadHoldsGatewayDataScopeLock() {
    val gatewayDataScopeLock = Any()
    val inPublication = CountDownLatch(1)
    val scopeLocked = CountDownLatch(1)
    val upgrade =
      FutureTask {
        ConversationReplyNotifier(context).syncRecap(gatewayDataScopeLock) {
          inPublication.countDown()
          check(scopeLocked.await(5, TimeUnit.SECONDS))
        }
      }
    Thread(upgrade).start()
    assertTrue(inPublication.await(5, TimeUnit.SECONDS))
    synchronized(gatewayDataScopeLock) {
      scopeLocked.countDown()
      upgrade.get(5, TimeUnit.SECONDS)
      assertEquals("Recap", postedText())
    }
  }

  @Test
  fun recapRejectsLeaseRetiredAfterConnectionCheck() {
    var current = true
    ConversationReplyNotifier(context).syncRecap(leaseCurrent = { current }) { current = false }
    assertEquals("Preview", postedText())
  }

  @Test
  fun delayedDismissCancelsRacedRecapButNotItsReplacement() {
    val notifier = ConversationReplyNotifier(context)
    lateinit var dismiss: Intent
    notifier.syncRecap {
      val posted = notificationManager().activeNotifications.single()
      dismiss = shadowOf(posted.notification.deleteIntent).savedIntent
      notificationManager().cancel(posted.tag, posted.id)
    }
    assertEquals("Recap", postedText())
    notifier.claim(dismiss)
    assertFalse(isPosted(target))
    postAssistantReply(target.copy(runId = "new"), "New reply")
    notifier.claim(dismiss)
    assertEquals("New reply", postedText())
  }

  private suspend fun NodeRuntimeGatewayTestFixture.recap(
    run: String,
    text: String = "Tests passed",
    sessionId: String = "v",
    extra: String = "",
    unread: Boolean = true,
  ) {
    val row = """{"key":"$markReadKey","sessionId":"$sessionId","lastRunId":"$run","status":"done","endedAt":20,"unread":$unread,"hiddenFromInvolvingMe":false,"activitySummary":{"state":"current","text":"$text","updatedAt":21}$extra}"""
    val payload = """{"reason":"activity-summary","sessionKey":"$markReadKey","agentId":"main","session":$row}"""
    requests.first { it.method == "connect" }.socket.send("""{"type":"event","event":"sessions.changed","payload":$payload}""")
    awaitWire()
  }

  @Test
  fun recapEditsOnlyLastMessageSilentlyAndKeepsActionsAndReadSync() =
    withMarkReadGateway { gateway, state ->
      state.unread = true
      gateway.finishReply("first")
      gateway.await { markReadActions().size == 1 }
      gateway.finishReply("second")
      gateway.await { postedText() == "second" }
      val before = notificationManager().activeNotifications.single()
      gateway.recap("first")
      gateway.recap("second", sessionId = "other")
      assertEquals("second", postedText())
      gateway.recap("second", "Tests\\npassed\\u202e")
      gateway.await { postedText() == "Tests passed" }
      val after = notificationManager().activeNotifications.single()
      assertEquals(before.tag, after.tag)
      assertEquals(before.id, after.id)
      val changed = after.notification
      assertTrue(changed.flags and Notification.FLAG_ONLY_ALERT_ONCE != 0)
      assertNotNull(changed.group)
      assertEquals(0, changed.flags and Notification.FLAG_GROUP_SUMMARY)
      assertEquals(Notification.GROUP_ALERT_SUMMARY, changed.groupAlertBehavior)
      assertEquals(before.notification.actions.map { it.actionIntent }, changed.actions.map { it.actionIntent })
      assertEquals(listOf("Reply", "Mark as read"), changed.actions.map { it.title.toString() })
      assertTrue(changed.actions[0].remoteInputs.isNotEmpty())
      assertEquals(before.notification.deleteIntent, changed.deleteIntent)
      assertEquals(before.notification.contentIntent, changed.contentIntent)
      assertRedacted(changed.publicVersion)
      val messages = messagingStyle(changed).messages
      assertEquals(listOf("first", "Tests passed"), messages.map { it.text.toString() })
      assertEquals(messagingStyle(before.notification).messages.map { it.timestamp }, messages.map { it.timestamp })
      gateway.recap("second", "Duplicate")
      assertEquals("Tests passed", postedText())
      gateway.finishReply("third")
      gateway.await { postedText() == "third" }
      assertEquals(listOf("first", "Tests passed", "third"), messagingStyle(notificationManager().activeNotifications.single().notification).messages.map { it.text.toString() })
      gateway.recap("third", unread = false)
      gateway.await { notificationManager().activeNotifications.isEmpty() }
      gateway.recap("third")
      assertTrue(notificationManager().activeNotifications.isEmpty())
    }

  @Test
  fun recapCannotRestoreADismissedNotificationOrOverridePreferences() =
    withMarkReadGateway { gateway, state ->
      state.unread = true
      gateway.finishReply("first")
      gateway.await { markReadActions().size == 1 }
      notificationManager().cancelAll()
      gateway.recap("first")
      assertTrue(notificationManager().activeNotifications.isEmpty())
      gateway.finishReply("second")
      gateway.await { markReadActions().size == 1 }
      val runtime = gateway.runtime
      val scope = requireNotNull(runtime.chatNotificationSettings.value).scope
      runtime.updateChatNotificationPreferences(scope) { it.copy(mutedSessionKeys = setOf(markReadKey)) }
      gateway.recap("second")
      assertEquals("second", postedText())
      runtime.updateChatNotificationPreferences(scope) { it.copy(mutedSessionKeys = emptySet(), compactPreviewsEnabled = false) }
      gateway.finishReply("**third**")
      gateway.await { postedText() == "**third**" }
      gateway.recap("**third**")
      assertEquals("**third**", postedText())
      runtime.updateChatNotificationPreferences(scope) { it.copy(compactPreviewsEnabled = true) }
      gateway.finishReply("fourth")
      gateway.await { postedText() == "fourth" }
      gateway.recap("fourth", extra = ""","isBackground":true""")
      assertEquals("fourth", postedText())
      gateway.finishReply("fifth")
      gateway.await { postedText() == "fifth" }
      val mark = shadowOf(markReadActions().single().actionIntent).savedIntent
      val notifier = ConversationReplyNotifier(context)
      val claimed = requireNotNull(notifier.claim(mark))
      gateway.recap("fifth")
      assertEquals("fifth", postedText())
      assertEquals(NotificationMarkResult.Read, notifier.markRead(claimed))
      gateway.recap("fifth")
      assertTrue(notificationManager().activeNotifications.isEmpty())
    }

  @Test
  fun readOnDesktopClearsOnlyAfterTheNewReplyIsRead() =
    withMarkReadGateway { gateway, state ->
      val socket = gateway.requests.first { it.method == "connect" }.socket

      suspend fun change(
        unread: Boolean,
        readAt: Long,
        id: String = "v",
        agent: String = "main",
        marker: Long? = null,
      ) {
        val row = """{"key":"$markReadKey","sessionId":"$id","unread":$unread,"markedUnreadAt":$marker,"lastReadAt":$readAt,"lastRunId":"run-1"}"""
        socket.send("""{"type":"event","event":"sessions.changed","payload":{"reason":"patch","agentId":"$agent","sessionKey":"$markReadKey","session":$row}}""")
        gateway.awaitWire()
      }
      state.lastReadAt = 10
      gateway.finishReply("run-1")
      gateway.await { markReadActions().size == 1 }
      change(false, 10)
      change(false, 30, id = "other")
      change(false, 30, agent = "other")
      change(false, 30, marker = 25)
      assertEquals("run-1", postedText())
      change(false, 30)
      gateway.await { notificationManager().activeNotifications.isEmpty() }
      assertEquals(0, state.patches)
    }

  @Test
  fun untimestampedReadRequiresAnUnreadTransitionForThisReply() =
    withMarkReadGateway { gateway, state ->
      gateway.finishReply("run-1")
      gateway.await { markReadActions().size == 1 }
      val socket = gateway.requests.first { it.method == "connect" }.socket

      suspend fun change(
        run: String,
        unread: Boolean,
      ) {
        val payload = """{"sessionKey":"$markReadKey","sessionId":"v","lastRunId":"$run","unread":$unread,"markedUnreadAt":null}"""
        socket.send("""{"type":"event","event":"sessions.changed","payload":$payload}""")
        gateway.awaitWire()
      }
      change("old", true)
      change("run-1", false)
      assertEquals("run-1", postedText())
      change("run-1", true)
      change("old", false)
      assertEquals("run-1", postedText())
      change("run-1", false)
      gateway.await { notificationManager().activeNotifications.isEmpty() }
      assertEquals(0, state.patches)
    }

  @Test
  fun alreadyReadOnAnotherDeviceNeedsNoPatchEvenAfterAnotherRun() =
    withMarkReadGateway { gateway, state ->
      state.unread = true
      gateway.finishReply("run-1")
      gateway.await { markReadActions().size == 1 }
      state.unread = false
      state.lastRunId = "run-2"
      tap(markReadActions().single().actionIntent)
      gateway.await { notificationManager().activeNotifications.isEmpty() }
      assertEquals(0, state.patches)
      shadowOf(Looper.getMainLooper()).idle()
      assertNull(ShadowToast.getLatestToast())
    }

  @Test
  fun replyThatBeatsTheUnreadUpdateStillOffersMarkAsReadAndClears() =
    withMarkReadGateway { gateway, state ->
      gateway.finishReply("run-1")
      gateway.await { markReadActions().size == 1 }

      state.updatedAt = 99
      state.unread = true
      tap(markReadActions().single().actionIntent)
      gateway.await { notificationManager().activeNotifications.isEmpty() }
      assertEquals(1, state.patches)
      assertFalse(state.unread)
      shadowOf(Looper.getMainLooper()).idle()
      assertNull(ShadowToast.getLatestToast())
    }

  @Test
  fun previousReadRunSettlesToNotifiedRunBeforeTap() =
    withMarkReadGateway { gateway, state ->
      state.lastRunId = "previous"
      state.startedAt = 10
      gateway.finishReply("run-1")
      gateway.await { notificationManager().activeNotifications.isNotEmpty() }
      val action = markReadActions().single()
      state.startedAt = 20
      state.lastRunId = "run-1"
      state.unread = true
      state.marker = 25
      tap(action.actionIntent)
      gateway.await { notificationManager().activeNotifications.isEmpty() }
      assertEquals(1, state.patches)
      assertFalse(state.unread)
      shadowOf(Looper.getMainLooper()).idle()
      assertNull(ShadowToast.getLatestToast())
    }

  @Test
  fun markReadBeforeSettlementStillSendsAcknowledgment() =
    withMarkReadGateway { gateway, state ->
      gateway.finishReply("run-1")
      gateway.await { markReadActions().size == 1 }
      tap(markReadActions().single().actionIntent)
      gateway.await { notificationManager().activeNotifications.isEmpty() }
      assertEquals(1, state.patches)
      assertNull(ShadowToast.getLatestToast())
    }

  @Test
  fun markReadAfterProcessRestartExplainsHowToRecover() =
    withMarkReadGateway { gateway, state ->
      gateway.finishReply("run-1")
      gateway.await { markReadActions().size == 1 }
      val action = markReadActions().single().actionIntent
      ConversationReplyNotifier.resetForTesting()
      tap(action)
      assertEquals("Could not mark as read. Open the chat instead.", ShadowToast.getTextOfLatestToast())
      assertEquals("run-1", postedText())
      assertEquals(0, state.patches)
    }

  @Test
  fun failedMarkAsReadSaysSoAndCanBeTriedAgain() =
    withMarkReadGateway { gateway, state ->
      gateway.finishReply("run-1")
      gateway.await { markReadActions().size == 1 }
      state.unread = true
      state.rejectPatch = true
      val action = markReadActions().single().actionIntent
      tap(action)
      gateway.await {
        shadowOf(Looper.getMainLooper()).idle()
        ShadowToast.getTextOfLatestToast() == "Could not mark as read. Open the chat instead."
      }
      assertEquals(1, notificationManager().activeNotifications.size)

      state.rejectPatch = false
      tap(action)
      gateway.await { notificationManager().activeNotifications.isEmpty() }
    }

  @Test
  fun staleTapDoesNotClearTheReplacementOrShowAnError() =
    withMarkReadGateway { gateway, state ->
      gateway.finishReply("run-1")
      gateway.await { markReadActions().size == 1 }
      val stale = markReadActions().single().actionIntent
      state.unread = true
      gateway.finishReply("run-2")
      gateway.await { postedText() == "run-2" }
      tap(stale)
      assertNull(ShadowToast.getLatestToast())
      assertEquals("run-2", postedText())
      assertEquals(0, state.patches)
    }

  @Test
  fun delayedReplyCannotOfferMarkAsReadOnceANewerReplyIsQueued() =
    withMarkReadGateway { gateway, state ->
      val lookups = Channel<CompletableDeferred<Unit>>(Channel.UNLIMITED)
      state.beforeFacts = { CompletableDeferred<Unit>().also { lookups.send(it) }.await() }
      gateway.finishReply("run-1")
      val first = lookups.receive()
      gateway.finishReply("run-2")
      first.complete(Unit)
      val second = lookups.receive()
      assertEquals("run-1", postedText())
      assertEquals(emptyList<Notification.Action>(), markReadActions())

      state.beforeFacts = {}
      second.complete(Unit)
      gateway.await { markReadActions().size == 1 }
      assertEquals("run-2", postedText())
    }

  @Test
  fun retiredMarkAsReadSilentlyDismissesWithoutTouchingForegroundReply() =
    withMarkReadGateway { gateway, state ->
      gateway.finishReply("run-1")
      gateway.await { markReadActions().size == 1 }
      gateway.runtime.setForeground(true)
      gateway.finishReply("run-2")
      gateway.awaitWire()
      val asked = state.facts
      tap(markReadActions().single().actionIntent)
      assertNull(ShadowToast.getLatestToast())
      assertTrue(notificationManager().activeNotifications.isEmpty())
      assertEquals(0, state.patches)
      gateway.awaitWire()
      assertEquals(asked, state.facts)
    }

  @Test
  fun markAsReadFailsClosedWhenTheGatewayHasANewerRun() =
    withMarkReadGateway { gateway, state ->
      state.startedAt = 10
      gateway.finishReply("run-1")
      gateway.await { markReadActions().size == 1 }
      val action = markReadActions().single().actionIntent
      state.unread = true
      // A finished newer run, then one still running, which has cleared the last run.
      listOf("run-2", null).forEach { newer ->
        ShadowToast.reset()
        state.startedAt = 20
        state.lastRunId = newer
        tap(action)
        gateway.await {
          shadowOf(Looper.getMainLooper()).idle()
          ShadowToast.getTextOfLatestToast() == "This chat has newer activity. Open it to review."
        }
        assertTrue(state.unread)
        assertEquals(0, state.patches)
        assertEquals(1, notificationManager().activeNotifications.size)
      }

      state.lastRunId = "run-1"
      tap(action)
      gateway.await { notificationManager().activeNotifications.isEmpty() }
      assertEquals(1, state.patches)
    }

  @Test
  fun replyWhoseFirstLookupAlreadyShowsANewerRunCannotMarkItRead() =
    withMarkReadGateway { gateway, state ->
      state.unread = true
      state.lastRunId = "run-B"
      state.startedAt = 20
      gateway.finishReply("run-A")
      gateway.await { notificationManager().activeNotifications.size == 1 }
      assertEquals("run-A", postedText())
      assertEquals(emptyList<Notification.Action>(), markReadActions())

      gateway.finishReply("run-B")
      gateway.await { markReadActions().size == 1 }
      assertEquals("run-B", postedText())
      assertEquals(0, state.patches)
    }

  @Test
  fun newerRunIsToldApartFromTheNotifiedRunSettling() {
    val notified = NotificationSession(target.toComposerOwner(), "s", null, null, lastRunId = null, startedAt = 10)
    assertFalse(notified.hasRunNewerThan(notified, "a"))
    assertFalse(notified.copy(lastRunId = "a", startedAt = 11).hasRunNewerThan(notified, "a"))
    assertTrue(notified.copy(lastRunId = "b").hasRunNewerThan(notified, "a"))
    assertTrue(notified.copy(startedAt = 20).hasRunNewerThan(notified, "a"))
    val other = notified.copy(lastRunId = "b")
    assertTrue(other.hasRunNewerThan(other, "a"))
    assertTrue(notified.hasRunNewerThan(notified.copy(lastRunId = "a"), "a"))
  }

  private class MarkReadGatewayState {
    @Volatile var unread = false

    @Volatile var lastRunId: String? = null

    @Volatile var startedAt: Long? = null

    @Volatile var facts = 0

    @Volatile var beforeFacts: suspend () -> Unit = {}

    @Volatile var lastReadAt: Long? = null

    @Volatile var marker: Long? = null

    @Volatile var updatedAt = 42L

    @Volatile var rejectPatch = false

    @Volatile var patches = 0
  }

  private fun withMarkReadGateway(block: suspend (NodeRuntimeGatewayTestFixture, MarkReadGatewayState) -> Unit) =
    runBlocking {
      shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
      ShadowToast.reset()
      val prefs = SecurePrefs(context, context.getSharedPreferences("mark-read-" + UUID.randomUUID(), Context.MODE_PRIVATE))
      val runtime = NodeRuntime(context, prefs, initialForeground = false, initialReconnectSuppressed = true)
      val gateway = NodeRuntimeGatewayTestFixture(runtime)
      val state = MarkReadGatewayState()
      gateway.respond = { request ->
        when (request.method) {
          "users.self" -> {
            """{"profile":{"id":"one"}}"""
          }

          "sessions.list" -> {
            if ("archived" in request.params) {
              state.facts++
              state.beforeFacts()
            }
            val lastRun = state.lastRunId?.let { "\"$it\"" }
            """{"sessions":[{"key":"$markReadKey","sessionId":"v","hiddenFromInvolvingMe":false,"updatedAt":${state.updatedAt},"unread":${state.unread},"lastRunId":$lastRun,"startedAt":${state.startedAt},"markedUnreadAt":${state.marker},"lastReadAt":${state.lastReadAt}}]}"""
          }

          "sessions.patch" -> {
            if (state.rejectPatch) throw GatewayRequestRejected(ErrorShape("UNAVAILABLE", "Unavailable"))
            assertEquals(JsonPrimitive(state.marker), request.params["expectedMarkedUnreadAt"])
            state.patches++
            state.unread = false
            state.marker = null
            """{"ok":true,"key":"$markReadKey"}"""
          }

          else -> {
            null
          }
        }
      }
      try {
        gateway.connect(setOf("agents.list", "users.self", "sessions.list", "sessions.patch"), capabilities = setOf(SESSION_UNREAD_ACK_CAPABILITY))
        gateway.await { runtime.chat.reactionViewerId.value == "one" }
        block(gateway, state)
      } finally {
        gateway.close()
      }
    }

  private val markReadKey = "agent:main:visible"

  private fun NodeRuntimeGatewayTestFixture.finishReply(run: String) = runtime.chat.handleGatewayEvent("chat", chatTerminalPayload(markReadKey, run, seq = 1, assistantText = run))

  private fun tap(action: PendingIntent) {
    action.send()
    shadowOf(Looper.getMainLooper()).idle()
  }

  private fun postedText(): String =
    notificationManager()
      .activeNotifications
      .single()
      .notification.extras
      .getCharSequence(Notification.EXTRA_TEXT)
      .toString()

  private fun markReadActions(): List<Notification.Action> =
    notificationManager()
      .activeNotifications
      .flatMap { it.notification.actions.toList() }
      .filter { it.semanticAction == Notification.Action.SEMANTIC_ACTION_MARK_AS_READ }

  @Test
  fun swipeAndReplyFeedbackClearPrivateLinesWithoutBreakingRecovery() {
    val first = postAssistantReply(target, "Earlier")
    val notifier = ConversationReplyNotifier(context)
    notifier.claim(shadowOf(first.deleteIntent).savedIntent)
    assertFalse(notifier.show(target.toComposerOwner(), target.runId, "Duplicate"))
    val second = postAssistantReply(target.copy(runId = "second"), "Second")
    assertEquals(
      "Second",
      messagingStyle(second)
        .messages
        .single()
        .text
        .toString(),
    )
    val reply = replyFrom(second)
    notifier.beginReply(reply.target)
    try {
      notifier.claim(shadowOf(second.deleteIntent).savedIntent)
      assertTrue(notifier.completeReply(reply, "Draft", ConversationNotificationReplyOutcome.NotAdmitted) { true })
    } finally {
      notifier.endReply(reply, ConversationNotificationReplyOutcome.NotAdmitted)
    }
    val latest = postAssistantReply(target.copy(runId = "third"), "Last")
    assertEquals(
      "Last",
      messagingStyle(latest)
        .messages
        .single()
        .text
        .toString(),
    )
  }

  private fun postAssistantReply(
    noticeTarget: ConversationNotificationTarget,
    text: String,
  ): Notification {
    shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
    assertTrue(ConversationReplyNotifier(context).show(noticeTarget.toComposerOwner(), noticeTarget.runId, text))
    return currentNotification()
  }

  private fun replyFrom(notification: Notification): ConversationNotificationReply = requireNotNull(parseConversationNotificationReplyIntent(shadowOf(notification.actions.single().actionIntent).savedIntent))

  private fun currentNotification(): Notification = notificationFor(target)

  private fun notificationFor(target: ConversationNotificationTarget): Notification = notificationManager().activeNotifications.single { it.tag == target.notificationTag }.notification

  private fun isPosted(target: ConversationNotificationTarget): Boolean = notificationManager().activeNotifications.any { it.tag == target.notificationTag }

  private fun messagingStyle(notification: Notification) = requireNotNull(NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(notification))

  private fun conversationTitle(notification: Notification): String = messagingStyle(notification).conversationTitle.toString()

  private fun senderName(notification: Notification): String =
    messagingStyle(notification)
      .messages
      .single()
      .person
      ?.name
      .toString()

  private fun expandedText(): String = currentNotification().extras.getCharSequence(Notification.EXTRA_BIG_TEXT).toString()

  @Suppress("DEPRECATION")
  private fun assertRedacted(public: Notification) {
    val extras = public.extras.keySet().associateWith { key -> public.extras.get(key) }
    assertEquals(
      mapOf(Notification.EXTRA_TITLE to "OpenClaw", Notification.EXTRA_TEXT to "Chat"),
      extras.filterValues { it is CharSequence }.mapValues { (_, value) -> value.toString() },
    )
    val containers = extras.filterValues { it is Bundle || it is Array<*> || it is Collection<*> || it is Person || it is PendingIntent }
    assertEquals(emptySet<String>(), containers.keys)
    assertNull(public.tickerText)
    assertNull(public.shortcutId)
    assertNull(public.locusId)
    assertNull(public.actions)
  }

  private fun sendInlineReply(notification: Notification) {
    val action = notification.actions.single()
    val results = Bundle().apply { putCharSequence(action.remoteInputs.single().resultKey, "Synthetic inline reply") }
    val fillIn = Intent().also { RemoteInput.addResultsToIntent(action.remoteInputs, it, results) }
    action.actionIntent.send(context, 0, fillIn)
    shadowOf(Looper.getMainLooper()).idle()
  }

  private fun notificationManager(): NotificationManager = context.getSystemService(NotificationManager::class.java)
}

// Robolectric 4.16.1 compares Intent filters; Android compares tokens. Its factory and parcel cache retain token objects.
@Implements(PendingIntent::class)
class ConversationNotificationPendingIntentShadow : ShadowPendingIntent() {
  @RealObject
  private lateinit var token: PendingIntent

  @Implementation
  override fun equals(other: Any?): Boolean = token === other

  @Implementation
  override fun hashCode(): Int = System.identityHashCode(token)
}
