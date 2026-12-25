package ai.openclaw.app.ui

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.util.ReflectionHelpers
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicReference

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w1000dp-h1000dp-mdpi")
class SessionsScreenRenameTest : ThreadsScreenTestBase() {
  @Test
  fun renameNeverReachesASessionThatReplacedTheOneItWasOpenedFor() =
    withThreads { restoration, model, runtime ->
      val key = "agent:main:other"
      // The Gateway's own row for the key: its session and that session's name.
      val stored = AtomicReference("first" to "First chat")
      val patches = ConcurrentLinkedQueue<JsonObject>()
      val original = ReflectionHelpers.getField<suspend (String, String, String?) -> String>(runtime.chat, "requestGatewayForGateway")
      val request: suspend (String, String, String?) -> String = { gateway, method, params ->
        if (method == "sessions.patch") {
          val patch = Json.parseToJsonElement(requireNotNull(params)).jsonObject
          val (sessionId, _) = stored.get()
          val expected = patch["expectedSessionId"]?.jsonPrimitive?.contentOrNull
          val accepted = expected == null || expected == sessionId
          if (accepted) stored.set(sessionId to patch.getValue("label").jsonPrimitive.content)
          patches.add(patch)
          check(accepted) { "session changed" }
          "{}"
        } else {
          original(gateway, method, params)
        }
      }
      ReflectionHelpers.setField(runtime.chat, "requestGatewayForGateway", request)
      val publish = rosterPublisher(model, runtime)

      fun store(
        sessionId: String,
        label: String,
      ) {
        stored.set(sessionId to label)
        publish(
          """{"key":"agent:main:node-screenshot","agentId":"main","label":"Calm chat","updatedAt":2,"sessionId":"calm-1"},
            {"key":"$key","agentId":"main","label":"$label","updatedAt":1,"sessionId":"$sessionId"}""",
        )
        composeRule.waitUntil { composeRule.runOnIdle { model.chatSessions.value.any { it.key == key && it.sessionId == sessionId } } }
      }

      fun openRename(label: String) {
        val actions =
          composeRule
            .onNode(hasText(label) and hasClickAction() and !hasAnyAncestor(isDialog()))
            .fetchSemanticsNode()
            .config
            .getOrNull(SemanticsActions.CustomActions)
            .orEmpty()
        composeRule.runOnIdle { assertTrue(actions.single { it.label == "Rename…" }.action()) }
        composeRule.onNode(hasSetTextAction() and hasAnyAncestor(isDialog())).performTextReplacement("Renamed")
      }

      fun confirm() {
        val sent = patches.size
        composeRule.onNode(hasText("Renamed") and hasSetTextAction() and hasAnyAncestor(isDialog())).assertIsDisplayed()
        composeRule.onNode(hasText("Rename") and hasClickAction() and hasAnyAncestor(isDialog())).performClick()
        composeRule.waitUntil { patches.size > sent }
        assertEquals(JsonPrimitive(key), patches.last()["key"])
        assertEquals("The rename names the session it was opened for", JsonPrimitive("first"), patches.last()["expectedSessionId"])
      }

      for (restored in listOf(false, true)) {
        store("first", "First chat")
        openRename("First chat")
        store("second", "Second chat")
        if (restored) restoration.emulateSavedInstanceStateRestore()
        confirm()
        assertEquals("restored=$restored", "second" to "Second chat", stored.get())
      }

      store("first", "First chat")
      openRename("First chat")
      restoration.emulateSavedInstanceStateRestore()
      confirm()
      assertEquals("first" to "Renamed", stored.get())
    }
}
