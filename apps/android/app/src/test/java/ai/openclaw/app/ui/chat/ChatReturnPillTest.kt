package ai.openclaw.app.ui.chat

import ai.openclaw.app.chat.ChatSessionEntry
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.v2.createComposeRule
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ChatReturnPillTest {
  @get:Rule val composeRule = createComposeRule()

  private val requests = mutableListOf<Pair<String, String?>>()
  private var gatewayId by mutableStateOf("gateway-a")
  private var child by mutableStateOf(ChatSessionEntry("agent:worker:sub1", 1, parentSessionKey = "agent:main:chat1"))
  private var parent: ChatSessionEntry? = null
  private var answer: suspend (String) -> ChatSessionEntry? = { key -> ChatSessionEntry(key, 1, label = "Parent on $gatewayId") }

  private fun show() {
    composeRule.setContent {
      parent =
        rememberChatParent(child, sessions = emptyList(), gatewayId = gatewayId, agentId = "worker", connected = true) { key, agentId ->
          requests += key to agentId
          answer(key)
        }
    }
    composeRule.waitForIdle()
  }

  @Test
  fun aParentOfAnotherAgentIsReadUnderItsOwnAgent() {
    show()
    assertEquals(listOf<Pair<String, String?>>("agent:main:chat1" to "main"), requests)
    assertEquals("main", parent?.ownerAgentId)

    // A bare key carries no agent, so it belongs to the child's.
    answer = { key -> ChatSessionEntry(key, 1, ownerAgentId = "worker") }
    composeRule.runOnIdle { child = child.copy(parentSessionKey = "chat2") }
    composeRule.waitForIdle()
    assertEquals("chat2" to "worker", requests.last())
    assertEquals("chat2", parent?.key)
  }

  @Test
  fun anotherGatewayNeverShowsThePreviousGatewaysParent() {
    show()
    assertEquals("Parent on gateway-a", parent?.label)
    val held = CompletableDeferred<ChatSessionEntry?>()
    answer = { held.await() }
    composeRule.runOnIdle { gatewayId = "gateway-b" }
    composeRule.waitForIdle()
    assertNull(parent)
    held.complete(ChatSessionEntry("agent:main:chat1", 1, label = "Parent on gateway-b"))
    composeRule.waitForIdle()
    assertEquals("Parent on gateway-b", parent?.label)
    assertEquals(2, requests.size)
  }
}
