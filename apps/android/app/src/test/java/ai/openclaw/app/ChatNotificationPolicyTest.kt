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
      val failing = ChatNotificationInvolvementTracker(ChatNotificationViewer.Profile("adam")) { _, _ -> error("offline") }
      assertEquals(ChatNotificationInvolvement.Unverified, failing.involvement("arlona", "agent:arlona:main"))
    }

  @Test
  fun involvementFollowsPagesAndIsProvenAgainAfterASessionChange() =
    runBlocking {
      val requests = mutableListOf<JsonObject>()
      var involved = true
      val tracker =
        ChatNotificationInvolvementTracker(ChatNotificationViewer.Profile("adam")) { method, params ->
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
  fun viewersWithoutAProfileNeverAskForInvolvement() =
    runBlocking {
      val singleUser = ChatNotificationInvolvementTracker(ChatNotificationViewer.SingleUser) { _, _ -> error("unexpected request") }
      assertEquals(ChatNotificationInvolvement.SingleUser, singleUser.involvement("arlona", "agent:arlona:main"))
      val shared = ChatNotificationInvolvementTracker(ChatNotificationViewer.SharedWithoutProfile) { _, _ -> error("unexpected request") }
      assertEquals(ChatNotificationInvolvement.Unverified, shared.involvement("arlona", "agent:arlona:main"))
    }

  @Test
  fun onlyAnExplicitGatewayAnswerProvesASingleUser() =
    runBlocking {
      val noProfile = """{"status":"no_durable_identity"}"""
      assertEquals(ChatNotificationViewer.SingleUser, profilelessViewer(noProfile, """{"profiles":[{"id":"gateway-owner","mergedInto":null}]}"""))
      assertEquals(
        ChatNotificationViewer.SingleUser,
        profilelessViewer(noProfile, """{"profiles":[{"id":"adam","mergedInto":null},{"id":"old-adam","mergedInto":"adam"}]}"""),
      )
      assertEquals(
        ChatNotificationViewer.SharedWithoutProfile,
        profilelessViewer(noProfile, """{"profiles":[{"id":"adam","mergedInto":null},{"id":"or","mergedInto":null}]}"""),
      )
      assertNull(profilelessViewer(noProfile, "{}"))
      assertNull(profilelessViewer("""{"status":"ok","entries":{}}""", """{"profiles":[]}"""))
      assertEquals(
        ChatNotificationViewer.SingleUser,
        resolveProfilelessChatNotificationViewer(advertisesMethod = { false }) { _, _ -> error("unexpected request") },
      )
    }

  @Test
  fun preferencesStayWithTheirGatewayAndProfile() {
    val store = secureStore()
    val adam = ChatNotificationScope("gateway-a", "adam")
    val others = listOf(ChatNotificationScope("gateway-a", "or"), ChatNotificationScope("gateway-a", null), ChatNotificationScope("gateway-b", "adam"))
    val chosen =
      ChatNotificationPreferences(
        approvalsEnabled = false,
        sessionScope = ChatNotificationSessionScope.All,
        allowedAgentIds = setOf("arlona"),
        mutedSessionKeys = setOf("agent:arlona:main"),
      )
    prefs(store).saveChatNotificationPreferences(adam, chosen)

    val restarted = prefs(store)
    assertEquals(chosen, restarted.loadChatNotificationPreferences(adam))
    others.forEach { assertEquals(ChatNotificationPreferences(), restarted.loadChatNotificationPreferences(it)) }

    others.forEach { restarted.saveChatNotificationPreferences(it, ChatNotificationPreferences(enabled = false)) }
    assertEquals(chosen, restarted.loadChatNotificationPreferences(adam))

    restarted.clearChatNotificationPreferences("gateway-a")
    assertEquals(ChatNotificationPreferences(), restarted.loadChatNotificationPreferences(adam))
    assertFalse(restarted.loadChatNotificationPreferences(ChatNotificationScope("gateway-b", "adam")).enabled)
  }

  @Test
  fun unreadablePreferencesTurnAlertsOff() {
    val store = secureStore()
    store.edit().putString("chat.notifications.v1.gateway-a", """{"adam":{"sessionScope":"future-scope"}}""").commit()
    assertFalse(prefs(store).loadChatNotificationPreferences(ChatNotificationScope("gateway-a", "adam")).enabled)
  }

  private fun notifies(
    policy: ChatNotificationPreferences,
    event: ChatNotificationEvent,
  ) = shouldNotifyChatEvent(policy, event, ChatNotificationInvolvement.Involved)

  private suspend fun profileInvolvement(row: String): ChatNotificationInvolvement =
    ChatNotificationInvolvementTracker(ChatNotificationViewer.Profile("adam")) { _, _ -> payload("""{"sessions":[$row]}""") }
      .involvement("arlona", "agent:arlona:main")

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
