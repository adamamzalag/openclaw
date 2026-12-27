package ai.openclaw.app.ui.sessions

import ai.openclaw.app.ui.SessionFilter
import ai.openclaw.app.ui.design.ClawDesignTheme
import ai.openclaw.app.ui.design.ClawTheme
import ai.openclaw.app.ui.design.clawColorsForTheme
import ai.openclaw.app.ui.design.selectionMarker
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w360dp-h800dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SessionFilterSheetTest {
  @get:Rule
  val composeRule = createComposeRule()

  private val options = mutableStateOf(SessionViewOptions())
  private val drawerLayout = mutableStateOf<String?>(null)

  @Test
  fun everyChoiceIsACompactChipAndTheSelectedOneCarriesACheck() {
    show()
    open()
    val choices = listOf("Active", "Current", "Snoozed", "Automations", "Archived", "Last updated (newest)", "Oldest first", "Folders", "None")
    for (label in choices) {
      val size = chip(label).assertIsDisplayed().fetchSemanticsNode().size
      assertTrue("$label is $size", size.height == 48 && size.width in 48..240)
    }
    assertTrue("Chips share lines instead of taking a row each", chipTop("Active") == chipTop("Current"))
    val resting = chipWidth("Archived")
    chip("Active").assertIsSelected()
    chip("Archived").assertIsNotSelected().performClick().assertIsSelected()
    chip("Active").assertIsNotSelected()
    assertEquals("The check and its gap widen the selected chip", resting + 22, chipWidth("Archived"))
    chip("Oldest first").performClick()
    chip("None").performClick()
    composeRule.runOnIdle { assertEquals(SessionViewOptions(SessionFilter.Archived, newest = false, folders = false), options.value) }
  }

  @Test
  fun resetRestoresDefaultsWithoutClosingAndDoneCloses() {
    show()
    open()
    composeRule.onNodeWithText("Reset").assertIsNotEnabled()
    chip("Snoozed").performClick()
    composeRule.onNodeWithText("Reset").assertIsEnabled().performClick()
    composeRule.runOnIdle { assertEquals(SessionViewOptions(), options.value) }
    composeRule.onNodeWithText("Filter and sort").assertIsDisplayed()
    chip("Active").assertIsSelected()
    composeRule.onNodeWithText("Reset").assertIsNotEnabled()

    composeRule.onNodeWithText("Done").performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithText("Filter and sort").assertDoesNotExist()
  }

  @Test
  fun theButtonShowsAnAccentDotOnlyWhileAnOptionDiffers() {
    show()
    val button = composeRule.onNode(hasContentDescription("Filter and sort", substring = true))
    val marker = clawColorsForTheme(dark = true, accentArgb = null).selectionMarker

    fun dotShown(): Boolean {
      // The dot sits at the top end of the 36dp circle inside the 48dp target.
      val pixels = button.captureToImage().toPixelMap()
      return (32 until 40).any { x -> (9 until 17).any { y -> pixels[x, y] == marker } }
    }
    assertEquals(false, dotShown())
    for (changed in listOf(SessionViewOptions(SessionFilter.Current), SessionViewOptions(newest = false), SessionViewOptions(folders = false))) {
      composeRule.runOnIdle { options.value = changed }
      composeRule.onNodeWithContentDescription("Filter and sort, filters applied").assertIsDisplayed()
      assertEquals("$changed", true, dotShown())
    }
  }

  @Test
  fun aCallersChoicesJoinTheSheetAndLeaveResetAlone() {
    drawerLayout.value = "Recent first"
    show()
    open()
    composeRule.onNodeWithText("Sidebar layout").assertIsDisplayed()
    chip("Recent first").assertIsSelected()
    chip("By folder").performClick().assertIsSelected()
    composeRule.onNodeWithText("Reset").assertIsNotEnabled()
    composeRule.runOnIdle { drawerLayout.value = null }
    composeRule.onNodeWithText("Sidebar layout").assertDoesNotExist()
    chip("Active").assertIsDisplayed()
  }

  @Test
  fun sidebarTogglesStayIndependentWhenStatusChangesAndResetTogether() {
    composeRule.setContent {
      ClawDesignTheme {
        SessionFilterButton(options.value, { options.value = it }, sidebar = true)
      }
    }
    open()
    chip("All").performClick().assertIsSelected()
    composeRule
      .onNodeWithText("Automations")
      .assertIsOff()
      .performClick()
      .assertIsOn()
    composeRule
      .onNodeWithText("System")
      .assertIsOff()
      .performClick()
      .assertIsOn()
    chip("Archived").performClick().assertIsSelected()
    chip("Person").performScrollTo().performClick().assertIsSelected()
    composeRule
      .onNodeWithText("Show preview")
      .performScrollTo()
      .performClick()
      .assertIsOn()
    composeRule
      .onNodeWithText("Hide empty groups")
      .performScrollTo()
      .performClick()
      .assertIsOn()
    composeRule.runOnIdle {
      assertEquals(SessionViewOptions(SessionFilter.Archived, true, SessionGrouping.Person, true, true, true, true), options.value)
    }
    composeRule.onNodeWithText("Reset").performScrollTo().performClick()
    composeRule.runOnIdle { assertEquals(SessionViewOptions(), options.value) }
  }

  private fun show() {
    composeRule.setContent {
      ClawDesignTheme {
        Box(Modifier.background(ClawTheme.colors.canvas)) {
          SessionFilterButton(options.value, { options.value = it }) {
            drawerLayout.value?.let { layout ->
              Choices("Sidebar layout", layout, listOf("Recent first" to "Recent first", "By folder" to "By folder")) { drawerLayout.value = it }
            }
          }
        }
      }
    }
  }

  private fun open() = composeRule.onNodeWithContentDescription("Filter and sort").performClick()

  private fun chip(label: String) = composeRule.onNode(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton) and hasText(label))

  private fun chipWidth(label: String) = chip(label).fetchSemanticsNode().size.width

  private fun chipTop(label: String) = chip(label).fetchSemanticsNode().positionInRoot.y
}
