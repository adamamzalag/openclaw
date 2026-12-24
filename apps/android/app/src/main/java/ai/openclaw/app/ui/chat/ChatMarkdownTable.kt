package ai.openclaw.app.ui.chat

import ai.openclaw.app.ui.design.ClawTheme
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.MultiContentMeasurePolicy
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

private val TABLE_COLUMN_MIN_WIDTH = 32.dp
private val TABLE_COLUMN_WRAP_WIDTH = 112.dp
private val TABLE_COLUMN_MAX_WIDTH = 240.dp
private val TABLE_FADE_WIDTH = 24.dp

internal data class ChatTableRow(
  val isHeader: Boolean,
  val cells: List<ChatTableCell>,
)

internal data class ChatTableCell(
  val text: AnnotatedString,
  val alignment: TextAlign?,
)

internal data class ChatTableColumn(
  val contentWidth: Int,
  val longestWord: Int,
)

/** Content-sized table: fits the viewport when its columns stay readable, otherwise scrolls sideways. */
@Composable
internal fun ChatMarkdownTable(
  rows: List<ChatTableRow>,
  bodyStyle: TextStyle,
  textColor: Color,
) {
  val columnCount = rows.maxOfOrNull { it.cells.size } ?: 0
  if (columnCount == 0) return
  val scrollState = rememberScrollState()
  val measurePolicy = remember(columnCount) { chatTableMeasurePolicy(columnCount) }
  Layout(
    contents =
      listOf(
        { TableCells(rows, columnCount, bodyStyle, textColor) },
        { TableRules(rows) },
      ),
    modifier =
      Modifier
        .fillMaxWidth()
        .fadeHiddenColumns(scrollState)
        .horizontalScroll(scrollState),
    measurePolicy = measurePolicy,
  )
}

@Composable
private fun TableCells(
  rows: List<ChatTableRow>,
  columnCount: Int,
  bodyStyle: TextStyle,
  textColor: Color,
) {
  for (row in rows) {
    for (column in 0 until columnCount) {
      val cell = row.cells.getOrNull(column)
      val anchor = rememberChatReaderAnchor()
      Text(
        text = cell?.text ?: AnnotatedString(""),
        textAlign = cell?.alignment,
        style = if (row.isHeader) ClawTheme.type.caption.copy(fontWeight = FontWeight.SemiBold) else bodyStyle,
        color = if (row.isHeader) ClawTheme.colors.textMuted else textColor,
        onTextLayout = anchor?.onTextLayout ?: {},
        modifier = Modifier.padding(vertical = ClawTheme.spacing.xxs).then(anchor?.modifier ?: Modifier),
      )
    }
  }
}

@Composable
private fun TableRules(rows: List<ChatTableRow>) {
  for (row in rows.dropLast(1)) {
    Box(Modifier.height(1.dp).background(if (row.isHeader) ClawTheme.colors.borderStrong else ClawTheme.colors.border))
  }
}

private fun chatTableMeasurePolicy(columnCount: Int) =
  MultiContentMeasurePolicy { (cells, rules), constraints ->
    // horizontalScroll unbounds the maximum width but keeps the viewport as the minimum.
    val viewport = constraints.minWidth
    val gap = 16.dp.roundToPx()
    val gaps = gap * (columnCount - 1)
    val textScale = fontScale.coerceAtLeast(1f)
    val minWidth = TABLE_COLUMN_MIN_WIDTH.roundToPx()
    val widths =
      chatTableColumnWidths(
        columns =
          List(columnCount) { column ->
            val columnCells = cells.indices.filter { it % columnCount == column }.map(cells::get)
            ChatTableColumn(
              contentWidth = columnCells.maxOf { it.maxIntrinsicWidth(Constraints.Infinity) },
              longestWord = columnCells.maxOf { it.minIntrinsicWidth(Constraints.Infinity) },
            )
          },
        available = viewport - gaps,
        minWidth = minWidth,
        wrapWidth = (TABLE_COLUMN_WRAP_WIDTH.toPx() * textScale).roundToInt(),
        // Keep any one column narrower than the viewport so it can be read without scrolling.
        maxWidth = (TABLE_COLUMN_MAX_WIDTH.toPx() * textScale).roundToInt().coerceAtMost(viewport * 4 / 5).coerceAtLeast(minWidth),
      )
    val rowPlaceables = cells.mapIndexed { index, cell -> cell.measure(Constraints.fixedWidth(widths[index % columnCount])) }.chunked(columnCount)
    val tableWidth = (widths.sum() + gaps).coerceAtLeast(viewport)
    val ruleConstraints = Constraints.fitPrioritizingWidth(tableWidth, tableWidth, 0, Constraints.Infinity)
    val rulePlaceables = rules.map { it.measure(ruleConstraints) }
    val height = rowPlaceables.sumOf { row -> row.maxOf { it.height } } + rulePlaceables.sumOf { it.height }
    layout(tableWidth, height) {
      var y = 0
      rowPlaceables.forEachIndexed { rowIndex, row ->
        var x = 0
        row.forEachIndexed { column, cell ->
          cell.placeRelative(x, y)
          x += widths[column] + gap
        }
        y += row.maxOf { it.height }
        rulePlaceables.getOrNull(rowIndex)?.let { rule ->
          rule.placeRelative(0, y)
          y += rule.height
        }
      }
    }
  }

