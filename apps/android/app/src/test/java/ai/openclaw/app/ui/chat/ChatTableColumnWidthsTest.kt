package ai.openclaw.app.ui.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatTableColumnWidthsTest {
  @Test
  fun `columns that fit fill the viewport in proportion to their content`() {
    assertEquals(listOf(100, 200), widths(300, column(50), column(100)))
  }

  @Test
  fun `tiny columns keep the minimum width when the table scrolls`() {
    assertEquals(listOf(32, 240, 240), widths(200, column(10), column(900), column(900)))
  }

  @Test
  fun `spare width unwraps a clamped column before padding short ones`() {
    assertEquals(listOf(40, 460), widths(500, column(40), column(900)))
  }

  @Test
  fun `long text wraps to avoid scrolling while it stays readable`() {
    assertEquals(listOf(60, 60, 180), widths(300, column(60), column(60), column(900)))
  }

  @Test
  fun `a long word is not broken to avoid scrolling`() {
    assertEquals(listOf(100, 240), widths(300, column(100), column(900, longestWord = 220)))
  }

  @Test
  fun `fitted columns never lose or invent pixels`() {
    for (available in 200..700) {
      val widths = widths(available, column(33), column(47), column(71))
      assertEquals(available, widths.sum())
      assertTrue(widths[0] >= 33 && widths[1] >= 47 && widths[2] >= 71)
    }
  }

  private fun column(
    contentWidth: Int,
    longestWord: Int = minOf(contentWidth, 60),
  ) = ChatTableColumn(contentWidth, longestWord)

  private fun widths(
    available: Int,
    vararg columns: ChatTableColumn,
  ) = chatTableColumnWidths(columns.toList(), available, minWidth = 32, wrapWidth = 112, maxWidth = 240)
}
