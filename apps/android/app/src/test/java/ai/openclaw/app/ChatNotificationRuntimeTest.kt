package ai.openclaw.app

import ai.openclaw.app.chat.ChatComposerOwner
import ai.openclaw.app.chat.chatTerminalPayload
import ai.openclaw.app.gateway.ErrorShape
import ai.openclaw.app.gateway.GatewayRequestRejected
import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowLog
import org.robolectric.shadows.ShadowNotificationManager
import org.robolectric.util.ReflectionHelpers
import java.util.UUID
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
class ChatNotificationRuntimeTest {
  @Volatile private var profile: String? = "adam"

  @Volatile private var profileLookupFails = false

  @Volatile private var people = """{"profiles":[{"id":"adam","mergedInto":null},{"id":"or","mergedInto":null}]}"""

  @Test
  fun sharedGatewayAlertsOnlyForChatsInvolvingTheSignedInProfile() =
    withRuntime {
      connect()
      await { runtime.chatNotificationSettings.value != null }

      assertEquals(ChatNotificationScope(endpoint.stableId, "adam"), runtime.chatNotificationSettings.value?.scope)
      ChatNotificationCategory.entries.forEach { category ->
        assertTrue(runtime.shouldNotify(category, owner("agent:main:adam")))
        assertFalse(runtime.shouldNotify(category, owner("agent:main:or")))
      }
      assertFalse(runtime.shouldNotify(ChatNotificationCategory.Reply, owner("agent:main:adam").copy(gatewayStableId = "another-gateway")))
      assertFalse(runtime.shouldNotify(ChatNotificationCategory.Reply, owner("agent:main:adam").copy(routingVerified = false)))
    }

  @Test
  fun editsApplyOnlyToTheVerifiedViewer() =
    withRuntime {
      connect()
      await { runtime.chatNotificationSettings.value != null }
      val scope = requireNotNull(runtime.chatNotificationSettings.value).scope

      runtime.updateChatNotificationPreferences(scope.copy(viewerProfileId = "or")) { it.copy(enabled = false) }
      assertTrue(runtime.shouldNotify(ChatNotificationCategory.Reply, owner("agent:main:adam")))

      runtime.updateChatNotificationPreferences(scope) { it.copy(mutedSessionKeys = setOf("agent:main:adam")) }
      assertFalse(runtime.shouldNotify(ChatNotificationCategory.Reply, owner("agent:main:adam")))

      profile = "or"
      connect()
      await {
        runtime.chatNotificationSettings.value
          ?.scope
          ?.viewerProfileId == "or"
      }
      assertEquals(ChatNotificationPreferences(), runtime.chatNotificationSettings.value?.preferences)

      profile = "adam"
      connect()
      await { runtime.chatNotificationSettings.value?.scope == scope }
      assertEquals(
        setOf("agent:main:adam"),
        runtime.chatNotificationSettings.value
          ?.preferences
          ?.mutedSessionKeys,
      )
      runtime.disconnect()
      await { runtime.chatNotificationSettings.value == null }
    }

  @Test
  fun failedProfileLookupStaysSilentThenRecovers() =
    withRuntime {
      profileLookupFails = true
      connect()
      assertFalse(runtime.shouldNotify(ChatNotificationCategory.Reply, owner("agent:main:adam")))
      assertNull(runtime.chatNotificationSettings.value)

      profileLookupFails = false
      assertTrue(runtime.shouldNotify(ChatNotificationCategory.Reply, owner("agent:main:adam")))
    }

  @Test
  fun disconnectDuringTheLookupIsSilentWithoutCancellingTheCaller() =
    withRuntime {
      connect()
      await { runtime.chatNotificationSettings.value != null }
      val lookupStarted = CompletableDeferred<Unit>()
      val releaseLookup = CompletableDeferred<Unit>()
      val answer = respond
      respond = { request ->
        if (request.method == "sessions.list" && "involvingMe" in request.params) {
          lookupStarted.complete(Unit)
          releaseLookup.await()
        }
        answer(request)
      }
      coroutineScope {
        val decision = async { runtime.shouldNotify(ChatNotificationCategory.Reply, owner("agent:main:adam")) }
        withTimeout(5_000) { lookupStarted.await() }
        runtime.disconnect()
        releaseLookup.complete(Unit)
        assertFalse(withTimeout(10_000) { decision.await() })
      }
    }

