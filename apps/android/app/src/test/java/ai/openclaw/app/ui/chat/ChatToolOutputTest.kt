package ai.openclaw.app.ui.chat

import ai.openclaw.app.chat.ChatToolActivity
import ai.openclaw.app.ui.design.ClawDesignTheme
import android.content.ClipboardManager
import android.view.View
import android.view.ViewGroup
import android.view.inspector.WindowInspector
import android.widget.TextView
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "en-rUS-w360dp-h800dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ChatToolOutputTest {
  @get:Rule
  val composeRule = createComposeRule()

  @Test
  fun shortOutputNeedsNoReader() {
    show(tool(detail = "path: README.md", result = "Project ready"))

    composeRule.onNodeWithText("Project ready").assertIsDisplayed()
    composeRule.onNodeWithText("Show more").assertDoesNotExist()
  }

  @Test
  fun clippedOutputOpensSelectableReaderAndCopiesEverything() {
    val result = (1..40).joinToString("\n") { "line $it" }
    show(tool(detail = "path: build.log", result = result))

    composeRule.onNodeWithText("Show more").performClick()
    composeRule.onNodeWithText("Read").assertIsDisplayed()
    val reader = readerText()
    assertTrue(reader.isTextSelectable)
    assertEquals("path: build.log\n\n$result", reader.text.toString())
    composeRule.onNodeWithText("Copy").performClick()
    assertEquals(reader.text.toString(), clipboardText())
    composeRule.onNodeWithText("Done").performClick()
    composeRule.onNodeWithText("Copy").assertDoesNotExist()
    composeRule.onNodeWithText("Show more").assertIsDisplayed()
  }

  @Test
  fun clippedDetailOfBlankFailureCopiesOnlyToolText() {
    val detail = "query: " + "find the failing device test ".repeat(20).trim()
    show(tool(detail = detail, result = null, isError = true))

    composeRule.onNodeWithText("No output — tool failed.").assertIsDisplayed()
    composeRule.onNodeWithText("Show more").performClick()
    composeRule.onNodeWithText("Copy").performClick()
    assertEquals(detail, clipboardText())
  }

  private fun show(tool: ChatToolActivity) {
    composeRule.setContent {
      ClawDesignTheme(dark = true) {
        Box(Modifier.width(328.dp)) { CompletedToolOutput(tool) }
      }
    }
  }

  private fun tool(
    detail: String?,
    result: String?,
    isError: Boolean = false,
  ) = ChatToolActivity("read-id", "read", detail, result, isError)

  private fun readerText(): TextView =
    composeRule.runOnIdle {
      WindowInspector
        .getGlobalWindowViews()
        .flatMap(::descendants)
        .filterIsInstance<TextView>()
        .single()
    }

  private fun descendants(view: View): List<View> = listOf(view) + if (view is ViewGroup) (0 until view.childCount).flatMap { descendants(view.getChildAt(it)) } else emptyList()

  private fun clipboardText(): String =
    composeRule.runOnIdle {
      RuntimeEnvironment
        .getApplication()
        .getSystemService(ClipboardManager::class.java)
        .primaryClip!!
        .getItemAt(0)
        .text
        .toString()
    }
}
