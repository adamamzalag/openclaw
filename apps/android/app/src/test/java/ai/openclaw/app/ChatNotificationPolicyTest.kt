package ai.openclaw.app

import android.content.Context
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
class ChatNotificationPolicyTest {
  private val reply = ChatNotificationEvent(ChatNotificationCategory.Reply, agentId = "arlona", sessionKey = "agent:arlona:main")
  private val everyChat = ChatNotificationPreferences(sessionScope = ChatNotificationSessionScope.All)

  @Test
  fun eachCategoryHasItsOwnSwitchUnderTheMasterSwitch() {
    val switchedOff =
      mapOf(
        ChatNotificationCategory.Reply to everyChat.copy(repliesEnabled = false),
        ChatNotificationCategory.Approval to everyChat.copy(approvalsEnabled = false),
        ChatNotificationCategory.Question to everyChat.copy(questionsEnabled = false),
      )
    ChatNotificationCategory.entries.forEach { category ->
      val event = reply.copy(category = category)
      assertTrue(notifies(everyChat, event))
      assertFalse(notifies(everyChat.copy(enabled = false), event))
      switchedOff.forEach { (disabled, policy) -> assertEquals(category != disabled, notifies(policy, event)) }
    }
  }

  @Test
  fun agentFilterAllowsOnlyChosenAgents() {
    val onlyArlona = everyChat.copy(allowedAgentIds = setOf("arlona"))
    assertTrue(notifies(onlyArlona, reply))
    assertFalse(notifies(onlyArlona, reply.copy(agentId = "tim", sessionKey = "agent:tim:main")))
    assertFalse(notifies(onlyArlona, reply.copy(agentId = "")))
  }

  @Test
  fun muteSilencesOneChatOfOneAgent() {
    val muted = everyChat.copy(mutedSessionKeys = setOf(chatNotificationSessionKey("arlona", "global")))
    assertFalse(notifies(muted, reply.copy(sessionKey = "global")))
    assertFalse(notifies(muted, reply.copy(sessionKey = "agent:arlona:global")))
    assertTrue(notifies(muted, reply.copy(agentId = "tim", sessionKey = "global")))
    assertTrue(notifies(muted, reply))
  }

  @Test
  fun sessionQualifiedForAnotherAgentIsRejected() {
    val conflicting = listOf("agent:tim:main", " agent:tim:main", "Agent:tim:main", "agent::main", "agent:")
    ChatNotificationCategory.entries.forEach { category ->
      assertTrue(notifies(everyChat, reply.copy(category = category)))
      conflicting.forEach { assertFalse(it, notifies(everyChat, reply.copy(category = category, sessionKey = it))) }
    }
  }

  @Test
  fun outsideMessagingChatsAlertOnlyWhenChosen() {
    val outside =
      listOf(
        "agent:arlona:telegram:direct:42",
        "agent:arlona:whatsapp:default:direct:+15550001",
        "agent:arlona:discord:channel:99",
        "agent:arlona:Slack:channel:C1:thread:171.2",
        "agent:arlona:signal:group:abc",
        "agent:arlona:imessage:dm:someone",
        "agent:arlona:mattermost:channel:town",
        "agent:arlona:matrix:group:!room:example.org",
        "telegram:group:-100:topic:5",
        "agent:arlona:slack:default:channel:c01234567",
        "agent:arlona:discord:work:group:creator",
        "agent:arlona:telegram:work:dm:42",
      )
    val everywhere = everyChat.copy(outsideAppAlertsEnabled = true)
    ChatNotificationCategory.entries.forEach { category ->
      outside.forEach { key ->
        val event = reply.copy(category = category, sessionKey = key)
        assertEquals(key, category != ChatNotificationCategory.Reply, notifies(everyChat, event))
        assertTrue(key, notifies(everywhere, event))
        assertFalse(key, notifies(everywhere.copy(enabled = false), event))
        assertFalse(key, notifies(everywhere.copy(allowedAgentIds = setOf("tim")), event))
        assertFalse(key, notifies(everywhere.copy(mutedSessionKeys = setOf(chatNotificationSessionKey("arlona", key))), event))
      }
    }
    assertFalse(shouldNotifyChatEvent(ChatNotificationPreferences(outsideAppAlertsEnabled = true), reply.copy(sessionKey = outside.first()), ChatNotificationInvolvement.Unverified))
  }

