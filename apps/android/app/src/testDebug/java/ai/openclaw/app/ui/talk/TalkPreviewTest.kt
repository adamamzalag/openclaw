package ai.openclaw.app.ui.talk

import android.content.Intent
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.tooling.PreviewActivity
import androidx.test.core.app.ActivityScenario
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "en-rUS-w412dp-h915dp-mdpi")
class TalkPreviewTest {
  @get:Rule val ui = createEmptyComposeRule()

  @Test
  fun previewActivityOpensTalkByTheDocumentedNames() {
    for (name in listOf("TalkFullScreenPreview", "TalkFullScreenLightPreview")) {
      val intent =
        Intent(RuntimeEnvironment.getApplication(), PreviewActivity::class.java)
          .putExtra("composable", "ai.openclaw.app.ui.talk.TalkPreviewKt.$name")
      ActivityScenario.launch<PreviewActivity>(intent).use {
        ui.onNodeWithTag("talk-full-screen").assertIsDisplayed()
        ui.onNodeWithText("Speaking").assertIsDisplayed()
        ui
          .onNodeWithText("Speaker")
          .assertIsOn()
          .performClick()
          .assertIsOff()
        ui.onNodeWithText("Mute").performClick()
        ui.onNodeWithText("Muted").assertIsDisplayed()
      }
    }
  }
}
