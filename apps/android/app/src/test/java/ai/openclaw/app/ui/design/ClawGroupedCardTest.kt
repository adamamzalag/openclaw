package ai.openclaw.app.ui.design

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.FontScale
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w360dp-h800dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ClawGroupedCardTest {
  @get:Rule
  val composeRule = createComposeRule()

  @Test
  fun dividersSeparateRowsAndStartAtTheText() {
    val showFirst = mutableStateOf(true)
    composeRule.setContent {
      ClawDesignTheme {
        ClawGroupedCard(Modifier.testTag("card")) {
          if (showFirst.value) ClawGroupedRow("Model", icon = ClawIcons.Bot, value = "Opus", onClick = {})
          ClawGroupedRow("Folder", icon = ClawIcons.Folder, onClick = {})
        }
      }
    }
    val surface = clawColorsForTheme(dark = true, accentArgb = null).surface

    fun linesAt(x: Int): Int {
      val pixels = composeRule.onNodeWithTag("card").captureToImage().toPixelMap()
      return (2 until pixels.height - 2).count { y -> !pixels[x, y].isCloseTo(surface) }
    }
    assertEquals("No divider under the icon gutter", 0, linesAt(14))
    assertEquals("One divider between two rows", 1, linesAt(200))
    composeRule.runOnIdle { showFirst.value = false }
    assertEquals("The remaining first row has no divider", 0, linesAt(200))
  }

  @Test
  fun rowsKeepTheirFloorAndTheWholeSwitchRowToggles() {
    val checked = mutableStateOf(false)
    var opened = 0
    composeRule.setContent {
      ClawDesignTheme {
        ClawGroupedCard(header = "Alert me about") {
          ClawGroupedRow("Sound", value = "Default", onClick = { opened++ })
          ClawGroupedSwitchRow("Replies", checked = checked.value, onCheckedChange = { checked.value = it })
          ClawGroupedSwitchRow("Errors", checked = false, onCheckedChange = { error("disabled") }, enabled = false)
        }
      }
    }
    composeRule.onNodeWithText("Alert me about").assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
    for (label in listOf("Sound", "Replies")) {
      val height =
        composeRule
          .onNodeWithText(label)
          .fetchSemanticsNode()
          .boundsInRoot.height
      assertEquals("$label is a 48dp row under its 1dp divider", 49f, height, 1f)
    }
    composeRule.onNodeWithText("Sound").performClick()
    assertEquals(1, opened)
    composeRule
      .onNodeWithText("Replies")
      .assertIsOff()
      .performClick()
      .assertIsOn()
    composeRule.onNodeWithText("Errors").assertIsNotEnabled()
  }

  @Test
  fun aSwitchRowGivesOneLightTapPerChange() {
    val recorder = RecordingHaptics()
    val checked = mutableStateOf(false)
    composeRule.setContent {
      CompositionLocalProvider(LocalHapticFeedback provides recorder) {
        ClawDesignTheme {
          ClawGroupedCard {
            ClawGroupedSwitchRow("Replies", checked = checked.value, onCheckedChange = { checked.value = it })
            ClawGroupedSwitchRow("Errors", checked = false, onCheckedChange = {}, enabled = false)
          }
        }
      }
    }
    composeRule.onNodeWithText("Errors").performClick()
    composeRule.runOnIdle { assertEquals("A disabled switch stays silent", emptyList<HapticFeedbackType>(), recorder.performed) }
    composeRule.onNodeWithText("Replies").performClick().assertIsOn()
    composeRule.onNodeWithText("Replies").performClick().assertIsOff()
    composeRule.runOnIdle { assertEquals(List(2) { HapticFeedbackType.ContextClick }, recorder.performed) }
  }

  @Test
  fun theSelectedRowPaintsItsCheckInTheAccent() {
    val dark = mutableStateOf(false)
    composeRule.setContent {
      ClawDesignTheme(dark = dark.value) {
        ClawGroupedCard(Modifier.testTag("card")) {
          ClawGroupedSelectionRow("All chats", selected = true, subtitle = null, onClick = {})
        }
      }
    }
    for (theme in listOf(false, true)) {
      composeRule.runOnIdle { dark.value = theme }
      val colors = clawColorsForTheme(dark = theme, accentArgb = null)
      val pixels = composeRule.onNodeWithTag("card").captureToImage().toPixelMap()
      val slot = (pixels.width - 38 until pixels.width - 14).flatMap { x -> (4 until pixels.height - 4).map { y -> pixels[x, y] } }
      assertTrue("dark=$theme check uses accent ink", slot.any { it.isCloseTo(colors.accentInkOn(colors.surface)) })
      assertTrue("dark=$theme check is never plain text ink", slot.none { it.isCloseTo(colors.text) })
    }
  }

  @Test
  fun longValuesMoveBelowTheTitleAtLargeText() {
    composeRule.setContent {
      DeviceConfigurationOverride(DeviceConfigurationOverride.FontScale(2f)) {
        ClawDesignTheme {
          Column(Modifier.verticalScroll(rememberScrollState())) {
            ClawGroupedCard(Modifier.width(320.dp)) {
              ClawGroupedRow("Benachrichtigungen", icon = ClawIcons.Bell, value = "Nur wichtige Unterhaltungen", onClick = {})
            }
          }
        }
      }
    }
    val title = composeRule.onNodeWithText("Benachrichtigungen", useUnmergedTree = true)
    val value = composeRule.onNodeWithText("Nur wichtige Unterhaltungen", useUnmergedTree = true)
    title.assertCompleteText("Benachrichtigungen")
    value.assertCompleteText("Nur wichtige Unterhaltungen")
    assertTrue(value.fetchSemanticsNode().boundsInRoot.top >= title.fetchSemanticsNode().boundsInRoot.bottom)
  }

  private fun Color.isCloseTo(other: Color) = abs(red - other.red) < 0.01f && abs(green - other.green) < 0.01f && abs(blue - other.blue) < 0.01f
}
