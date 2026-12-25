package ai.openclaw.app.ui.design

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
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
class ClawTopBarTest {
  @get:Rule
  val composeRule = createComposeRule()

  @Test
  fun compactControlsKeepFullTouchTargetsAndAnnounceTheirDot() {
    var clicks = 0
    composeRule.setContent {
      ClawDesignTheme {
        ClawTopBar(
          title = "Threads",
          modifier = Modifier.testTag("bar"),
          navigation = { ClawCircleIconButton(ClawIcons.MenuTwoLine, "Open menu", onClick = { clicks++ }) },
          actions = {
            ClawCircleIconButton(ClawIcons.FilterLines, "Filter", onClick = {}, dot = ClawDot.Applied, dotDescription = "Filters applied")
          },
        )
      }
    }
    assertEquals(56f, bounds("bar").height, 0.5f)
    for (label in listOf("Open menu", "Filter")) {
      val target = composeRule.onNodeWithContentDescription(label).fetchSemanticsNode().boundsInRoot
      assertTrue("$label target is $target", target.width >= 48f && target.height >= 48f)
    }
    composeRule
      .onNodeWithContentDescription("Filter")
      .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Filters applied"))
    composeRule.onNodeWithContentDescription("Open menu").performTouchInput { click(Offset(1f, height / 2f)) }
    assertEquals("The edge outside the painted circle still responds", 1, clicks)
  }

  @Test
  fun floatingControlsPaintTheCardSurfaceInsideFullTouchTargets() {
    val dark = mutableStateOf(false)
    val clicks = mutableListOf<String>()
    composeRule.setContent {
      ClawDesignTheme(dark = dark.value) {
        ClawTopBar(
          title = "Threads",
          modifier = Modifier.background(ClawTheme.colors.canvas).testTag("bar"),
          navigation = { ClawFloatingIconButton(ClawIcons.MenuTwoLine, "Open menu", onClick = { clicks += "menu" }) },
          actions = {
            ClawFloatingPill {
              ClawCircleIconButton(ClawIcons.Search, "Search", onClick = { clicks += "search" })
              ClawCircleIconButton(ClawIcons.FolderPlus, "New folder", onClick = { clicks += "folder" })
            }
            ClawFloatingIconButton(ClawIcons.Close, "Unavailable", onClick = { error("disabled") }, enabled = false)
          },
        )
      }
    }
    assertEquals(56f, bounds("bar").height, 0.5f)
    for (theme in listOf(false, true)) {
      composeRule.runOnIdle { dark.value = theme }
      val colors = clawColorsForTheme(dark = theme, accentArgb = null)
      val pixels = composeRule.onNodeWithTag("bar").captureToImage().toPixelMap()
      for (label in listOf("Open menu", "Search", "New folder", "Unavailable")) {
        val target = composeRule.onNodeWithContentDescription(label).fetchSemanticsNode().boundsInRoot
        assertTrue("$label target is $target", target.width >= 48f && target.height >= 48f)
        assertEquals("$label sits on the card surface", colors.surface, pixels[target.center.x.toInt(), target.top.toInt() + 8])
      }
    }
    composeRule.onNodeWithContentDescription("Open menu").performTouchInput { click(Offset(1f, height / 2f)) }
    composeRule.onNodeWithContentDescription("Search").performTouchInput { click(Offset(width / 2f, 1f)) }
    composeRule.onNodeWithContentDescription("New folder").performClick()
    assertEquals("Edges outside the painted shape still respond", listOf("menu", "search", "folder"), clicks)
    composeRule.onNodeWithContentDescription("Unavailable").assertIsNotEnabled()
  }

  @Test
  fun floatingControlsAreLevelWithTheCardsInAFiftySixTallBar() {
    composeRule.setContent {
      ClawDesignTheme {
        ClawTopBar(
          title = "Settings",
          modifier = Modifier.testTag("bar"),
          navigation = { ClawFloatingIconButton(ClawIcons.ArrowLeft, "Back", onClick = {}) },
          actions = { ClawFloatingIconButton(ClawIcons.Search, "Search", onClick = {}) },
        )
      }
    }
    assertEquals(56f, bounds("bar").height, 0.5f)
    // The painted circle sits 4dp inside its 48dp touch target.
    val back = composeRule.onNodeWithContentDescription("Back").fetchSemanticsNode().boundsInRoot
    val search = composeRule.onNodeWithContentDescription("Search").fetchSemanticsNode().boundsInRoot
    assertEquals(16f, back.left + 4f, 0.5f)
    assertEquals(344f, search.right - 4f, 0.5f)
  }

