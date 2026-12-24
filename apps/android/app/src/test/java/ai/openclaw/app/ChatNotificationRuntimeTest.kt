package ai.openclaw.app

import ai.openclaw.app.chat.ChatComposerOwner
import ai.openclaw.app.gateway.ErrorShape
import ai.openclaw.app.gateway.GatewayRequestRejected
import android.content.Context
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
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

  private fun NodeRuntimeGatewayTestFixture.owner(sessionKey: String) = ChatComposerOwner(gatewayStableId = endpoint.stableId, agentId = "main", sessionKey = sessionKey)

  private fun withRuntime(block: suspend NodeRuntimeGatewayTestFixture.() -> Unit) =
    runBlocking {
      val app = RuntimeEnvironment.getApplication() as NodeApp
      val prefs = SecurePrefs(app, app.getSharedPreferences("chat-notification-runtime-" + UUID.randomUUID(), Context.MODE_PRIVATE))
      val fixture = NodeRuntimeGatewayTestFixture(NodeRuntime(app, prefs))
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