  @Test
  fun workersNeedOptInForRepliesButNotRequests() {
    val enabled = everyChat.copy(helperWorkerAlertsEnabled = true)
    listOf("cron:job:run:1", "subagent:child", "heartbeat:run", "main:heartbeat", "hook:mail", "boot:1", "webhook:post", "acp:direct:1", "harness:1", "internal-session-effects:1").forEach { suffix ->
      for (key in listOf(suffix, "agent:arlona:$suffix")) {
        val worker = reply.copy(sessionKey = key)
        assertFalse(key, notifies(everyChat, worker))
        assertTrue(key, notifies(enabled, worker))
        assertTrue(key, notifies(everyChat, worker.copy(category = ChatNotificationCategory.Approval)))
        assertTrue(key, notifies(everyChat, worker.copy(category = ChatNotificationCategory.Question)))
      }
    }
  }

  @Test
  fun ordinaryChatsIgnoreTheOutsideAppChoice() {
    listOf(
      "main",
      "global",
      "agent:arlona:main",
      "agent:arlona:main:thread:7",
      "agent:arlona:dashboard:290082d9",
      "agent:arlona:webchat:direct:adam",
      "agent:arlona:direct:adam",
      "agent:arlona:app:direct:adam",
      "agent:arlona:app:default:channel:adam",
      "agent:arlona:node-0123456789ab",
      "agent:arlona:node-0123456789ab:group:42",
      "agent:arlona:node-0123456789ab:default:channel:42",
      "agent:arlona:dashboard:subagent-notes",
      "agent:arlona:telegram",
      "agent:arlona:telegram:group:",
      "agent:arlona:slack:default:channel:",
      "agent:arlona:release:notes:direct",
    ).forEach { key -> assertTrue(key, notifies(everyChat, reply.copy(sessionKey = key))) }
  }

  @Test
  fun involvingMeStaysSilentUnlessInvolvementIsProven() {
    val involvingMe = ChatNotificationPreferences()
    assertFalse(shouldNotifyChatEvent(involvingMe, reply, ChatNotificationInvolvement.Unverified))
    assertTrue(shouldNotifyChatEvent(involvingMe, reply, ChatNotificationInvolvement.Involved))
    assertTrue(shouldNotifyChatEvent(involvingMe, reply, ChatNotificationInvolvement.SingleUser))
    assertTrue(shouldNotifyChatEvent(everyChat, reply, ChatNotificationInvolvement.Unverified))
  }

  @Test
  fun profileInvolvementNeedsAFilteredRowBoundToTheViewer() =
    runBlocking {
      assertEquals(ChatNotificationInvolvement.Involved, profileInvolvement("""{"key":"agent:arlona:main","agentId":"arlona","hiddenFromInvolvingMe":false}"""))
      // A gateway that ignored involvingMe leaves the viewer-bound field out.
      assertEquals(ChatNotificationInvolvement.Unverified, profileInvolvement("""{"key":"agent:arlona:main","agentId":"arlona"}"""))
      assertEquals(ChatNotificationInvolvement.Unverified, profileInvolvement("""{"key":"agent:arlona:main","hiddenFromInvolvingMe":true}"""))
      assertEquals(ChatNotificationInvolvement.Unverified, profileInvolvement("""{"key":"agent:arlona:main","hiddenFromInvolvingMe":"false"}"""))
      assertEquals(ChatNotificationInvolvement.Unverified, profileInvolvement("""{"key":"agent:arlona:main","agentId":"tim","hiddenFromInvolvingMe":false}"""))
      assertEquals(ChatNotificationInvolvement.Unverified, profileInvolvement("""{"key":"agent:arlona:other","hiddenFromInvolvingMe":false}"""))
    }

  @Test
  fun failedInvolvementLookupIsNotProof() =
    runBlocking {
      val failing = tracker(ChatNotificationViewer.Profile("adam")) { _, _ -> error("offline") }
      assertEquals(ChatNotificationInvolvement.Unverified, failing.involvement("arlona", "agent:arlona:main"))
    }