/**
 * Sizes columns to their content, wrapping long ones only as far as [wrapWidth] to avoid scrolling.
 * The result exceeds [available] only when the table must scroll.
 */
internal fun chatTableColumnWidths(
  columns: List<ChatTableColumn>,
  available: Int,
  minWidth: Int,
  wrapWidth: Int,
  maxWidth: Int,
): List<Int> {
  val content = columns.map { it.contentWidth }
  val preferred = content.map { it.coerceIn(minWidth, maxWidth) }
  val wrapped = columns.mapIndexed { index, column -> minOf(preferred[index], maxOf(column.longestWord, wrapWidth)) }
  return when {
    preferred.sum() <= available -> {
      // Unwrap clamped columns before padding out the ones that already fit.
      val unwrapped = growToward(preferred, content, available)
      share(unwrapped, unwrapped, available - unwrapped.sum())
    }

    wrapped.sum() <= available -> {
      growToward(wrapped, preferred, available)
    }

    else -> {
      preferred
    }
  }
}

private fun growToward(
  widths: List<Int>,
  targets: List<Int>,
  available: Int,
): List<Int> {
  val room = widths.zip(targets) { width, target -> (target - width).coerceAtLeast(0) }
  val spare = minOf((available - widths.sum()).toLong(), room.sumOf { it.toLong() })
  return share(widths, room, spare.toInt())
}

/** Hands out exactly [spare] pixels by weight; cumulative rounding leaves no remainder. */
private fun share(
  widths: List<Int>,
  weights: List<Int>,
  spare: Int,
): List<Int> {
  val totalWeight = weights.sumOf { it.toLong() }
  if (spare <= 0 || totalWeight == 0L) return widths
  var weightSoFar = 0L
  var shared = 0
  return widths.mapIndexed { index, width ->
    weightSoFar += weights[index]
    val target = (spare * weightSoFar / totalWeight).toInt()
    (width + target - shared).also { shared = target }
  }
}

/** Masks the trailing edge instead of painting over it, so the hint works on any chat surface. */
private fun Modifier.fadeHiddenColumns(scrollState: ScrollState): Modifier =
  graphicsLayer {
    compositingStrategy = if (scrollState.canScrollForward) CompositingStrategy.Offscreen else CompositingStrategy.Auto
  }.drawWithContent {
    drawContent()
    val hidden = scrollState.maxValue - scrollState.value
    if (hidden > 0) {
      val fade = TABLE_FADE_WIDTH.toPx().coerceAtMost(size.width)
      val rtl = layoutDirection == LayoutDirection.Rtl
      val edge = if (rtl) 0f else size.width
      drawRect(
        brush =
          Brush.horizontalGradient(
            0f to Color.Black,
            1f to Color.Black.copy(alpha = 1f - (hidden / fade).coerceAtMost(1f)),
            startX = if (rtl) fade else size.width - fade,
            endX = edge,
          ),
        topLeft = Offset(if (rtl) 0f else size.width - fade, 0f),
        size = Size(fade, size.height),
        blendMode = BlendMode.DstIn,
      )
    }
  }
