package ai.openclaw.app.ui.chat

import ai.openclaw.app.ui.design.ClawDesignTheme
import ai.openclaw.app.ui.design.ClawTheme
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs
import kotlin.math.roundToInt

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "en-rUS-w800dp-h600dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ChatMarkdownTableLayoutTest {
  @get:Rule
  val composeRule = createComposeRule()
  private var canvas = Color.Unspecified

  @Test
  fun headerAndBodyTextFollowColumnAlignment() {
    composeRule.setContent {
      ClawDesignTheme(dark = true) {
        ChatMarkdown(
          text =
            """
            | Fruit | Color | Count | Price |
            | ----- | :---- | :---: | ----: |
            | Pear  | Green | 7     | 15    |
            """.trimIndent(),
          textColor = ClawTheme.colors.text,
        )
      }
    }

    assertLeadingSpace(0f, "Fruit", "Pear")
    assertLeadingSpace(0f, "Color", "Green")
    assertLeadingSpace(0.5f, "Count", "7")
    assertLeadingSpace(1f, "Price", "15")
  }

  @Test
  fun narrowTableFillsTheViewportWithoutScrolling() {
    showTable(
      """
      | CI | Days | Owner |
      | -- | ---- | ----: |
      | ok | 3    | Sam   |
      """,
    )

    assertEquals(0f, scrollRange().maxValue(), 0f)
    assertEquals(0f, bounds("CI").left, 1f)
    assertEquals(VIEWPORT, bounds("Owner").right, 1f)
    assertTrue("Short columns must stay compact", bounds("CI").width < 160f)
  }

  @Test
  fun wideTableScrollsToItsLastColumn() {
    showTable(WIDE_TABLE)

    assertTrue(scrollRange().maxValue() > 0f)
    assertTrue("The last column must start off-screen", bounds("Notes").left >= VIEWPORT)
    scrollToEnd()
    assertEquals(scrollRange().maxValue(), scrollRange().value(), 0f)
    assertEquals(VIEWPORT, bounds("Notes").right, 1f)
  }

  @Test
  fun wrappedCellSetsOneHeightForItsWholeRow() {
    showTable(
      """
      | Item | Detail |
      | ---- | ------ |
      | One  | $SENTENCE |
      | Two  | Short |
      """,
    )

    assertEquals(0f, scrollRange().maxValue(), 0f)
    assertTrue("The long cell must wrap", layout(SENTENCE).lineCount > 1)
    assertEquals(bounds("One").top, bounds(SENTENCE).top, 0f)
    assertEquals(bounds("Two").top, bounds("Short").top, 0f)
    // 8dp below the tallest cell, the 1dp rule, then 8dp above the next row.
    assertEquals(bounds(SENTENCE).bottom + 17f, bounds("Two").top, 1f)
  }

  @Test
  fun longUnbrokenWordStaysReadableInsideItsColumn() {
    val word = "a1b2c3d4".repeat(12)
    showTable(
      """
      | Key | Digest |
      | --- | ------ |
      | sha | $word |
      """,
    )

    val digest = layout(word)
    assertTrue(digest.lineCount > 1)
    assertFalse(digest.hasVisualOverflow)
    assertEquals(word.length, digest.getLineEnd(digest.lineCount - 1))
    assertTrue(bounds(word).width <= VIEWPORT)
  }

  @Test
  fun rtlTableStartsAtTheRightAndScrollsLeft() {
    showTable(WIDE_TABLE, direction = LayoutDirection.Rtl)

    assertEquals(VIEWPORT, bounds("Area").right, 1f)
    assertTrue(bounds("Status").right < bounds("Area").left)
    assertTrue("The last column must start off-screen", bounds("Notes").right <= 0f)
    scrollToEnd()
    assertEquals(0f, bounds("Notes").left, 1f)
  }

  @Test
  fun largeTextKeepsShortWordsWholeAndEveryLineVisible() {
    showTable(
      """
      | Check | Status | Detail |
      | ----- | ------ | ------ |
      | Build | Passed | $SENTENCE |
      """,
      fontScale = 2f,
    )

    for (word in listOf("Check", "Status", "Detail", "Build", "Passed")) assertEquals(word, 1, layout(word).lineCount)
    assertFalse(layout(SENTENCE).hasVisualOverflow)
    assertTrue("A column must be readable without scrolling", bounds(SENTENCE).width < VIEWPORT)
  }

  @Test
  fun quotedTableReservesItsWrappedHeight() {
    showTable(
      """
      > | A | B | C |
      > | - | - | - |
      > | x | y | $SENTENCE |

      After
      """,
    )

    assertTrue(layout(SENTENCE).lineCount > 1)
    assertTrue(bounds("After").top >= bounds(SENTENCE).bottom)
  }

  @Test
  fun trailingFadeMarksHiddenColumnsAndClearsAtTheEnd() {
    showTable(WIDE_TABLE)
    assertFade(leftFaded = false, rightFaded = true)
    scrollToEnd()
    assertFade(leftFaded = false, rightFaded = false)
  }

  @Test
  fun rtlFadeMarksTheLeftEdge() {
    showTable(WIDE_TABLE, direction = LayoutDirection.Rtl)
    assertFade(leftFaded = true, rightFaded = false)
    scrollToEnd()
    assertFade(leftFaded = false, rightFaded = false)
  }

  @Test
  fun fadeBlendsIntoTheUserBubble() {
    var bubble = Color.Unspecified
    composeRule.setContent {
      ClawDesignTheme(dark = true) {
        bubble = ClawTheme.colors.userMessageSurface
        Box(Modifier.width(VIEWPORT.dp).testTag("viewport")) {
          ChatMessageTextSurface(user = true) {
            ChatMarkdown(text = WIDE_TABLE.trimIndent(), textColor = ClawTheme.colors.text)
          }
        }
      }
    }
    assertFade(leftFaded = false, rightFaded = true, surface = { bubble })
  }

  private fun showTable(
    markdown: String,
    direction: LayoutDirection = LayoutDirection.Ltr,
    fontScale: Float = 1f,
  ) {
    composeRule.setContent {
      ClawDesignTheme(dark = true) {
        canvas = ClawTheme.colors.canvas
        CompositionLocalProvider(LocalLayoutDirection provides direction, LocalDensity provides Density(1f, fontScale)) {
          Box(Modifier.width(VIEWPORT.dp).background(ClawTheme.colors.canvas).testTag("viewport")) {
            ChatMarkdown(text = markdown.trimIndent(), textColor = ClawTheme.colors.text)
          }
        }
      }
    }
  }

  private fun scroller() = composeRule.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.HorizontalScrollAxisRange))

  private fun scrollRange() = scroller().fetchSemanticsNode().config[SemanticsProperties.HorizontalScrollAxisRange]

  private fun scrollToEnd() {
    scroller().performSemanticsAction(SemanticsActions.ScrollBy) { it(10_000f, 0f) }
    composeRule.waitForIdle()
  }

  private fun bounds(text: String): Rect {
    val node = composeRule.onNodeWithText(text, useUnmergedTree = true).fetchSemanticsNode()
    val viewport = composeRule.onNodeWithTag("viewport").fetchSemanticsNode().positionInRoot
    return Rect(node.positionInRoot - viewport, node.size.toSize())
  }

  private fun layout(text: String): TextLayoutResult {
    val results = mutableListOf<TextLayoutResult>()
    composeRule.onNodeWithText(text, useUnmergedTree = true).performSemanticsAction(SemanticsActions.GetTextLayoutResult) {
      assertTrue(it(results))
    }
    return results.single()
  }

  private fun assertFade(
    leftFaded: Boolean,
    rightFaded: Boolean,
    surface: () -> Color = { canvas },
  ) {
    // The header rule spans the table, so its color at each edge isolates the fade.
    val pixels = composeRule.onNodeWithTag("viewport").captureToImage().toPixelMap()
    val viewport =
      composeRule
        .onNodeWithTag("viewport")
        .fetchSemanticsNode()
        .positionInRoot.x
    val table = scroller().fetchSemanticsNode()
    val left = (table.positionInRoot.x - viewport).roundToInt()
    val y = (bounds("Area").bottom + 8f).toInt()
    val rule = pixels[left + table.size.width / 2, y]

    fun distance(
      a: Color,
      b: Color,
    ) = abs(a.red - b.red) + abs(a.green - b.green) + abs(a.blue - b.blue)
    val contrast = distance(rule, surface())
    assertTrue("The header rule must be visible", contrast > 0.05f)
    assertEquals("left edge", leftFaded, distance(pixels[left, y], surface()) < contrast / 4)
    assertEquals("right edge", rightFaded, distance(pixels[left + table.size.width - 1, y], surface()) < contrast / 4)
  }

  private fun assertLeadingSpace(
    fraction: Float,
    vararg labels: String,
  ) {
    for (label in labels) {
      val results = mutableListOf<TextLayoutResult>()
      composeRule.onNodeWithText(label, useUnmergedTree = true).performSemanticsAction(SemanticsActions.GetTextLayoutResult) {
        assertTrue(it(results))
      }
      val layout = results.single()
      val left = layout.getLineLeft(0)
      val textWidth = layout.getLineRight(0) - left
      val freeSpace = layout.size.width - textWidth
      assertTrue("$label must have room for alignment", freeSpace > 2f)
      assertEquals("$label leading space", fraction * freeSpace, left, 1f)
    }
  }

  private companion object {
    const val VIEWPORT = 328f
    const val SENTENCE = "The nightly build finished after retrying two flaky device tests"
    const val WIDE_TABLE = """
      | Area | Status | Owner | Notes |
      | ---- | ------ | ----- | ----- |
      | Android release pipeline for phones | Waiting for the final review | Platform infrastructure team | Ships after the holiday freeze ends |
      """
  }
}