  @Test
  fun gatewayWithoutProfilesAlertsUnlessSeveralPeopleShareIt() =
    withRuntime {
      profile = null
      connect()
      assertFalse(runtime.shouldNotify(ChatNotificationCategory.Reply, owner("agent:main:or")))
      assertEquals(false, runtime.chatNotificationSettings.value?.canVerifyInvolvement)

      people = """{"profiles":[{"id":"gateway-owner","mergedInto":null}]}"""
      connect()
      assertTrue(runtime.shouldNotify(ChatNotificationCategory.Reply, owner("agent:main:adam")))
      assertEquals(ChatNotificationScope(endpoint.stableId, viewerProfileId = null), runtime.chatNotificationSettings.value?.scope)
    }

  @Test
  fun singleUserGatewayGoesSilentWhenSomeoneElseJoins() =
    withRuntime {
      profile = null
      people = """{"profiles":[{"id":"gateway-owner","mergedInto":null}]}"""
      connect()
      assertTrue(runtime.shouldNotify(ChatNotificationCategory.Reply, owner("agent:main:adam")))

      people = """{"profiles":[{"id":"gateway-owner","mergedInto":null},{"id":"or","mergedInto":null}]}"""
      assertFalse(runtime.shouldNotify(ChatNotificationCategory.Reply, owner("agent:main:adam")))
      runtime.refreshChatNotificationViewer()
      await { runtime.chatNotificationSettings.value?.canVerifyInvolvement == false }
    }

  @Test
  fun sessionChangeDuringTheLookupIsSilent() =
    withRuntime {
      connect()
      await { runtime.chatNotificationSettings.value != null }
      val answer = respond
      respond = { request ->
        if (request.isInvolvementLookup()) request.socket.send("""{"type":"event","event":"sessions.changed","payload":{"sessionKey":"agent:main:adam"}}""")
        answer(request)
      }
      assertFalse(runtime.shouldNotify(ChatNotificationCategory.Reply, owner("agent:main:adam")))

      respond = answer
      assertTrue(runtime.shouldNotify(ChatNotificationCategory.Reply, owner("agent:main:adam")))
    }

  @Test
  fun involvementIsRememberedOnlyWhileSessionChangesAreSubscribed() =
    withRuntime {
      val answer = respond
      for (subscribed in listOf(false, true)) {
        respond = { request ->
          if (request.method == "sessions.subscribe") {
            if (!subscribed) throw GatewayRequestRejected(ErrorShape("UNAVAILABLE", "Try again"))
            """{"subscribed":true}"""
          } else {
            answer(request)
          }
        }
        connect()
        // This request follows the subscription in the same startup sequence.
        val connection = requests.last { it.method == "connect" }.connection
        await { requests.any { it.method == "voicewake.get" && it.connection >= connection } }
        requests.clear()
        repeat(2) { assertTrue(runtime.shouldNotify(ChatNotificationCategory.Reply, owner("agent:main:adam"))) }
        assertEquals(if (subscribed) 1 else 2, requests.count { it.isInvolvementLookup() })
      }
    }

  @Test
  fun queuedReplyStaysSilentAfterTheProfileChangesOnTheSameConnection() =
    withRuntime {
      connect()
      await { runtime.chatNotificationSettings.value != null }
      val lookupStarted = CompletableDeferred<Unit>()
      val releaseLookup = CompletableDeferred<Unit>()
      val answer = respond
      respond = { request ->
        if (request.isInvolvementLookup() && lookupStarted.complete(Unit)) releaseLookup.await()
        answer(request)
      }
      try {
        finishReply("agent:main:adam", "first")
        withTimeout(5_000) { lookupStarted.await() }
        finishReply("agent:main:or", "queued")

        profile = "or"
        requests.last { it.method == "users.self" }.socket.send("""{"type":"event","event":"users.prefs.changed","payload":{}}""")
        awaitViewer("or")
      } finally {
        releaseLookup.complete(Unit)
      }

      assertOnlyNewReplyIsPosted()
    }

  @Test
  fun queuedReplyStaysSilentAfterReconnectingAsAnotherProfile() =
    withRuntime {
      connect()
      await { runtime.chatNotificationSettings.value != null }
      val queue = ReflectionHelpers.getField<Mutex>(runtime, "replyNotificationMutex")
      queue.lock()
      try {
        finishReply("agent:main:or", "queued")

        profile = "or"
        connect()
        awaitViewer("or")
      } finally {
        queue.unlock()
      }

      assertOnlyNewReplyIsPosted()
    }