  @Test
  fun involvementFollowsPagesAndIsProvenAgainAfterASessionChange() =
    runBlocking {
      val requests = mutableListOf<JsonObject>()
      var involved = true
      val tracker =
        tracker(ChatNotificationViewer.Profile("adam")) { method, params ->
          assertEquals("sessions.list", method)
          requests += params
          when {
            !involved -> payload("""{"sessions":[]}""")
            "offset" !in params -> payload("""{"sessions":[],"hasMore":true,"nextOffset":100}""")
            else -> payload("""{"sessions":[{"key":"agent:arlona:main","hiddenFromInvolvingMe":false}]}""")
          }
        }

      assertEquals(ChatNotificationInvolvement.Involved, tracker.involvement("arlona", "agent:arlona:main"))
      assertEquals(ChatNotificationInvolvement.Involved, tracker.involvement("arlona", "agent:arlona:main"))
      assertEquals(2, requests.size)
      assertTrue(requests.all { it["involvingMe"] == JsonPrimitive(true) && it["agentId"] == JsonPrimitive("arlona") })

      involved = false
      tracker.invalidate()
      assertEquals(ChatNotificationInvolvement.Unverified, tracker.involvement("arlona", "agent:arlona:main"))
    }

  @Test
  fun invalidatedPageIsNotRememberedAndLookupRestartsFromTheFirstPage() =
    runBlocking {
      for (invalidatedRequest in 1..2) {
        val offsets = mutableListOf<JsonPrimitive?>()
        lateinit var tracker: ChatNotificationInvolvementTracker
        tracker =
          tracker(ChatNotificationViewer.Profile("adam")) { _, params ->
            offsets += params["offset"] as? JsonPrimitive
            when {
              offsets.size < invalidatedRequest -> {
                payload("""{"sessions":[],"hasMore":true,"nextOffset":100}""")
              }

              offsets.size == invalidatedRequest -> {
                tracker.invalidate()
                payload("""{"sessions":[{"key":"main","hiddenFromInvolvingMe":false},{"key":"stale","hiddenFromInvolvingMe":false}]}""")
              }

              else -> {
                payload("""{"sessions":[{"key":"main","hiddenFromInvolvingMe":false}]}""")
              }
            }
          }

        assertEquals(ChatNotificationInvolvement.Involved, tracker.involvement("arlona", "main"))
        assertEquals(if (invalidatedRequest == 1) listOf(null, null) else listOf(null, JsonPrimitive(100), null), offsets)
        assertEquals(ChatNotificationInvolvement.Unverified, tracker.involvement("arlona", "stale"))
      }
    }

  @Test
  fun revocationDuringLookupRejectsThePreviouslyVisibleChat() =
    runBlocking {
      var requests = 0
      lateinit var tracker: ChatNotificationInvolvementTracker
      tracker =
        tracker(ChatNotificationViewer.Profile("adam")) { _, _ ->
          if (++requests == 1) tracker.invalidate()
          payload("""{"sessions":[{"key":"main","hiddenFromInvolvingMe":${requests > 1}}]}""")
        }

      assertEquals(ChatNotificationInvolvement.Unverified, tracker.involvement("arlona", "main"))
      assertEquals(2, requests)
    }

  @Test
  fun repeatedSessionChangesStopAfterThreeAttemptsWithoutProof() =
    runBlocking {
      var requests = 0
      lateinit var tracker: ChatNotificationInvolvementTracker
      tracker =
        tracker(ChatNotificationViewer.Profile("adam")) { _, _ ->
          if (++requests <= 3) tracker.invalidate()
          payload("""{"sessions":[{"key":"main","hiddenFromInvolvingMe":false}]}""")
        }

      assertEquals(ChatNotificationInvolvement.Unverified, tracker.involvement("arlona", "main"))
      assertEquals(3, requests)
    }

  @Test
  fun involvementIsLookedUpEveryTimeWithoutLiveSessionChanges() =
    runBlocking {
      var involved = true
      val tracker =
        ChatNotificationInvolvementTracker(ChatNotificationViewer.Profile("adam"), receivesSessionChanges = { false }) { _, _ ->
          payload("""{"sessions":[{"key":"agent:arlona:main","hiddenFromInvolvingMe":${!involved}}]}""")
        }
      assertEquals(ChatNotificationInvolvement.Involved, tracker.involvement("arlona", "agent:arlona:main"))
      involved = false
      assertEquals(ChatNotificationInvolvement.Unverified, tracker.involvement("arlona", "agent:arlona:main"))
    }

