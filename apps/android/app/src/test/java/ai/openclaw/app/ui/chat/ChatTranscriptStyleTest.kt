package ai.openclaw.app.ui.chat

import ai.openclaw.app.AppearanceThemeFamily
import ai.openclaw.app.chat.ChatMessage
import ai.openclaw.app.chat.ChatMessageContent
import ai.openclaw.app.chat.ChatToolActivity
import ai.openclaw.app.ui.design.ClawColors
import ai.openclaw.app.ui.design.ClawDesignTheme
import ai.openclaw.app.ui.design.ClawTheme
import ai.openclaw.app.ui.design.captionColorOn
import ai.openclaw.app.ui.design.contrastRatio
import ai.openclaw.app.ui.design.statusColorOn
import android.app.Application
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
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
@Config(application = Application::class, sdk = [36], qualifiers = "w360dp-h800dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ChatTranscriptStyleTest {
  @get:Rule
  val composeRule = createComposeRule()

  private fun message(
    id: String,
    role: String,
    time: Long,
    content: ChatMessageContent = ChatMessageContent(text = id),
  ) = ChatMessage(id, role, listOf(content), time)

  private val turn =
    listOf(
      message("user", "user", 1000),
      message("commentary", "assistant", 2000),
      message("call", "assistant", 3000, ChatMessageContent(type = "toolCall", toolActivity = ChatToolActivity("c", "bash", "pwd", "ok", false))),
      message("final", "assistant", 5000),
      message("next", "user", 6000),
    )

  private fun timeline(expanded: Boolean) = prepareChatHistory(turn, "main", "main").buildTimeline(0, emptyList(), null, expandedWorkKeys = if (expanded) setOf("final") else emptySet())

  @Test
  fun userBubbleIsNeutralAndReadableInEveryFamily() {
    val palettes = AppearanceThemeFamily.entries.flatMap { listOf(it to true, it to false) }
    assertEquals(22, palettes.size)
    val selected = mutableStateOf(palettes.first())
    lateinit var colors: ClawColors
    composeRule.setContent {
      ClawDesignTheme(family = selected.value.first, dark = selected.value.second) { colors = ClawTheme.colors }
    }
    for (palette in palettes) {
      composeRule.runOnIdle { selected.value = palette }
      composeRule.waitForIdle()
      val bubble = colors.chatUserBubble
      assertEquals("$palette bubble must be opaque so tables can fade into it", 1f, bubble.alpha, 0f)
      for ((name, ink) in listOf(
        "text" to colors.text,
        "caption" to colors.captionColorOn(bubble),
        "failure" to colors.statusColorOn(colors.danger, bubble),
      )) {
        val ratio = contrastRatio(ink, bubble)
        assertTrue("$palette $name in the user bubble is $ratio:1", ratio >= 4.5f)
      }
      // A neutral wash only moves the canvas toward the text color; it never adds a hue of its own.
      for (channel in listOf<(Color) -> Float>({ it.red }, { it.green }, { it.blue })) {
        val low = minOf(channel(colors.canvas), channel(colors.text)) - 0.01f
        val high = maxOf(channel(colors.canvas), channel(colors.text)) + 0.01f
        assertTrue("$palette bubble must stay between canvas and text", channel(bubble) in low..high)
      }
    }
  }

  @Test
  fun onlyTheStepsOfAnExpandedSummaryShareTheRail() {
    assertEquals(emptySet<String>(), timeline(expanded = false).workRowKeys)
    val expanded = timeline(expanded = true)
    assertEquals(setOf("message:commentary", "tools:user"), expanded.workRowKeys)
    assertTrue(expanded.items.map(::chatTimelineItemKey).containsAll(expanded.workRowKeys))
  }

  @Test
  fun turnsBreatheWhileWorkedStepsStayTogether() {
    val timeline = timeline(expanded = true)

    fun gapBelow(key: String): Float {
      val index = timeline.items.indexOfFirst { chatTimelineItemKey(it) == key }
      return chatTimelineGap(timeline.items[index], timeline.items.getOrNull(index - 1), timeline.workRowKeys).value
    }
    assertEquals(20f, gapBelow("message:final"), 0f)
    assertEquals(4f, gapBelow("message:commentary"), 0f)
    assertEquals(4f, gapBelow("worked:final"), 0f)
    assertEquals("The newest row meets the composer directly", 0f, gapBelow("message:next"), 0f)
  }

  @Test
  fun workedSummaryNamesFailuresInRedWithoutABanner() {
    val item =
      mutableStateOf(
        ChatTimelineItem.WorkedSummary("final", 4000, expanded = false, outcomes = mapOf(WorkedToolOutcome.Failed to 1, WorkedToolOutcome.Skipped to 1)),
      )
    lateinit var colors: ClawColors
    composeRule.setContent {
      ClawDesignTheme(dark = true) {
        colors = ClawTheme.colors
        Box(Modifier.width(360.dp).background(ClawTheme.colors.canvas).testTag("row")) {
          ChatWorkedSummary(item.value) { item.value = item.value.copy(expanded = !item.value.expanded) }
        }
      }
    }
    val summary = composeRule.onNode(hasText("Worked for 4s") and hasClickAction()).assertIsDisplayed()
    summary.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Collapsed"))
    val bounds = summary.getUnclippedBoundsInRoot()
    assertTrue("The quiet row keeps a full touch target", (bounds.bottom - bounds.top).value >= 48f)
    val layouts = mutableListOf<TextLayoutResult>()
    composeRule.onNodeWithText("1 tool failed · 1 tool skipped", useUnmergedTree = true).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { assertTrue(it(layouts)) }
    val label = layouts.single().layoutInput
    val span = label.text.spanStyles.single { it.item.color != Color.Unspecified }
    assertEquals("1 tool failed", label.text.substring(span.start, span.end))
    assertEquals(colors.statusColorOn(colors.danger, colors.canvas), span.item.color)
    assertEquals(colors.captionColorOn(colors.canvas), label.style.color)
    val pixels = composeRule.onNodeWithTag("row").captureToImage().toPixelMap()
    assertEquals("No banner or divider spans the row", colors.canvas.toArgb(), pixels[pixels.width - 1, pixels.height - 1].toArgb())
    summary.performClick()
    composeRule.onNode(hasText("Worked for 4s") and hasClickAction()).assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Expanded"))
  }

  @Test
  fun railPaintsOneContinuousHairlineBesideTheSteps() {
    var canvas = Color.Unspecified
    composeRule.setContent {
      ClawDesignTheme(dark = true) {
        canvas = ClawTheme.colors.canvas
        Box(
          Modifier
            .width(100.dp)
            .height(60.dp)
            .background(ClawTheme.colors.canvas)
            .testTag("rail"),
        ) {
          Box(Modifier.fillMaxWidth().height(40.dp).chatWorkRail(extendBelow = 20.dp))
        }
      }
    }
    val image = composeRule.onNodeWithTag("rail").captureToImage()
    val bitmap = image.asAndroidBitmap()
    val painted = (0 until bitmap.width).filter { x -> (0 until bitmap.height).all { y -> bitmap.getPixel(x, y) != canvas.toArgb() } }
    assertTrue("One hairline runs through the gap to the next step: $painted", painted.isNotEmpty() && painted.size <= 2 && painted.all { it in 7..8 })
    assertFalse("Nothing else is painted", (12 until bitmap.width).any { x -> bitmap.getPixel(x, 10) != canvas.toArgb() })
  }
}