  @Test
  fun approvedReplyIsDroppedWhenTheConnectionEndsBeforePublication() =
    withRuntime {
      connect()
      await { runtime.chatNotificationSettings.value != null }
      runtime.updateChatNotificationPreferences(requireNotNull(runtime.chatNotificationSettings.value).scope) { it.copy(sessionScope = ChatNotificationSessionScope.All) }
      val publicationLock = ReflectionHelpers.getStaticField<Any>(ConversationReplyNotifier::class.java, "publicationLock")
      val reply = Thread { finishReply("agent:main:adam", "approved") }
      synchronized(publicationLock) {
        reply.start()
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
        while (Thread.getAllStackTraces().none { (thread, stack) -> thread.state == Thread.State.BLOCKED && stack.any { it.className == ConversationReplyNotifier::class.java.name } }) {
          check(System.nanoTime() < deadline) { "Reply never reached publication" }
          Thread.sleep(1)
        }
        runtime.disconnect()
      }
      reply.join(5_000)
      ReflectionHelpers.getField<Mutex>(runtime, "replyNotificationMutex").withLock { assertEquals(emptyList<String>(), postedReplies()) }
    }

  @Test
  @Config(shadows = [FailingNotificationManager::class])
  fun failedPublicationIsLoggedAndLaterRepliesStillPost() =
    withRuntime {
      connect()
      await { runtime.chatNotificationSettings.value != null }
      FailingNotificationManager.fail = true
      try {
        finishReply("agent:main:adam", "failed")
        await { ShadowLog.getLogsForTag("OpenClawRuntime").any { it.msg == "Reply notification failed: SecurityException" } }
      } finally {
        FailingNotificationManager.fail = false
      }
      finishReply("agent:main:adam", "posted")
      await { postedReplies() == listOf("posted") }
    }

  private suspend fun NodeRuntimeGatewayTestFixture.awaitViewer(profileId: String) =
    await {
      runtime.chatNotificationSettings.value
        ?.scope
        ?.viewerProfileId == profileId
    }

  /** The reply queue is ordered, so an older alert would already be visible once this one posts. */
  private suspend fun NodeRuntimeGatewayTestFixture.assertOnlyNewReplyIsPosted() {
    val posted = mutableListOf<String>()
    withTimeout(5_000) {
      ReflectionHelpers.getField<Mutex>(runtime, "replyNotificationMutex").withLock { posted += postedReplies() }
    }
    finishReply("agent:main:or", "new")
    await { "new" in postedReplies() }
    assertEquals(emptyList<String>(), posted)
    assertEquals(listOf("new"), postedReplies())
  }

  private fun NodeRuntimeGatewayTestFixture.finishReply(
    sessionKey: String,
    text: String,
  ) = runtime.chat.handleGatewayEvent("chat", chatTerminalPayload(sessionKey, "run-$text", seq = 1, assistantText = text))

  private fun postedReplies(): List<String> =
    RuntimeEnvironment
      .getApplication()
      .getSystemService(NotificationManager::class.java)
      .activeNotifications
      .map {
        it.notification.extras
          .getCharSequence(Notification.EXTRA_TEXT)
          .toString()
      }

  private fun GatewayWireRequest.isInvolvementLookup() = method == "sessions.list" && "involvingMe" in params

  private fun NodeRuntimeGatewayTestFixture.owner(sessionKey: String) = ChatComposerOwner(gatewayStableId = endpoint.stableId, agentId = "main", sessionKey = sessionKey)

  private fun withRuntime(block: suspend NodeRuntimeGatewayTestFixture.() -> Unit) =
    runBlocking {
      val app = RuntimeEnvironment.getApplication() as NodeApp
      val prefs = SecurePrefs(app, app.getSharedPreferences("chat-notification-runtime-" + UUID.randomUUID(), Context.MODE_PRIVATE))
      shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
      val fixture = NodeRuntimeGatewayTestFixture(NodeRuntime(app, prefs, initialForeground = false, initialReconnectSuppressed = true))
      fixture.respond = { request ->
        val viewer = profile
        when (request.method) {
          "users.self" -> {
            if (profileLookupFails) throw GatewayRequestRejected(ErrorShape("UNAVAILABLE", "Try again"))
            if (viewer == null) throw GatewayRequestRejected(ErrorShape("FORBIDDEN", "users.self requires an authenticated user"))
            """{"profile":{"id":"$viewer"}}"""
          }

          "users.prefs.get" -> {
            if (viewer == null) """{"status":"no_durable_identity"}""" else """{"status":"ok","entries":{}}"""
          }

          "users.list" -> {
            people
          }

          "sessions.list" -> {
            """{"sessions":[{"key":"agent:main:$viewer","agentId":"main","hiddenFromInvolvingMe":false}]}"""
          }

          else -> {
            null
          }
        }
      }
      try {
        fixture.block()
      } finally {
        fixture.close()
      }
    }
}

@Implements(NotificationManager::class)
class FailingNotificationManager : ShadowNotificationManager() {
  @Implementation
  override fun notify(
    tag: String?,
    id: Int,
    notification: Notification?,
  ) {
    if (fail) throw SecurityException("synthetic")
    super.notify(tag, id, notification)
  }

  companion object {
    @Volatile var fail = false
  }
}
