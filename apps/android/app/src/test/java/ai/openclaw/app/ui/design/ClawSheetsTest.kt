package ai.openclaw.app.ui.design

import ai.openclaw.app.AppearanceThemeFamily
import ai.openclaw.app.appearanceAccentPalette
import ai.openclaw.app.ui.testFold
import android.annotation.SuppressLint
import android.app.Activity
import android.graphics.Rect
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.window.layout.WindowInfoTracker
import androidx.window.layout.WindowInfoTrackerDecorator
import androidx.window.layout.WindowLayoutInfo
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w360dp-h800dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ClawSheetsTest {
  @get:Rule
  val composeRule = createComposeRule()

  private val features = MutableStateFlow(WindowLayoutInfo(emptyList()))
  private lateinit var controller: ClawSheetController

  @Before
  @SuppressLint("RestrictedApi")
  fun installTracker() {
    WindowInfoTracker.overrideDecorator(
      object : WindowInfoTrackerDecorator {
        override fun decorate(tracker: WindowInfoTracker): WindowInfoTracker =
          object : WindowInfoTracker by tracker {
            override fun windowLayoutInfo(activity: Activity): Flow<WindowLayoutInfo> = features
          }
      },
    )
  }

  @After
  @SuppressLint("RestrictedApi")
  fun resetTracker() = WindowInfoTracker.reset()

  @Test
  fun filterChipsMarkTheChoiceKeepTouchTargetsAndReset() {
    val sort = mutableStateOf("Recent")
    val automations = mutableStateOf(false)
    open {
      ClawFilterSheet(
        controller = it,
        title = "Filter",
        groups =
          listOf(
            ClawFilterGroup("Sort by", listOf("Recent", "Name").map { label -> ClawFilterChoice(label, sort.value == label) { sort.value = label } }),
            ClawFilterGroup(
              "Include",
              listOf(ClawFilterChoice("Automations", automations.value) { automations.value = !automations.value }),
              singleChoice = false,
            ),
          ),
        reset =
          ClawSheetReset("Reset", enabled = sort.value != "Recent") {
            sort.value = "Recent"
            automations.value = false
          },
        doneLabel = "Done",
      )
    }
    composeRule.onNodeWithText("Recent").assertIsSelected()
    composeRule.onNodeWithText("Reset").assertIsNotEnabled()
    assertEquals("Short actions share the title's row", windowBounds("Filter").center.y, windowBounds("Done").center.y, 1f)
    val restingWidth = width("Name")
    composeRule
      .onNodeWithText("Name")
      .assertIsNotSelected()
      .performClick()
      .assertIsSelected()
    composeRule.onNodeWithText("Recent").assertIsNotSelected()
    assertEquals("The selected chip gains a check beside its label", restingWidth + 22f, width("Name"), 1f)
    composeRule
      .onNodeWithText("Automations")
      .assertIsOff()
      .performClick()
      .assertIsOn()
    for (label in listOf("Recent", "Name", "Automations", "Reset", "Done")) {
      val size = composeRule.onNodeWithText(label).fetchSemanticsNode().size
      assertTrue("$label target is $size", size.height >= 48 && size.width >= 48)
    }

    composeRule.onNodeWithText("Reset").performClick()
    composeRule.onNodeWithText("Recent").assertIsSelected()
    composeRule.onNodeWithText("Automations").assertIsOff()
    assertTrue("Reset keeps the sheet open", controller.isOpen)

    composeRule.onNodeWithText("Done").performClick()
    composeRule.waitForIdle()
    assertFalse(controller.isOpen)
    composeRule.onNodeWithText("Filter").assertDoesNotExist()
  }

  @Test
  fun doneIsAccentedWhileResetStaysNeutralAndChipsTapLightly() {
    val recorder = RecordingHaptics()
    val sort = mutableStateOf("Recent")
    composeRule.setContent {
      CompositionLocalProvider(LocalHapticFeedback provides recorder) {
        ClawDesignTheme {
          controller = rememberClawSheetController()
          ClawFilterSheet(
            controller = controller,
            title = "Filter",
            groups = listOf(ClawFilterGroup("Sort by", listOf("Recent", "Name").map { label -> ClawFilterChoice(label, sort.value == label) { sort.value = label } })),
            reset = ClawSheetReset("Reset") {},
            doneLabel = "Done",
          )
        }
      }
    }
    composeRule.runOnIdle { assertTrue(controller.open()) }
    composeRule.waitForIdle()
    val colors = clawColorsForTheme(dark = true, accentArgb = null)
    assertEquals(colors.accentInkOn(colors.surface), labelColor("Done"))
    assertEquals(colors.text, labelColor("Reset"))
    composeRule.onNodeWithText("Name").performClick()
    composeRule.onNodeWithText("Name").performClick()
    composeRule.runOnIdle { assertEquals("Only a change taps", listOf(HapticFeedbackType.ContextClick), recorder.performed) }
  }

  @Test
  fun selectedChipsAndChecksStayReadableAcrossPalettesAndCustomAccents() {
    for (family in AppearanceThemeFamily.entries) {
      for (dark in listOf(false, true)) {
        for (accent in listOf(null) + appearanceAccentPalette) {
          val colors = clawColorsForTheme(dark = dark, family = family, accentArgb = accent)
          val label = "$family dark=$dark accent=${accent?.toString(16)}"
          for ((name, ink, paper) in listOf(
            Triple("chip label", colors.text, colors.sheetSelection),
            Triple("chip check and Done", colors.accentInkOn(colors.sheetSelection), colors.sheetSelection),
            Triple("row check", colors.accentInkOn(colors.sheetBackground), colors.sheetBackground),
          )) {
            val ratio = contrastRatio(ink, paper)
            assertTrue("$label $name is $ratio:1", ratio >= ClawMinimumTextContrast)
          }
        }
      }
    }
    for (dark in listOf(false, true)) {
      val claw = clawColorsForTheme(dark = dark, accentArgb = null)
      assertTrue("dark=$dark chip border", contrastRatio(claw.selectionBorder, claw.sheetBackground) >= 3f)
      assertEquals("Claw keeps its accent ink on a chip", claw.accentInkOn(claw.surface), claw.accentInkOn(claw.sheetSelection))
    }
  }

  @Test
  fun actionSheetReservesRedForDestructiveActionsAndRunsAnActionOnce() {
    val events = mutableListOf<String>()

    fun action(
      label: String,
      icon: ImageVector,
      destructive: Boolean = false,
      enabled: Boolean = true,
    ) = ClawSheetAction(label, icon, enabled = enabled, destructive = destructive) { events += label }
    open {
      ClawActionSheet(
        controller = it,
        title = "Trip plan",
        subtitle = "Updated 2m ago",
        groups =
          listOf(
            listOf(action("Pin", ClawIcons.Pin), action("Rename", ClawIcons.Pencil, enabled = false)),
            emptyList(),
            listOf(action("Archive", ClawIcons.Archive), action("Delete", ClawIcons.Trash, destructive = true)),
          ),
      )
    }
    val colors = clawColorsForTheme(dark = true, accentArgb = null)
    composeRule.onNodeWithText("Updated 2m ago", useUnmergedTree = true).assertIsDisplayed()
    assertEquals(colors.danger, labelColor("Delete"))
    for (label in listOf("Pin", "Rename", "Archive")) assertEquals(label, colors.text, labelColor(label))
    for (label in listOf("Pin", "Archive", "Delete")) {
      assertTrue(
        label,
        composeRule
          .onNodeWithText(label)
          .fetchSemanticsNode()
          .size.height >= 48,
      )
    }
    composeRule.onNodeWithText("Rename").assertIsNotEnabled()

    val archive = composeRule.onNodeWithText("Archive").fetchSemanticsNode().config[SemanticsActions.OnClick]
    composeRule.runOnIdle {
      archive.action?.invoke()
      archive.action?.invoke()
    }
    composeRule.waitForIdle()
    assertEquals(listOf("Archive"), events)
    assertFalse(controller.isOpen)
  }

  @Test
  fun largeLocalizedHeaderActionsLeaveTheWholeTitleReadable() {
    val title = "Filtrer les discussions"
    val previousFontScale = RuntimeEnvironment.getFontScale()
    RuntimeEnvironment.setFontScale(2f)
    try {
      open {
        ClawSheetContainer(
          controller = it,
          title = title,
          reset = ClawSheetReset("Réinitialiser") {},
          doneLabel = "Terminé",
        ) { Text("Contenu") }
      }
      assertEquals(2f, textLayout(title).layoutInput.density.fontScale, 0f)
      assertWholeText(title)
      composeRule.onNodeWithText(title).assertIsDisplayed()
      val heading = windowBounds(title)
      assertTrue("The title only gets ${heading.width}dp", heading.width >= 200f)
      for (label in listOf("Réinitialiser", "Terminé")) {
        composeRule.onNodeWithText(label).assertIsDisplayed()
        val action = windowBounds(label)
        assertFalse("$label $action overlaps the title $heading", action.overlaps(heading))
        assertTrue("$label $action leaves the sheet", action.left >= 0f && action.right <= 360f)
        assertTrue("$label target is $action", action.width >= 48f && action.height >= 48f)
        assertWholeText(label)
      }
      assertFalse(windowBounds("Réinitialiser").overlaps(windowBounds("Terminé")))
    } finally {
      RuntimeEnvironment.setFontScale(previousFontScale)
    }
  }

  @Test
  @Config(qualifiers = "w360dp-h240dp-mdpi")
  fun shortWindowScrollsHeaderWithBodySoNothingIsClippedOut() {
    val title = "Filtrer les discussions"
    val previousFontScale = RuntimeEnvironment.getFontScale()
    RuntimeEnvironment.setFontScale(2f)
    try {
      open {
        ClawSheetContainer(
          controller = it,
          title = title,
          reset = ClawSheetReset("Réinitialiser") {},
          doneLabel = "Terminé",
        ) { Text("Contenu final") }
      }
      val heading = windowBounds(title)
      val done = windowBounds("Terminé")
      assertFalse("Stacked header $heading overlaps actions $done", heading.overlaps(done))
      composeRule.onNodeWithText("Contenu final").performScrollTo().assertIsDisplayed()
      val body = windowBounds("Contenu final")
      assertTrue("Body must keep positive visible height in a short window, got $body", body.height > 0f)
    } finally {
      RuntimeEnvironment.setFontScale(previousFontScale)
    }
  }

  @Test
  @Config(qualifiers = "w1000dp-h1000dp-mdpi")
  fun sheetsStayClearOfASeparatingHingeAndCloseWhenNothingSafeRemains() {
    val hinge = Rect(490, 0, 510, 1000)
    features.value = WindowLayoutInfo(listOf(testFold(hinge)))
    open {
      ClawSheetContainer(controller = it, title = "Chat info", doneLabel = "Done") { Text("Body") }
    }
    for (label in listOf("Chat info", "Body", "Done")) {
      val bounds = composeRule.onNodeWithText(label).fetchSemanticsNode().boundsInWindow
      assertTrue("$label at $bounds crosses the hinge", bounds.right <= hinge.left || bounds.left >= hinge.right)
    }
    composeRule.runOnIdle { features.value = WindowLayoutInfo(listOf(testFold(Rect(0, 0, 1000, 1000)))) }
    composeRule.waitForIdle()
    assertFalse(controller.isOpen)
    composeRule.runOnIdle { assertFalse("A covered window refuses to open a sheet", controller.open()) }
  }

  private fun open(sheet: @Composable (ClawSheetController) -> Unit) {
    composeRule.setContent {
      ClawDesignTheme {
        controller = rememberClawSheetController()
        sheet(controller)
      }
    }
    composeRule.runOnIdle { assertTrue(controller.open()) }
    composeRule.waitForIdle()
  }

  private fun width(label: String) =
    composeRule
      .onNodeWithText(label)
      .fetchSemanticsNode()
      .size.width
      .toFloat()

  private fun windowBounds(label: String) = composeRule.onNodeWithText(label).fetchSemanticsNode().boundsInWindow

  private fun assertWholeText(label: String) {
    val layout = textLayout(label)
    val lastLine = layout.lineCount - 1
    assertFalse("$label is ellipsized", layout.isLineEllipsized(lastLine))
    assertFalse("$label is clipped", layout.didOverflowHeight)
    assertEquals("$label loses characters", label.length, layout.getLineEnd(lastLine, visibleEnd = true))
  }

  private fun labelColor(label: String): Color = textLayout(label).layoutInput.style.color

  private fun textLayout(label: String): TextLayoutResult {
    val layouts = mutableListOf<TextLayoutResult>()
    composeRule.onNodeWithText(label, useUnmergedTree = true).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { assertTrue(it(layouts)) }
    return layouts.single()
  }
}
