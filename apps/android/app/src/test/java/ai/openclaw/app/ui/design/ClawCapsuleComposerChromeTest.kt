package ai.openclaw.app.ui.design

import android.app.Application
import android.provider.Settings
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.toSize
import androidx.test.core.app.ApplicationProvider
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
  fun theFieldClearsEveryControlOnEveryFrameWhileOpeningAndClosing() {
    val expanded = mutableStateOf(false)
    val text = mutableStateOf("Draft")
    showWithOptions(expanded, text)
    composeRule.mainClock.autoAdvance = false
    for (draft in listOf("Draft", "A longer draft that wraps onto several lines before the composer opens")) {
      composeRule.runOnIdle { text.value = draft }
      composeRule.mainClock.advanceTimeByFrame()
      for (opening in listOf(true, false)) {
        composeRule.runOnIdle { expanded.value = opening }
        val positions = mutableSetOf<Pair<Rect, Rect>>()
        repeat(ClawMotion.ExpandDurationMs / 16 + 4) { frame ->
          composeRule.mainClock.advanceTimeByFrame()
          val label = "${if (opening) "Opening" else "Closing"} '$draft' frame $frame"
          val field = frames("field").single()
          for (control in listOf("Add", "Dictate", "Options")) {
            for (target in frames(control, description = true)) {
              assertFalse("$label: field $field crosses $control $target", field.overlaps(target))
              if (control == "Options") assertTrue("$label: field $field is not above the options $target", field.bottom <= target.top)
            }
          }
          positions += frames("composer").single() to field
        }
        assertTrue("The composer skipped its intermediate frames: $positions", positions.size > 6)
        assertEquals("Options settle with the composer", if (opening) 1 else 0, frames("Options", description = true).size)
      }
    }
  }

  @Test
  fun openingIsInstantWhenSystemAnimationsAreOff() {
    val resolver = ApplicationProvider.getApplicationContext<Application>().contentResolver
    val previousScale = Settings.Global.getString(resolver, Settings.Global.ANIMATOR_DURATION_SCALE)
    Settings.Global.putFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
    try {
      val expanded = mutableStateOf(false)
      showWithOptions(expanded, mutableStateOf("Draft"))
      composeRule.mainClock.autoAdvance = false
      composeRule.runOnIdle { expanded.value = true }
      repeat(4) {
        composeRule.mainClock.advanceTimeByFrame()
        composeRule.waitForIdle()
      }
      assertEquals(1, frames("Options", description = true).size)
      val opened = frames("field").single()
      composeRule.mainClock.advanceTimeBy(1_000)
      assertEquals(opened, frames("field").single())
    } finally {
      Settings.Global.putString(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, previousScale)
    }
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

  private fun showWithOptions(
    expanded: State<Boolean>,
    text: State<String>,
  ) {
    composeRule.setContent {
      ClawDesignTheme {
        ClawCapsuleComposerChrome(
          expanded = expanded.value,
          modifier = Modifier.testTag("composer"),
          leading = { ClawCircleIconButton(ClawIcons.Plus, "Add", onClick = {}) },
          trailing = { ClawCircleIconButton(ClawIcons.Mic, "Dictate", onClick = {}) },
          options = { ClawCircleIconButton(ClawIcons.FilterLines, "Options", onClick = {}) },
        ) {
          BasicTextField(value = text.value, onValueChange = {}, modifier = Modifier.testTag("field"))
        }
      }
    }
  }

  private fun frames(
    name: String,
    description: Boolean = false,
  ): List<Rect> =
    (if (description) composeRule.onAllNodesWithContentDescription(name) else composeRule.onAllNodesWithTag(name))
      .fetchSemanticsNodes()
      .map { Rect(it.layoutInfo.coordinates.positionInRoot(), it.size.toSize()) }

  private fun bounds(
    name: String,
    description: Boolean = false,
  ) = (if (description) composeRule.onNodeWithContentDescription(name) else composeRule.onNodeWithTag(name)).fetchSemanticsNode().boundsInRoot
}
