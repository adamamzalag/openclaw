package ai.openclaw.app.ui.chat

import ai.openclaw.app.ui.TabletopPaneBounds
import ai.openclaw.app.ui.design.ClawTheme
import ai.openclaw.app.ui.foldSafeRegion
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.recalculateWindowInsets
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.round
import androidx.window.layout.DisplayFeature

@Composable
internal fun ChatPaneLayout(
  tabletopPanes: TabletopPaneBounds?,
  features: List<DisplayFeature>,
  minimumInputHeight: Dp,
  minimumHeaderHeight: Dp,
  minimumReaderHeight: Dp,
  composerStripHeight: Dp,
  touchTarget: Dp,
  modifier: Modifier = Modifier,
  header: @Composable (compact: Boolean, tabletop: Boolean) -> Unit,
  transcript: @Composable () -> Unit,
  status: @Composable () -> Unit,
  composer: @Composable (compact: Boolean, tabletop: Boolean) -> Unit,
) {
  SubcomposeLayout(modifier.fillMaxSize()) { constraints ->
    val width = constraints.maxWidth
    val height = constraints.maxHeight
    val padding = 10.dp.roundToPx()
    val topPadding = 4.dp.roundToPx()
    val gap = 8.dp.roundToPx()
    val inputFloor = minimumInputHeight.roundToPx()
    val headerFloor = minimumHeaderHeight.roundToPx()
    val readerFloor = minimumReaderHeight.roundToPx()
    val statusFloor = touchTarget.roundToPx()
    val stripFloor = if (composerStripHeight > 0.dp) composerStripHeight.roundToPx() + gap else 0
    val widthFloor = 320.dp.roundToPx()
    layout(width, height) {
      // This host is already inside scaffold/IME padding. Translate window facts only here.
      val origin = coordinates?.positionInWindow()?.round() ?: IntOffset.Zero
      val host = IntRect(origin, IntSize(width, height))
      val upper = tabletopPanes?.upper?.intersect(host)
      val lower = tabletopPanes?.lower?.intersect(host)
      val tabletop =
        upper != null && lower != null &&
          upper.width >= widthFloor && lower.width >= widthFloor &&
          upper.height >= headerFloor + readerFloor + statusFloor + topPadding + padding + gap * 2 &&
          lower.height >= inputFloor + padding * 2
      val fallback = if (tabletop) host else foldSafeRegion(host, features, layoutDirection)
      val upperBounds = (if (tabletop) checkNotNull(upper) else fallback).translate(-origin)
      val lowerBounds = (if (tabletop) checkNotNull(lower) else fallback).translate(-origin)
      val lowerHeight = lowerBounds.height - if (tabletop) padding * 2 else 0
      // Notices, slash commands and the plan share what the header, pill strip and input leave.
      // Without a usable row for them, compact mode moves them and the strip into Details.
      val headerExcess = if (tabletop) 0 else (headerFloor - statusFloor).coerceAtLeast(0)
      val compact = lowerHeight < inputFloor + statusFloor * 2 + headerExcess + stripFloor + topPadding + padding + gap * 2
      val inset = if (tabletop || !compact) padding else 0
      val topInset = if (tabletop || !compact) topPadding else 0
      val spacing = if (tabletop || !compact) gap else 0
      subcompose(Unit) {
        Layout(
          content = {
            Box { header(compact, tabletop) }
            val canvas = ClawTheme.colors.canvas
            Box(Modifier.recalculateWindowInsets().clipToBounds().testTag("chat-transcript")) {
              transcript()
              Box(
                Modifier
                  .align(Alignment.TopCenter)
                  .fillMaxWidth()
                  .height(20.dp)
                  .background(Brush.verticalGradient(0f to canvas, 1f to canvas.copy(alpha = 0f)))
                  .testTag("chat-transcript-top-fade"),
              )
            }
            Box(Modifier.clipToBounds().verticalScroll(rememberScrollState())) {
              if (tabletop) Column { status() }
            }
            Box { composer(compact, tabletop) }
          },
        ) { measurables, _ ->
          val upperHeight = (upperBounds.height - topInset - inset).coerceAtLeast(0)
          val bottomInset = if (compact && !tabletop) (lowerBounds.height - headerFloor - inputFloor).coerceIn(0, padding) else inset
          val lowerAvailable = (lowerBounds.height - (if (tabletop) inset else topInset) - bottomInset).coerceAtLeast(0)
          val headerLimit = if (tabletop) headerFloor else (lowerAvailable - inputFloor).coerceAtLeast(0)
          val headerPlaceable =
            measurables[0].measure(Constraints(minWidth = upperBounds.width, maxWidth = upperBounds.width, maxHeight = headerLimit))
          val headerGap = if (headerPlaceable.height > 0) spacing else 0
          // The input gets its real remaining height before transcript or auxiliary content.
          val composerLimit =
            if (tabletop) lowerAvailable else (lowerAvailable - headerPlaceable.height - headerGap - spacing).coerceAtLeast(0)
          val composerPlaceable =
            measurables[3].measure(Constraints(minWidth = lowerBounds.width, maxWidth = lowerBounds.width, maxHeight = composerLimit))
          val statusLimit =
            if (tabletop) (upperHeight - headerPlaceable.height - headerGap - readerFloor - spacing).coerceAtLeast(0) else 0
          val statusPlaceable =
            measurables[2].measure(Constraints(minWidth = upperBounds.width, maxWidth = upperBounds.width, maxHeight = statusLimit))
          val statusGap = if (statusPlaceable.height > 0) spacing else 0
          val readerHeight =
            (
              (if (tabletop) upperHeight else lowerAvailable) - headerPlaceable.height - headerGap - statusPlaceable.height - statusGap -
                if (tabletop) 0 else composerPlaceable.height + spacing
            ).coerceAtLeast(0)
          val readerPlaceable = measurables[1].measure(Constraints.fixed(upperBounds.width, readerHeight))
          layout(width, height) {
            headerPlaceable.place(upperBounds.left, upperBounds.top + topInset)
            readerPlaceable.place(upperBounds.left, upperBounds.top + topInset + headerPlaceable.height + headerGap)
            statusPlaceable.place(upperBounds.left, upperBounds.bottom - inset - statusPlaceable.height)
            composerPlaceable.place(lowerBounds.left, lowerBounds.bottom - bottomInset - composerPlaceable.height)
          }
        }
      }.single().measure(Constraints.fixed(width, height)).place(0, 0)
    }
  }
}