  @Test
  fun viewersWithoutAProfileNeedACurrentSinglePersonRoster() =
    runBlocking {
      var roster: String? = null
      for (viewer in listOf(ChatNotificationViewer.SingleUser, ChatNotificationViewer.Unidentified)) {
        val tracker =
          tracker(viewer) { method, _ ->
            assertEquals("users.list", method)
            payload(roster ?: error("offline"))
          }
        roster = """{"profiles":[{"id":"gateway-owner","mergedInto":null}]}"""
        assertEquals(ChatNotificationInvolvement.SingleUser, tracker.involvement("arlona", "agent:arlona:main"))
        for (unproven in listOf("""{"profiles":[{"id":"gateway-owner","mergedInto":null},{"id":"or","mergedInto":null}]}""", """{"profiles":[]}""", "{}", null)) {
          roster = unproven
          assertEquals(ChatNotificationInvolvement.Unverified, tracker.involvement("arlona", "agent:arlona:main"))
        }
      }
    }

  @Test
  fun onlyAValidSinglePersonRosterProvesASingleUser() =
    runBlocking {
      val noProfile = """{"status":"no_durable_identity"}"""
      assertEquals(ChatNotificationViewer.SingleUser, profilelessViewer(noProfile, """{"profiles":[{"id":"gateway-owner","mergedInto":null}]}"""))
      assertEquals(
        ChatNotificationViewer.SingleUser,
        profilelessViewer(noProfile, """{"profiles":[{"id":"adam","mergedInto":null},{"id":"old-adam","mergedInto":"adam"}]}"""),
      )
      assertEquals(
        ChatNotificationViewer.Unidentified,
        profilelessViewer(noProfile, """{"profiles":[{"id":"adam","mergedInto":null},{"id":"or","mergedInto":null}]}"""),
      )
      assertEquals(ChatNotificationViewer.Unidentified, profilelessViewer(noProfile, """{"profiles":[]}"""))
      val malformed =
        listOf(
          "{}",
          """{"profiles":{}}""",
          """{"profiles":[null]}""",
          """{"profiles":[{"mergedInto":null}]}""",
          """{"profiles":[{"id":" ","mergedInto":null}]}""",
          """{"profiles":[{"id":"adam"}]}""",
          """{"profiles":[{"id":"adam","mergedInto":null},{"id":"or","mergedInto":7}]}""",
        )
      malformed.forEach { assertNull(it, profilelessViewer(noProfile, it)) }
      assertNull(profilelessViewer("""{"status":"ok","entries":{}}""", """{"profiles":[{"id":"adam","mergedInto":null}]}"""))
    }

  @Test
  fun missingIdentityMethodsDoNotProveASingleUser() =
    runBlocking {
      assertEquals(
        ChatNotificationViewer.Unidentified,
        resolveProfilelessChatNotificationViewer(advertisesMethod = { false }) { _, _ -> error("unexpected request") },
      )
      assertEquals(
        ChatNotificationViewer.Unidentified,
        resolveProfilelessChatNotificationViewer(advertisesMethod = { it != "users.list" }) { method, _ ->
          assertEquals("users.prefs.get", method)
          payload("""{"status":"no_durable_identity"}""")
        },
      )
    }

  @Test
  fun preferencesStayWithTheirGatewayAndProfile() {
    val store = secureStore()
    val adam = ChatNotificationScope("gateway-a", "adam")
    val elsewhere = listOf(ChatNotificationScope("gateway-b", "adam"), ChatNotificationScope("gateway-a.b", "adam"))
    val others = listOf(ChatNotificationScope("gateway-a", "or"), ChatNotificationScope("gateway-a", null)) + elsewhere
    val chosen =
      ChatNotificationPreferences(
        approvalsEnabled = false,
        sessionScope = ChatNotificationSessionScope.All,
        allowedAgentIds = setOf("arlona"),
        mutedSessionKeys = setOf("agent:arlona:main"),
        outsideAppAlertsEnabled = true,
        compactPreviewsEnabled = false,
        helperWorkerAlertsEnabled = true,
      )
    prefs(store).saveChatNotificationPreferences(adam, chosen)

    val restarted = prefs(store)
    assertEquals(chosen, restarted.loadChatNotificationPreferences(adam))
    others.forEach { assertEquals(ChatNotificationPreferences(), restarted.loadChatNotificationPreferences(it)) }

    others.forEach { restarted.saveChatNotificationPreferences(it, ChatNotificationPreferences(enabled = false)) }
    assertEquals(chosen, restarted.loadChatNotificationPreferences(adam))

    restarted.clearChatNotificationPreferences("gateway-a")
    (others - elsewhere + adam).forEach { assertEquals(ChatNotificationPreferences(), restarted.loadChatNotificationPreferences(it)) }
    elsewhere.forEach { assertFalse(restarted.loadChatNotificationPreferences(it).enabled) }
  }

