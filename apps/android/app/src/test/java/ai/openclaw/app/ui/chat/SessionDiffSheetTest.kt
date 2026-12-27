package ai.openclaw.app.ui.chat

import ai.openclaw.app.chat.ChatComposerOwner
import ai.openclaw.app.chat.SessionDiffFile
import ai.openclaw.app.chat.SessionDiffSnapshot
import ai.openclaw.app.ui.WindowDisplayFeatureSnapshot
import ai.openclaw.app.ui.design.ClawDesignTheme
import android.app.Activity
import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.LifecycleOwner
import kotlinx.coroutines.CancellationException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "en-rUS-w360dp-h800dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SessionDiffSheetTest {
  @get:Rule val composeRule = createComposeRule()

  @Test
  fun aReconnectBeforeTheSheetLoadsIsNotAdopted() {
    val chat = ChatComposerOwner("gateway-a", "main", "agent:main:review")
    var live = 1L
    val asked = mutableListOf<Long>()
    lateinit var activity: Activity
    lateinit var sheets: ChatModelPickerSessionOwner
    composeRule.setContent {
      activity = checkNotNull(LocalActivity.current)
      sheets =
        remember {
          ChatModelPickerSessionOwner(activity, activity.window.decorView, (activity as LifecycleOwner).lifecycle) { it == chat }
        }
      ClawDesignTheme {
        sheets.visible?.let { opening ->
          key(opening) {
            SessionDiffSheet(
              opening = opening,
              isCurrentOwner = { true },
              currentConnection = { live },
              load = { gateway, approved ->
                assertEquals("gateway-a", gateway)
                asked += approved
                if (approved != live) throw CancellationException("The conversation's connection changed.")
                SessionDiffSnapshot(opening.sessionKey, listOf(SessionDiffFile("src/App.kt", "modified", 4, 1)), 4, 1)
              },
              admit = { sheets.admit(opening) },
              onDismiss = {},
              onReference = {},
            )
          }
        }
      }
    }
    composeRule.runOnIdle {
      sheets.publishFeatures(WindowDisplayFeatureSnapshot(ready = true))
      sheets.open(chat, chat.sessionKey, connectionRevision = live)
      assertNotNull(sheets.visible)
      // The sheet is open, but nothing of it has been composed yet.
      live = 2L
    }
    composeRule.onNodeWithText("The connection changed. Refresh to load a new snapshot.").assertIsDisplayed()
    composeRule.runOnIdle { assertEquals(listOf(1L), asked) }

    // Refresh is a new request, so it goes to the connection that is there now.
    composeRule.onNodeWithContentDescription("Refresh changes").performClick()
    composeRule.waitUntil(10_000) { composeRule.onAllNodesWithText("src/App.kt").fetchSemanticsNodes().isNotEmpty() }
    composeRule.runOnIdle { assertEquals(listOf(1L, 2L), asked) }
  }
}
