package ai.openclaw.app.ui.talk

import ai.openclaw.app.ui.design.ClawDesignTheme
import ai.openclaw.app.ui.design.ClawSheetController
import ai.openclaw.app.ui.design.accentInkOn
import ai.openclaw.app.ui.design.captionColorOn
import ai.openclaw.app.ui.design.clawColorsForTheme
import ai.openclaw.app.ui.design.contrastRatio
import ai.openclaw.app.ui.design.rememberClawSheetController
import ai.openclaw.app.ui.design.sheetBackground
import ai.openclaw.app.voice.TalkVoiceEffect
import ai.openclaw.app.voice.TalkVoiceOption
import ai.openclaw.app.voice.TalkVoiceState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "en-rUS-w360dp-h800dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TalkVoicePickerSheetTest {
  @get:Rule val ui = createComposeRule()

  private val dark = mutableStateOf(true)
  private val state = mutableStateOf(TalkVoiceState())
  private val picked = mutableListOf<String>()
  private var refreshes = 0
  private lateinit var controller: ClawSheetController

  private val voices =
    TalkVoiceState(
      activeVoiceId = "cedar",
      activeVoiceLabel = "Cedar",
      voices = listOf(TalkVoiceOption("alloy", "Alloy"), TalkVoiceOption("cedar", "Cedar")),
      supported = true,
    )

  private fun open(initial: TalkVoiceState) {
    state.value = initial
    ui.setContent {
      ClawDesignTheme(dark = dark.value) {
        controller = rememberClawSheetController()
        TalkVoicePickerSheet(controller, state.value, { picked += it }, { refreshes += 1 })
      }
    }
    ui.runOnIdle { assertTrue(controller.open()) }
    ui.waitForIdle()
  }

  @Test
  fun rowsMarkTheActiveVoiceAndStayReadableInDarkAndLight() {
    open(voices)
    for (mode in listOf(true, false)) {
      ui.runOnIdle { dark.value = mode }
      ui.onNodeWithText("Cedar").assertIsDisplayed().assertIsSelected()
      ui.onNodeWithText("Alloy").assertIsDisplayed().assertIsNotSelected()
      val colors = clawColorsForTheme(dark = mode, accentArgb = null)
      for (voice in listOf("Alloy", "Cedar")) {
        assertTrue(
          ui
            .onNodeWithText(voice)
            .fetchSemanticsNode()
            .size.height >= 48,
        )
        assertTrue(contrastRatio(inkOf(voice), colors.surface) >= 4.5f)
      }
      val note = inkOf("Used the next time you start Talk.")
      assertEquals(colors.captionColorOn(colors.sheetBackground), note)
      assertTrue(contrastRatio(note, colors.sheetBackground) >= 4.5f)
      assertTrue("The check stays visible", contrastRatio(colors.accentInkOn(colors.surface), colors.surface) >= 3f)
    }
    ui.onNodeWithText("Cedar").performClick()
    assertTrue("The active voice is not picked again", picked.isEmpty())
    ui.onNodeWithText("Alloy").performClick()
    assertEquals(listOf("alloy"), picked)
    ui.onNodeWithText("Done").performClick()
    ui.waitForIdle()
    assertFalse(controller.isOpen)
  }

  @Test
  fun savingLocksTheListAndAnErrorOffersAnotherTry() {
    open(voices.copy(saving = true, savingVoiceId = "alloy", effect = TalkVoiceEffect.CurrentCall))
    ui.onNodeWithText("Changing the voice briefly reconnects this call.").assertIsDisplayed()
    ui.onNodeWithText("Switching…").assertIsDisplayed()
    for (voice in listOf("Alloy", "Cedar")) ui.onNodeWithText(voice).assertIsNotEnabled()
    ui.onNodeWithText("Alloy").performClick()
    assertTrue(picked.isEmpty())

    ui.runOnIdle { state.value = voices.copy(errorText = "Could not change voice: Provider is busy", effect = TalkVoiceEffect.NextReply) }
    ui.onNodeWithText("Used for the next spoken reply in Talk.").assertIsDisplayed()
    ui.onNodeWithText("Cedar").assertIsSelected()
    ui.onNodeWithText("Could not change voice: Provider is busy").assertIsDisplayed().performClick()
    assertEquals(1, refreshes)
  }

  @Test
  fun missingVoicesAreExplained() {
    open(TalkVoiceState(loading = true))
    ui.onNodeWithText("Loading voices…").assertIsDisplayed()
    ui.runOnIdle { state.value = TalkVoiceState() }
    ui.onNodeWithText("This Gateway did not list any voices for its Talk provider. Talk uses the voice set on the Gateway.").assertIsDisplayed()
  }

  private fun inkOf(text: String) =
    mutableListOf<TextLayoutResult>().let { layouts ->
      ui.onNodeWithText(text, useUnmergedTree = true).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { assertTrue(it(layouts)) }
      layouts
        .single()
        .layoutInput.style.color
    }
}