  @Test
  fun unreadablePreferencesTurnAlertsOffWithoutAffectingOtherProfiles() {
    val store = secureStore()
    val adam = ChatNotificationScope("gateway-a", "adam")
    val or = ChatNotificationScope("gateway-a", "or")
    prefs(store).saveChatNotificationPreferences(adam, ChatNotificationPreferences())
    val adamKey = store.all.keys.single()
    prefs(store).saveChatNotificationPreferences(or, ChatNotificationPreferences(enabled = false))
    store.edit().putString(adamKey, """{"sessionScope":"future-scope"}""").commit()
    assertFalse(prefs(store).loadChatNotificationPreferences(adam).enabled)

    prefs(store).saveChatNotificationPreferences(adam, ChatNotificationPreferences(repliesEnabled = false))

    assertEquals(ChatNotificationPreferences(repliesEnabled = false), prefs(store).loadChatNotificationPreferences(adam))
    assertEquals(ChatNotificationPreferences(enabled = false), prefs(store).loadChatNotificationPreferences(or))
  }

  @Test
  fun incognitoSessionKeysStaySilentEvenUnderAllScope() {
    val all = ChatNotificationPreferences(sessionScope = ChatNotificationSessionScope.All)
    listOf(
      "agent:main:dashboard:incognito-1",
      "agent:main:subagent:incognito-abc",
      "agent:main:internal-session-effects:incognito-x",
    ).forEach { key ->
      assertFalse(shouldNotifyChatEvent(all, ChatNotificationEvent(ChatNotificationCategory.Reply, "main", key), ChatNotificationInvolvement.Involved))
      assertFalse(shouldNotifyChatEvent(all, ChatNotificationEvent(ChatNotificationCategory.Approval, "main", key), ChatNotificationInvolvement.Involved))
      assertFalse(shouldNotifyChatEvent(all, ChatNotificationEvent(ChatNotificationCategory.Question, "main", key), ChatNotificationInvolvement.Involved))
    }
  }

  private fun notifies(
    policy: ChatNotificationPreferences,
    event: ChatNotificationEvent,
  ) = shouldNotifyChatEvent(policy, event, ChatNotificationInvolvement.Involved)

  private suspend fun profileInvolvement(row: String): ChatNotificationInvolvement =
    tracker(ChatNotificationViewer.Profile("adam")) { _, _ -> payload("""{"sessions":[$row]}""") }
      .involvement("arlona", "agent:arlona:main")

  private fun tracker(
    viewer: ChatNotificationViewer,
    request: ChatNotificationRequest,
  ) = ChatNotificationInvolvementTracker(viewer, receivesSessionChanges = { true }, request = request)

  private suspend fun profilelessViewer(
    identity: String,
    people: String,
  ): ChatNotificationViewer? =
    resolveProfilelessChatNotificationViewer(advertisesMethod = { null }) { method, _ ->
      when (method) {
        "users.prefs.get" -> payload(identity)
        "users.list" -> payload(people)
        else -> error("unexpected $method")
      }
    }

  private fun payload(raw: String): JsonObject = Json.parseToJsonElement(raw).jsonObject

  private fun secureStore() = RuntimeEnvironment.getApplication().getSharedPreferences("chat-notifications-" + UUID.randomUUID(), Context.MODE_PRIVATE)

  private fun prefs(store: android.content.SharedPreferences) = SecurePrefs(RuntimeEnvironment.getApplication(), store)
}
