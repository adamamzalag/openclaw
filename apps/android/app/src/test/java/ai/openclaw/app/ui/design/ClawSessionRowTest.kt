package ai.openclaw.app.ui.design

import ai.openclaw.app.AppearanceThemeFamily
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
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
class ClawSessionRowTest {
  @get:Rule
  val composeRule = createComposeRule()

  @Test
  fun idleRowsKeepOneLineAndTheirTimesLineUpWithBusyRows() {
    show(
      ClawSessionRowState(title = "Idle", time = "2m"),
      ClawSessionRowState(title = "Unread", time = "11h", unread = "Unread"),
      ClawSessionRowState(title = "Busy", time = "1d", working = "Running tests"),
      ClawSessionRowState(title = "Outside", time = "3d", channel = "Telegram"),
    )
    assertEquals(48f, rowBounds("Idle").height, 0.5f)
    assertEquals(48f, rowBounds("Unread").height, 0.5f)
    assertTrue(rowBounds("Busy").height > 48f)
    assertTrue(rowBounds("Outside").height > 48f)
    composeRule.onNodeWithText("Running tests", useUnmergedTree = true).assertIsDisplayed()
    composeRule.onNodeWithText("Telegram", useUnmergedTree = true).assertIsDisplayed()
    val timeEdges =
      listOf("2m", "11h", "1d", "3d").map {
        composeRule
          .onNodeWithText(it, useUnmergedTree = true)
          .fetchSemanticsNode()
          .boundsInRoot.right
      }
    assertEquals("Times share one right edge", 1, timeEdges.distinct().size)
  }

  @Test
  fun statusSlotPrefersWorkThenAttentionThenFailureThenUnread() {
    val everything =
      ClawSessionRowState(title = "Row", working = "Working", attention = "Needs approval", failure = "Run failed", channel = "Slack", unread = "Unread")
    val cases =
      listOf(
        everything to "Working",
        everything.copy(working = null) to "Attention",
        everything.copy(working = null, attention = null) to "Failure",
        everything.copy(working = null, attention = null, failure = null) to "Unread",
      )
    val current = mutableStateOf(everything)
    composeRule.setContent { ClawDesignTheme { ClawSessionRow(state = current.value, surface = ClawTheme.colors.canvas, onClick = {}) } }
    for ((state, slot) in cases) {
      composeRule.runOnIdle { current.value = state }
      for (candidate in listOf("Working", "Attention", "Failure", "Unread")) {
        composeRule
          .onAllNodesWithTag("claw-session-slot-$candidate", useUnmergedTree = true)
          .assertCountEquals(if (candidate == slot) 1 else 0)
      }
    }
  }

  @Test
  fun approvalStaysReadableAndAnnouncedWhileTheRunIsStillWorking() {
    show(ClawSessionRowState(title = "Deploy", working = "Working", attention = "Needs approval", unread = "Unread"))
    composeRule.onNodeWithText("Needs approval", useUnmergedTree = true).assertIsDisplayed()
    row("Deploy").assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Working, Unread"))
  }

  @Test
  fun selectionUsesTheNeutralFillWithoutTheAccent() {
    val states = listOf(ClawSessionRowState(title = "Current", selected = true), ClawSessionRowState(title = "Other"))
    show(*states.toTypedArray())
    row("Current").assertIsSelected()
    row("Other").assertIsNotSelected()
    val colors = clawColorsForTheme(dark = true, accentArgb = null)
    val pixels = row("Current").captureToImage().toPixelMap()
    val painted = pixels[pixels.width / 2, 3]
    val expected = colors.fill.compositeOver(colors.canvas)
    assertEquals(expected.red, painted.red, 0.01f)
    assertEquals(expected.green, painted.green, 0.01f)
    assertEquals(expected.blue, painted.blue, 0.01f)
  }

  @Test
  fun selectedRowsPaintReadableTextOnTheSurfaceBehindThem() {
    val cases =
      listOf(
        Triple(AppearanceThemeFamily.Tide, false, ClawColors::surface),
        Triple(AppearanceThemeFamily.Dash, true, ClawColors::surfaceRaised),
        Triple(AppearanceThemeFamily.Absolutely, true, ClawColors::surfaceRaised),
      )
    val current = mutableStateOf(cases.first())
    composeRule.setContent {
      val (family, dark, surface) = current.value
      ClawDesignTheme(dark = dark, family = family) {
        Column {
          ClawSessionRow(ClawSessionRowState("Outside", time = "3d", selected = true, channel = "Telegram"), surface(ClawTheme.colors), onClick = {})
          ClawSessionRow(ClawSessionRowState("Waiting", selected = true, attention = "Needs approval"), surface(ClawTheme.colors), onClick = {})
          ClawSessionRow(ClawSessionRowState("Broken", selected = true, failure = "Run failed"), surface(ClawTheme.colors), onClick = {})
        }
      }
    }
    for (case in cases) {
      composeRule.runOnIdle { current.value = case }
      val (family, dark, surface) = case
      val colors = clawColorsForTheme(dark = dark, family = family, accentArgb = null)
      val background = colors.fill.compositeOver(surface(colors))
      for (text in listOf("3d", "Telegram", "Needs approval", "Run failed")) {
        val layouts = mutableListOf<TextLayoutResult>()
        composeRule.onNodeWithText(text, useUnmergedTree = true).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { assertTrue(it(layouts)) }
        val ratio =
          contrastRatio(
            layouts
              .single()
              .layoutInput.style.color,
            background,
          )
        assertTrue("$family dark=$dark $text is $ratio:1", ratio >= 4.5f)
      }
    }
  }

  @Test
  fun tapLongPressAndTalkBackActionsReachTheirOwnCallbacks() {
    val events = mutableListOf<String>()
    composeRule.setContent {
      ClawDesignTheme {
        ClawSessionRow(
          state = ClawSessionRowState(title = "Trip plan"),
          surface = ClawTheme.colors.canvas,
          onClick = { events += "open" },
          onLongClick = { events += "menu" },
          longClickLabel = "Show actions",
          accessibilityActions = listOf(ClawRowAction("Pin") { events += "pin" }, ClawRowAction("Archive") { events += "archive" }),
        )
      }
    }
    row("Trip plan").performClick()
    row("Trip plan").performTouchInput { longClick() }
    val config = row("Trip plan").fetchSemanticsNode().config
    assertEquals("Show actions", config[SemanticsActions.OnLongClick].label)
    val actions = config[SemanticsActions.CustomActions]
    assertEquals(listOf("Pin", "Archive"), actions.map { it.label })
    composeRule.runOnIdle { actions.forEach { assertTrue(it.action()) } }
    assertEquals(listOf("open", "menu", "pin", "archive"), events)
  }

  private fun show(vararg states: ClawSessionRowState) {
    composeRule.setContent {
      ClawDesignTheme {
        Column(Modifier.background(ClawTheme.colors.canvas)) {
          states.forEach { ClawSessionRow(state = it, surface = ClawTheme.colors.canvas, onClick = {}) }
        }
      }
    }
  }

  private fun row(title: String) = composeRule.onNode(hasText(title) and hasClickAction())

  private fun rowBounds(title: String) = row(title).fetchSemanticsNode().boundsInRoot
}
