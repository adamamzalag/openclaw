package ai.openclaw.app.ui

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h800dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ScrollEdgeFadeTest {
  @get:Rule
  val composeRule = createComposeRule()

  @Test
  fun bottomFadeCoversOnlyHiddenContentAndLetsTouchesThrough() {
    val scroll = ScrollState(0)
    var taps = 0
    composeRule.setContent {
      Box(Modifier.size(100.dp).background(Color.White).testTag("list")) {
        Column(
          Modifier
            .size(100.dp)
            .scrollEdgeFade(Color.White, top = false) { (scroll.maxValue - scroll.value).toFloat() }
            .verticalScroll(scroll),
        ) {
          Box(
            Modifier
              .fillMaxWidth()
              .height(300.dp)
              .background(Color.Black)
              .clickable { taps++ },
          )
        }
      }
    }

    fun shade(y: Int): Float {
      val image = composeRule.onNodeWithTag("list").captureToImage()
      return image.toPixelMap()[50, y].red
    }

    assertTrue("The last pixel dissolves into the footer", shade(99) > 0.9f)
    assertTrue("The fade is gradual", shade(90) in 0.3f..0.7f)
    assertEquals("Content above the fade is untouched", 0f, shade(78), 0.01f)
    composeRule.onNodeWithTag("list").performTouchInput { click(Offset(50f, 95f)) }
    composeRule.runOnIdle { assertEquals("The fade never takes a touch", 1, taps) }
    composeRule.runOnIdle { runBlocking { scroll.scrollTo(scroll.maxValue) } }
    assertEquals("The end of the list is not dimmed", 0f, shade(99), 0.01f)
  }
}
