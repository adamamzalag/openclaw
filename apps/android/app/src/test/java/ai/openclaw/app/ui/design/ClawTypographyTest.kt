package ai.openclaw.app.ui.design

import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.sp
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
class ClawTypographyTest {
  @get:Rule
  val composeRule = createComposeRule()

  @Test
  fun tabularNumeralsShareOneWidthInTheBundledFont() {
    lateinit var measurer: TextMeasurer
    composeRule.setContent { measurer = rememberTextMeasurer() }
    composeRule.runOnIdle {
      for (style in listOf(ClawTheme.type.rowCaption, ClawTheme.type.sectionQuiet, ClawTheme.type.reading)) {
        fun widths(style: TextStyle) = ('0'..'9').map { measurer.measure("$it".repeat(20), style.copy(fontSize = 40.sp), softWrap = false).size.width }
        assertTrue("Manrope digits vary by default", widths(style).distinct().size > 1)
        assertEquals("Tabular digits line up", 1, widths(style.tabularNumerals()).distinct().size)
      }
    }
  }
}
