package ai.openclaw.app

import ai.openclaw.app.chat.ChatComposerOwner
import ai.openclaw.app.chat.chatTerminalPayload
import ai.openclaw.app.gateway.ErrorShape
import ai.openclaw.app.gateway.GatewayRequestRejected
import ai.openclaw.app.gateway.Question
import ai.openclaw.app.gateway.QuestionOption
import ai.openclaw.app.gateway.QuestionRecord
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
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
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
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

private const val EXPIRES = 4_000_000_000_000L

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
        assertEquals("skip category=${category.name} reason=involvement_unverified", ShadowLog.getLogsForTag("OpenClawNotif").last().msg)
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
  fun finalReplyPostsAfterSessionChangeDuringTheFirstLookup() =
    withRuntime {
      connect()
      awaitViewer("adam")
      val answer = respond
      respond = { request ->
        if (request.isInvolvementLookup() && !request.isFactsLookup() && requests.count { it.isInvolvementLookup() && !it.isFactsLookup() } == 1) {
          request.socket.send("""{"type":"event","event":"sessions.changed","payload":{"sessionKey":"agent:main:adam","phase":"done","reason":"agent.input.settled"}}""")
        }
        answer(request)
      }

      finishReply("agent:main:adam", "settled")
      await { postedReplies() == listOf("settled") }
      assertEquals(2, requests.count { it.isInvolvementLookup() && !it.isFactsLookup() })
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
      val approved = CompletableDeferred<Unit>()
      val releaseFacts = CompletableDeferred<Unit>()
      val answer = respond
      respond = { request ->
        // An allowed reply looks up its session facts next.
        if (request.isFactsLookup()) {
          approved.complete(Unit)
          releaseFacts.await()
        }
        answer(request)
      }
      finishReply("agent:main:adam", "approved")
      withTimeout(5_000) { approved.await() }
      synchronized(publicationLock) {
        releaseFacts.complete(Unit)
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
        while (Thread.getAllStackTraces().none { (thread, stack) -> thread.state == Thread.State.BLOCKED && stack.any { it.className == ConversationReplyNotifier::class.java.name && it.methodName == "show" } }) {
          check(System.nanoTime() < deadline) { "Reply never reached publication" }
          Thread.sleep(1)
        }
        runtime.disconnect()
      }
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
        await { ShadowLog.getLogsForTag("OpenClawNotif").any { it.msg == "skip category=Reply reason=notify_failed" } }
      } finally {
        FailingNotificationManager.fail = false
      }
      finishReply("agent:main:adam", "posted")
      await { postedReplies() == listOf("posted") }
    }

  @Test
  fun allowedReplyFromAnUninvolvedChatPostsReplyOnlyUnlessIncognitoOrMutedMeanwhile() =
    withRuntime {
      connect()
      awaitViewer("adam")
      finishReply("agent:main:or", "involving-me")
      awaitReplyQueue()
      assertEquals(emptyList<String>(), postedReplies())

      choose { it.copy(sessionScope = ChatNotificationSessionScope.All) }
      finishReply("agent:main:or", "all")
      await { postedReplies() == listOf("all") }
      assertEquals(
        1,
        notifications()
          .activeNotifications
          .single()
          .notification.actions.size,
      )
      notifications().cancelAll()

      val answer = respond
      respond = { request ->
        if (request.isFactsLookup()) """{"sessions":[{"key":"agent:main:or","agentId":"main","sessionId":"s","incognito":true}]}""" else answer(request)
      }
      finishReply("agent:main:or", "incognito")
      awaitReplyQueue()
      assertEquals(emptyList<String>(), postedReplies())

      respond = { request ->
        if (request.isFactsLookup()) choose { it.copy(mutedSessionKeys = setOf("agent:main:or")) }
        answer(request)
      }
      finishReply("agent:main:or", "muted")
      awaitReplyQueue()
      assertEquals(emptyList<String>(), postedReplies())

      choose { it.copy(mutedSessionKeys = emptySet()) }
      respond = { request ->
        if (request.isFactsLookup()) """{"sessions":[]}""" else answer(request)
      }
      finishReply("agent:main:dashboard:incognito-42", "incognito-key")
      awaitReplyQueue()
      assertEquals(emptyList<String>(), postedReplies())

      respond = { request ->
        if (request.isFactsLookup()) """{"sessions":[{"key":"agent:main:or","agentId":"other","sessionId":"s","hiddenFromInvolvingMe":true}]}""" else answer(request)
      }
      finishReply("agent:main:or", "wrong-agent")
      awaitReplyQueue()
      assertEquals(emptyList<String>(), postedReplies())
    }

  @Test
  fun outsideAppChoiceSilencesRepliesButNeverApprovalsOrQuestions() =
    withRuntime {
      val alerts = connectForAttention()
      val outside = "agent:main:telegram:direct:42"
      val requests = listOf(Alert("approval", "main", outside), Alert("question", "main", outside))
      choose { ChatNotificationPreferences(sessionScope = ChatNotificationSessionScope.All) }
      finishReply(outside, "outside-off")
      finishReply("agent:main:adam", "ordinary")
      await { postedReplies() == listOf("ordinary") }
      notifications().cancelAll()
      assertEquals(requests, alerts.postedFrom(requests))

      choose { it.copy(outsideAppAlertsEnabled = true) }
      finishReply(outside, "outside-on")
      await { postedReplies() == listOf("outside-on") }
    }

  @Test
  fun workerMetadataSilencesOnlyRepliesAndKeepsTopLevelLeads() =
    withRuntime {
      val alerts = connectForAttention()
      choose { it.copy(sessionScope = ChatNotificationSessionScope.All) }
      val lead = "agent:main:dashboard:lead"
      val metadata =
        listOf(
          """"isBackground":true""",
          """"subagentRunState":"ended"""",
          """"spawnDepth":1""",
          """"parentSessionKey":"parent","sidebarRoot":false""",
          """"spawnedBy":"parent"""",
        )
      val keys = metadata.indices.map { "agent:main:dashboard:worker-$it" }
      val rows =
        (keys + lead).mapIndexed { i, key ->
          val fields = metadata.getOrNull(i) ?: """"parentSessionKey":"parent","spawnedBy":"parent","sidebarRoot":true,"isBackground":false"""
          """{"key":"$key","sessionId":"s-$i","hiddenFromInvolvingMe":false,$fields}"""
        }
      val answer = respond
      respond = { request ->
        when {
          !request.isFactsLookup() -> answer(request)
          request.params["involvingMe"] == JsonPrimitive(false) -> """{"sessions":[${rows.joinToString()}]}"""
          else -> """{"sessions":[${rows.drop(1).joinToString()}]}"""
        }
      }
      keys.forEachIndexed { i, key -> finishReply(key, "worker-$i") }
      finishReply(lead, "lead")
      awaitReplyQueue()
      assertEquals(listOf("lead"), postedReplies())
      notifications().cancelAll()
      val requests = listOf(Alert("approval", "main", keys.first()), Alert("question", "main", "agent:main:subagent:child"))
      assertEquals(requests, alerts.postedFrom(requests))
      choose { it.copy(helperWorkerAlertsEnabled = true) }
      finishReply(keys.first(), "enabled")
      awaitReplyQueue()
      assertEquals(listOf("enabled"), postedReplies())
    }

  @Test
  fun gatewayParentDoesNotSilenceOperatorChats() = checkParentedChats(cached = false)

  @Test
  fun cachedParentDoesNotSilenceOperatorChats() = checkParentedChats(cached = true)

  private fun checkParentedChats(cached: Boolean) =
    withRuntime {
      val origins = listOf("operator", "spawn")
      val rows =
        origins.joinToString { via ->
          """{"key":"agent:main:dashboard:$via","agentId":"main","sessionId":"$via","hiddenFromInvolvingMe":false,"createdVia":"$via","parentSessionKey":"agent:main:parent","spawnDepth":0,"sidebarRoot":false}"""
        }
      val answer = respond
      respond = { request ->
        when {
          request.method != "sessions.list" -> answer(request)
          cached && request.isFactsLookup() -> "{}"
          cached || request.isFactsLookup() -> """{"sessions":[$rows]}"""
          else -> answer(request)
        }
      }
      connect()
      awaitViewer("adam")
      choose { it.copy(sessionScope = ChatNotificationSessionScope.All) }
      if (cached) {
        runtime.chat.refreshSessions()
        await {
          runtime.chat.sessions.value
            .mapNotNull { it.createdVia }
            .containsAll(origins)
        }
      }
      origins.forEach { finishReply("agent:main:dashboard:$it", it) }
      awaitReplyQueue()
      assertEquals(listOf("operator"), postedReplies())
    }

  @Test
  fun onlyExactSettledReadReplyIsSkippedAtPublication() =
    withRuntime {
      connect()
      awaitViewer("adam")
      val answer = respond
      respond = { request ->
        if (request.isFactsLookup()) {
          """{"sessions":[{"key":"agent:main:adam","agentId":"main","sessionId":"s","hiddenFromInvolvingMe":false,"lastRunId":"run-read","unread":false}]}"""
        } else {
          answer(request)
        }
      }
      finishReply("agent:main:adam", "read")
      awaitReplyQueue()
      assertTrue(postedReplies().isEmpty())
      finishReply("agent:main:adam", "new")
      awaitReplyQueue()
      assertEquals(listOf("new"), postedReplies())
    }

  @Test
  fun previewsUseTheRunSummaryOrABriefUnlessTurnedOff() =
    withRuntime {
      connect()
      awaitViewer("adam")
      await { runtime.chat.reactionViewerId.value == "adam" }
      var digest = """{"runId":"run-**One**","headline":"Waiting for your approval","health":"waiting-on-user"}"""
      val answer = respond
      respond = { request ->
        if (request.isFactsLookup()) {
          """{"sessions":[{"key":"agent:main:adam","agentId":"main","sessionId":"s","hiddenFromInvolvingMe":false,"observerDigest":$digest}]}"""
        } else {
          answer(request)
        }
      }
      finishReply("agent:main:adam", "**One**")
      await { postedReplies() == listOf("Waiting for your approval") }

      digest = """{"runId":"run-**Two**","headline":"Running tests","health":"on-track"}"""
      finishReply("agent:main:adam", "**Two**")
      await { postedReplies() == listOf("Two") }

      digest = """{"runId":"run-**Two**","headline":"Older run","health":"done"}"""
      finishReply("agent:main:adam", "**Three**")
      await { postedReplies() == listOf("Three") }

      choose { it.copy(compactPreviewsEnabled = false) }
      finishReply("agent:main:adam", "**Four**")
      await { postedReplies() == listOf("**Four**") }
    }

  @Test
  fun onlyFreshMatchingRecapsReplaceCompactReplyText() =
    withRuntime {
      connect(setOf("agents.list", "users.self", "sessions.list", "sessions.activitySummary.ensure"))
      awaitViewer("adam")
      val answer = respond
      var recap = ""
      respond = { request ->
        if (request.isFactsLookup() && request.params["includeActivitySummary"] == JsonPrimitive(true)) {
          """{"sessions":[{"key":"agent:main:adam","agentId":"main","sessionId":"s","hiddenFromInvolvingMe":false,"unread":true,"status":"done","endedAt":40,$recap}]}"""
        } else {
          answer(request)
        }
      }
      val cases =
        listOf(
          """{"state":"current","updatedAt":41,"text":"Review ready"}""",
          """{"state":"stale","updatedAt":41,"text":"Old"}""",
          """{"state":"updating","updatedAt":41,"text":"Pending"}""",
          """{"state":"unavailable","updatedAt":41,"text":"Failed"}""",
          """{"state":"current","updatedAt":39,"text":"Too early"}""",
          """{"state":"current","updatedAt":41,"text":"\u0001 \t"}""",
          """{"state":"current","updatedAt":41,"text":42}""",
          "null",
        )
      cases.forEachIndexed { index, summary ->
        recap = """"lastRunId":"run-**Reply $index**","activitySummary":$summary"""
        finishReply("agent:main:adam", "**Reply $index**")
        awaitReplyQueue()
        assertEquals(listOf(if (index == 0) "Review ready" else "Reply $index"), postedReplies())
      }
      recap = """"lastRunId":"older","activitySummary":${cases.first()}"""
      finishReply("agent:main:adam", "**Latest**")
      awaitReplyQueue()
      assertEquals(listOf("Latest"), postedReplies())
    }

  @Test
  fun disconnectFallbackStaysSilentWhenChatIsMutedDuringFactsLookup() =
    withRuntime {
      connect()
      awaitViewer("adam")
      choose { it.copy(sessionScope = ChatNotificationSessionScope.All) }
      val lookupStarted = CompletableDeferred<Unit>()
      val releaseLookup = CompletableDeferred<Unit>()
      val answer = respond
      respond = { request ->
        if (request.isFactsLookup() && lookupStarted.complete(Unit)) releaseLookup.await()
        answer(request)
      }
      try {
        finishReply("agent:main:or", "muted-before-disconnect")
        withTimeout(5_000) { lookupStarted.await() }
        choose { it.copy(mutedSessionKeys = setOf("agent:main:or")) }
        runtime.disconnect()
      } finally {
        releaseLookup.complete(Unit)
      }
      awaitReplyQueue()
      assertEquals(emptyList<String>(), postedReplies())
    }

  @Test
  fun approvalAndQuestionAlertsFollowMasterCategoryAndAgentChoices() =
    withRuntime {
      val alerts = connectForAttention()
      val everyAlert =
        listOf(
          Alert("approval", "main", "agent:main:adam"),
          Alert("approval", "arlona", "agent:arlona:adam"),
          Alert("approval", "main", null),
          Alert("approval", "arlona", null),
          Alert("approval", null, null),
          Alert("question", "main", "agent:main:adam"),
          Alert("question", "arlona", "agent:arlona:adam"),
        )

      assertEquals(everyAlert, alerts.postedFrom(everyAlert))

      choose { ChatNotificationPreferences(approvalsEnabled = false) }
      assertEquals(everyAlert.filter { it.kind == "question" }, alerts.postedFrom(everyAlert))

      choose { ChatNotificationPreferences(questionsEnabled = false) }
      assertEquals(everyAlert.filter { it.kind == "approval" }, alerts.postedFrom(everyAlert))

      choose { ChatNotificationPreferences(allowedAgentIds = setOf("arlona")) }
      assertEquals(everyAlert.filter { it.agentId == "arlona" }, alerts.postedFrom(everyAlert))

      choose { ChatNotificationPreferences(enabled = false) }
      assertEquals(emptyList<Alert>(), alerts.postedFrom(everyAlert))
    }

  @Test
  fun approvalAndQuestionAlertsFollowInvolvementAndMutedChats() =
    withRuntime {
      val alerts = connectForAttention()
      val mine = listOf(Alert("approval", "main", "agent:main:adam"), Alert("question", "main", "agent:main:adam"))
      val others = listOf(Alert("approval", "main", "agent:main:or"), Alert("question", "main", "agent:main:or"))

      assertEquals(mine, alerts.postedFrom(mine + others))

      choose { ChatNotificationPreferences(sessionScope = ChatNotificationSessionScope.All) }
      assertEquals(mine + others, alerts.postedFrom(mine + others))

      choose { ChatNotificationPreferences(sessionScope = ChatNotificationSessionScope.All, mutedSessionKeys = setOf("agent:main:adam")) }
      assertEquals(others, alerts.postedFrom(mine + others))
    }

  @Test
  fun onlyTheVisibleChatClearsItsApprovalsAndQuestions() =
    withRuntime {
      val alerts = connectForAttention()
      choose { ChatNotificationPreferences(sessionScope = ChatNotificationSessionScope.All) }
      val mine = listOf(Alert("approval", "main", "agent:main:adam"), Alert("question", "main", "agent:main:adam"))
      val other = Alert("question", "main", "agent:main:or")
      runtime.switchChatSession("agent:main:adam", "main")
      assertEquals(mine + other, alerts.postedFrom(mine + other, clear = false))

      runtime.setForeground(true)
      runtime.switchChatSession("agent:main:or", "main")
      runtime.switchChatSession("agent:main:adam", "main")
      awaitWire()
      assertEquals(3, notifications().activeNotifications.size)

      runtime.setChatVisible(true)
      await { notifications().activeNotifications.size == 1 }
      runtime.setChatVisible(false)
      runtime.switchChatSession("agent:main:or", "main")
      awaitWire()
      assertEquals(1, notifications().activeNotifications.size)
      runtime.setChatVisible(true)
      await { notifications().activeNotifications.isEmpty() }
    }

  private data class Alert(
    val kind: String,
    val agentId: String?,
    val sessionKey: String?,
  )

  /** Sends live requests over the socket, so every alert crosses the whole path from event to notification. */
  private inner class AttentionWire(
    private val gateway: NodeRuntimeGatewayTestFixture,
  ) {
    private val requested = ConcurrentHashMap<String, Alert>()
    private var sequence = 0

    fun answer(request: GatewayWireRequest): String? =
      when (request.method) {
        "sessions.list" -> {
          val agentId = request.params["agentId"].asStringOrNull()
          """{"sessions":[{"key":"agent:$agentId:adam","agentId":"$agentId","sessionId":"s-$agentId","hiddenFromInvolvingMe":false}]}"""
        }

        "exec.approval.list" -> {
          val pending =
            requested
              .filterValues { it.kind == "approval" }
              .map { (id, alert) ->
                """{"id":"$id","urlPath":"/approve/$id","status":"pending","createdAtMs":100,"expiresAtMs":$EXPIRES,"sourceSessionKey":${alert.sessionKey.quoted()},"presentation":{"kind":"exec","commandText":"private","commandPreview":"private","warningText":null,"host":"gateway","nodeId":null,"agentId":${alert.agentId.quoted()},"allowedDecisions":["allow-once","deny"]}}"""
              }.joinToString()
          "[$pending]"
        }

        "approval.get" -> {
          val id = requireNotNull(request.params["id"].asStringOrNull())
          val alert = requested.getValue(id)
          """{"approval":{"id":"$id","urlPath":"/approve/$id","status":"pending","createdAtMs":100,"expiresAtMs":$EXPIRES,"sourceSessionKey":${alert.sessionKey.quoted()},"presentation":{"kind":"exec","commandText":"private","commandPreview":"private","warningText":null,"host":"gateway","nodeId":null,"agentId":${alert.agentId.quoted()},"allowedDecisions":["allow-once","deny"]}}}"""
        }

        "question.list" -> {
          """{"questions":[${requested.filterValues { it.kind == "question" }.map { (id, alert) -> question(id, alert) }.joinToString()}]}"""
        }

        else -> {
          null
        }
      }

    /** Returns the alerts that posted, after the runtime has decided every one of them. */
    suspend fun postedFrom(
      alerts: List<Alert>,
      clear: Boolean = true,
    ): List<Alert> {
      val socket = gateway.requests.last { it.method == "connect" }.socket
      val attention = gateway.runtime.attention
      val ids =
        alerts.associateBy { alert ->
          val id = "request-${sequence++}"
          requested[id] = alert
          val (event, payload) =
            if (alert.kind == "question") {
              "question.requested" to question(id, alert)
            } else {
              "exec.approval.requested" to """{"id":"$id","createdAtMs":100,"expiresAtMs":$EXPIRES}"""
            }
          socket.send("""{"type":"event","event":"$event","payload":$payload}""")
          id
        }
      gateway.await {
        val pending =
          gateway.runtime.execApprovalInbox.value.approvals
            .map { it.id } +
            gateway.runtime.chat.questions.value
              .map { it.record.id }
        // The monitor decides and posts in one step, so read its state under the same lock.
        pending.containsAll(ids.keys) &&
          synchronized(attention) { listOf("candidates", "checking").all { ReflectionHelpers.getField<Map<*, *>>(attention, it).isEmpty() } }
      }
      val posted = synchronized(attention) { ReflectionHelpers.getField<Map<String, AttentionTarget>>(attention, "posted").values.toList() }
      val visible = notifications().activeNotifications.map { it.tag }
      val result = ids.filterKeys { id -> posted.any { it.request.id == id && it.tag in visible } }.values.toList()
      if (clear) notifications().cancelAll()
      return result
    }

    private fun question(
      id: String,
      alert: Alert,
    ): String =
      Json.encodeToString(
        QuestionRecord(
          id = id,
          questions = listOf(Question("q", "header", "Secret question?", options = listOf(QuestionOption("one"), QuestionOption("two")), multiSelect = false, isOther = false)),
          agentId = alert.agentId,
          sessionKey = alert.sessionKey,
          createdAtMs = 100,
          expiresAtMs = EXPIRES,
          status = "pending",
        ),
      )

    private fun String?.quoted() = this?.let { "\"$it\"" } ?: "null"
  }

  private suspend fun NodeRuntimeGatewayTestFixture.connectForAttention(): AttentionWire {
    val wire = AttentionWire(this)
    val answer = respond
    respond = { request -> wire.answer(request) ?: answer(request) }
    connect(setOf("agents.list", "approval.get", "approval.resolve", "exec.approval.list", "question.list", "sessions.list"))
    awaitViewer("adam")
    await { runtime.chat.reactionViewerId.value == "adam" && !runtime.execApprovalInbox.value.refreshing }
    awaitWire()
    return wire
  }

  private fun NodeRuntimeGatewayTestFixture.choose(transform: (ChatNotificationPreferences) -> ChatNotificationPreferences) = runtime.updateChatNotificationPreferences(requireNotNull(runtime.chatNotificationSettings.value).scope, transform)

  private suspend fun NodeRuntimeGatewayTestFixture.awaitReplyQueue() = withTimeout(5_000) { ReflectionHelpers.getField<Mutex>(runtime, "replyNotificationMutex").withLock { } }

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

  private fun notifications(): NotificationManager = RuntimeEnvironment.getApplication().getSystemService(NotificationManager::class.java)

  private fun postedReplies(): List<String> =
    notifications()
      .activeNotifications
      .map {
        it.notification.extras
          .getCharSequence(Notification.EXTRA_TEXT)
          .toString()
      }

  private fun GatewayWireRequest.isInvolvementLookup() = method == "sessions.list" && "involvingMe" in params

  private fun GatewayWireRequest.isFactsLookup() = isInvolvementLookup() && "archived" in params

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
        ConversationReplyNotifier.resetForTesting()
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
