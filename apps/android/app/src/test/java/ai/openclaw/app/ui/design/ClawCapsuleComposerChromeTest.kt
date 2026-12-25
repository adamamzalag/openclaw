package ai.openclaw.app.ui.design

import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.text.TextLayoutResult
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
class ClawCapsuleComposerChromeTest {
  @get:Rule
  val composeRule = createComposeRule()

  @Test
  fun openingTheComposerKeepsTheFieldFocusedAndRevealsItsOptions() {
    val expanded = mutableStateOf(false)
    val text = mutableStateOf("Draft")
    composeRule.setContent {
      ClawDesignTheme {
        ClawCapsuleComposerChrome(
          expanded = expanded.value,
          modifier = Modifier.testTag("composer"),
          leading = { ClawCircleIconButton(ClawIcons.Plus, "Add", onClick = {}) },
          trailing = { ClawCircleIconButton(ClawIcons.Mic, "Dictate", onClick = {}) },
          options = { Text("Opus") },
        ) {
          BasicTextField(
            value = text.value,
            onValueChange = { text.value = it },
            modifier = Modifier.testTag("field").onFocusChanged { expanded.value = it.isFocused },
          )
        }
      }
    }
    assertEquals(54f, bounds("composer").height, 0.5f)
    composeRule.onNodeWithText("Opus").assertDoesNotExist()
    assertTrue(bounds("field").left >= bounds("Add", description = true).right)

    composeRule.onNodeWithTag("field").performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("field").assertIsFocused().performTextInput("ed ")
    val layouts = mutableListOf<TextLayoutResult>()
    composeRule.onNodeWithText("Opus").assertIsDisplayed().performSemanticsAction(SemanticsActions.GetTextLayoutResult) { assertTrue(it(layouts)) }
    assertEquals(
      "Slot text follows the theme",
      clawColorsForTheme(dark = true, accentArgb = null).text,
      layouts
        .single()
        .layoutInput.style.color,
    )
    assertTrue(text.value.contains("Draft") && text.value.contains("ed "))
    assertTrue("Controls move below the open field", bounds("Add", description = true).top >= bounds("field").bottom)
    assertTrue(bounds("composer").height > 54f)
  }

  @Test
  fun activityPillsScrollInOneRowAndKeepTouchTargets() {
    val opened = mutableListOf<String>()
    val labels = listOf("Subagents 3", "Tasks 2 of 5", "Terminal", "Files 12", "Automations")
    composeRule.setContent {
      ClawDesignTheme {
        ClawActivityPillStrip(labels.mapIndexed { index, label -> ClawActivityPill(label, label, working = index == 0) { opened += label } })
      }
    }
    val nodes = labels.map { composeRule.onNodeWithText(it).fetchSemanticsNode() }
    assertEquals("Pills never wrap", 1, nodes.map { it.positionInRoot.y }.distinct().size)
    assertTrue(nodes.all { it.size.height >= 48 })
    composeRule
      .onNodeWithText(labels.last())
      .performScrollTo()
      .assertIsDisplayed()
      .performClick()
    assertEquals(listOf(labels.last()), opened)
  }

  @Test
  fun jumpToLatestOnlyExistsAfterScrollingAway() {
    val away = mutableStateOf(false)
    composeRule.setContent {
      ClawDesignTheme { ClawJumpToLatestPill(visible = away.value, contentDescription = "Jump to latest", onClick = { away.value = false }) }
    }
    composeRule.onNodeWithContentDescription("Jump to latest").assertDoesNotExist()
    composeRule.runOnIdle { away.value = true }
    val target = bounds("Jump to latest", description = true)
    assertTrue(target.width >= 48f && target.height >= 48f)
    composeRule.onNodeWithContentDescription("Jump to latest").performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithContentDescription("Jump to latest").assertDoesNotExist()
  }

  private fun bounds(
    name: String,
    description: Boolean = false,
  ) = (if (description) composeRule.onNodeWithContentDescription(name) else composeRule.onNodeWithTag(name)).fetchSemanticsNode().boundsInRoot
}