  @Test
  fun theFiltersAppliedDotIsTheSelectionMarker() {
    composeRule.setContent {
      ClawDesignTheme { ClawCircleIconButton(ClawIcons.FilterLines, "Filter", onClick = {}, dot = ClawDot.Applied) }
    }
    val pixels = composeRule.onNodeWithContentDescription("Filter").captureToImage().toPixelMap()
    val marker = clawColorsForTheme(dark = true, accentArgb = null).selectionMarker
    assertTrue((0 until pixels.width).any { x -> (0 until pixels.height).any { y -> pixels[x, y] == marker } })
  }

  @Test
  fun centeredTitleIgnoresUnevenActionsAndLongTitlesStopBeforeThem() {
    val title = mutableStateOf("Main")
    val alignment = mutableStateOf(ClawTopBarTitleAlignment.Center)
    var opened = 0
    composeRule.setContent {
      ClawDesignTheme {
        ClawTopBar(
          title = title.value,
          subtitle = "Arlona",
          modifier = Modifier.testTag("bar"),
          titleAlignment = alignment.value,
          onTitleClick = { opened++ },
          titleClickLabel = "Chat info",
          navigation = { ClawCircleIconButton(ClawIcons.MenuTwoLine, "Open menu", onClick = {}) },
          actions = {
            ClawCircleIconButton(ClawIcons.Search, "Search", onClick = {})
            ClawCircleIconButton(ClawIcons.MoreHorizontal, "More", onClick = {})
          },
        )
      }
    }

    fun titleBounds() = composeRule.onNode(hasText("Arlona") and hasClickAction()).fetchSemanticsNode().boundsInRoot
    assertEquals(bounds("bar").center.x, titleBounds().center.x, 1f)
    composeRule.onNode(hasText("Arlona") and hasClickAction()).performClick()
    assertEquals(1, opened)
    assertTrue(titleBounds().height >= 48f)

    composeRule.runOnIdle { title.value = "A very long conversation title that cannot fit on a phone" }
    for (next in ClawTopBarTitleAlignment.entries) {
      composeRule.runOnIdle { alignment.value = next }
      val text = titleBounds()
      val menu = composeRule.onNodeWithContentDescription("Open menu").fetchSemanticsNode().boundsInRoot
      val search = composeRule.onNodeWithContentDescription("Search").fetchSemanticsNode().boundsInRoot
      assertTrue("$next title $text overlaps a control", text.left >= menu.right && text.right <= search.left)
    }
  }

  @Test
  fun aOneCharacterTitleStillHasAFullTouchTarget() {
    val alignment = mutableStateOf(ClawTopBarTitleAlignment.Start)
    composeRule.setContent {
      ClawDesignTheme { ClawTopBar(title = "I", titleAlignment = alignment.value, onTitleClick = {}) }
    }
    for (next in ClawTopBarTitleAlignment.entries) {
      composeRule.runOnIdle { alignment.value = next }
      val target = composeRule.onNode(hasText("I") and hasClickAction()).fetchSemanticsNode().size
      assertTrue("$next title target is $target", target.width >= 48 && target.height >= 48)
    }
  }

  @Test
  fun centeredTitleFallsBackToStartWhenCrowdedByTrailingActions() {
    composeRule.setContent {
      ClawDesignTheme {
        ClawTopBar(
          title = "I",
          modifier = Modifier.width(320.dp).testTag("bar"),
          titleAlignment = ClawTopBarTitleAlignment.Center,
          onTitleClick = {},
          navigation = { ClawCircleIconButton(ClawIcons.MenuTwoLine, "Open menu", onClick = {}) },
          actions = {
            ClawCircleIconButton(ClawIcons.Search, "Search", onClick = {})
            ClawCircleIconButton(ClawIcons.FilterLines, "Filter", onClick = {})
            ClawCircleIconButton(ClawIcons.MoreHorizontal, "More", onClick = {})
          },
        )
      }
    }
    val title = composeRule.onNode(hasText("I") and hasClickAction()).fetchSemanticsNode().boundsInRoot
    val menu = composeRule.onNodeWithContentDescription("Open menu").fetchSemanticsNode().boundsInRoot
    val search = composeRule.onNodeWithContentDescription("Search").fetchSemanticsNode().boundsInRoot
    assertTrue("Crowded clickable title keeps 48dp touch target, got $title", title.width >= 48f && title.height >= 48f)
    assertTrue("Crowded clickable title stays between menu $menu and search $search, got $title", title.left >= menu.right && title.right <= search.left)
    assertEquals("Falls back to start alignment beside navigation", menu.right, title.left, 1f)
  }

  private fun bounds(tag: String) = composeRule.onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot
}
