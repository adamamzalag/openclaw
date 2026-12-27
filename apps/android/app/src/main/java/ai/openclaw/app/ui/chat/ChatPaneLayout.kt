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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.layout.onSizeChanged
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

private enum class ChatPaneSlot { Header, Composer, Status, Transcript }

/** What the last line keeps above the dock at rest. The fade spans exactly this before the dock begins. */
internal val ChatDockClearance = 12.dp

/** Lifts a row that was jumped to over the floating jump control, measured from the resting line. */
internal val ChatJumpClearance = 44.dp

/** The least conversation a keyboard, reply and pills may leave before the dock gives up rows of its own. */
internal val ChatReadingFloor = 120.dp

/** Below this the reply and the pills share one row instead of stacking. */
internal val ChatComfortableReading = 200.dp

/**
 * The one dock boundary. The list rests this far from the bottom, and [chatDockInsetPx] takes the clearance back off
 * for scrolling, text selection and the jump control, so all of them agree on where the dock starts.
 */
internal fun chatDockContentPadding(dockInset: Dp): Dp = if (dockInset > 0.dp) dockInset + ChatDockClearance else 3.dp

internal fun chatDockInsetPx(
  beforeContentPadding: Int,
  clearance: Int,
): Int = (beforeContentPadding - clearance).coerceAtLeast(0)

@Composable
internal fun ChatPaneLayout(
  tabletopPanes: TabletopPaneBounds?,
  features: List<DisplayFeature>,
  minimumInputHeight: Dp,
  minimumHeaderHeight: Dp,
  minimumReaderHeight: Dp,
  composerStripHeight: Dp,
  composerReplyHeight: Dp,
  touchTarget: Dp,
  modifier: Modifier = Modifier,
  header: @Composable (compact: Boolean, tabletop: Boolean) -> Unit,
  transcript: @Composable (dockInset: Dp, dockFade: Modifier) -> Unit,
  status: @Composable () -> Unit,
  composer: @Composable (compact: Boolean, tabletop: Boolean, dockHeight: Dp, inputModifier: Modifier) -> Unit,
) {
  val inputHeight = remember { mutableIntStateOf(0) }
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
    val replyFloor = if (composerReplyHeight > 0.dp) composerReplyHeight.roundToPx() + gap else 0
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
      // A reply can share the pills' row, but the message it answers keeps the whole reading floor above it, besides the
      // row for notices and commands.
      val contextFloor = if (tabletop) stripFloor else maxOf(stripFloor, replyFloor)
      val replyReading = if (tabletop || replyFloor == 0) 0 else ChatReadingFloor.roundToPx()
      val compact = lowerHeight < inputFloor + statusFloor * 2 + headerExcess + contextFloor + replyReading + topPadding + padding + gap * 2
      val inset = if (tabletop || !compact) padding else 0
      val topInset = if (tabletop || !compact) topPadding else 0
      val spacing = if (tabletop || !compact) gap else 0

      fun measureSlot(
        slot: ChatPaneSlot,
        bounds: Constraints,
        content: @Composable () -> Unit,
      ) = subcompose(slot, content).single().measure(bounds)

      val upperHeight = (upperBounds.height - topInset - inset).coerceAtLeast(0)
      val bottomInset = if (compact && !tabletop) (lowerBounds.height - headerFloor - inputFloor).coerceIn(0, padding) else inset
      val lowerAvailable = (lowerBounds.height - (if (tabletop) inset else topInset) - bottomInset).coerceAtLeast(0)
      val headerLimit = if (tabletop) headerFloor else (lowerAvailable - inputFloor).coerceAtLeast(0)
      val headerPlaceable =
        measureSlot(ChatPaneSlot.Header, Constraints.fixedWidth(upperBounds.width).copy(maxHeight = headerLimit)) {
          Box { header(compact, tabletop) }
        }
      val headerGap = if (headerPlaceable.height > 0) spacing else 0
      val composerLimit =
        if (tabletop) lowerAvailable else (lowerAvailable - headerPlaceable.height - headerGap - spacing).coerceAtLeast(0)
      // The dock grows only into what the reading floor leaves. Its own minimum (input, one pill or reply row and, outside
      // compact mode, one row of notices or commands) comes first only where the pane cannot hold both.
      val dockFloor = inputFloor + if (compact) replyFloor else contextFloor + statusFloor
      val readingLimit = composerLimit - ChatReadingFloor.roundToPx()
      val dockLimit =
        when {
          tabletop || readingLimit >= dockFloor -> if (tabletop) composerLimit else readingLimit

          // A pane this short has no floor to keep, so the draft may use what there is.
          compact && replyFloor == 0 -> composerLimit

          else -> dockFloor.coerceAtMost(composerLimit)
        }
      val composerPlaceable =
        measureSlot(ChatPaneSlot.Composer, Constraints.fixedWidth(lowerBounds.width).copy(maxHeight = composerLimit)) {
          Box { composer(compact, tabletop, dockLimit.toDp(), Modifier.onSizeChanged { inputHeight.intValue = it.height }) }
        }
      val statusLimit =
        if (tabletop) (upperHeight - headerPlaceable.height - headerGap - readerFloor - spacing).coerceAtLeast(0) else 0
      val statusPlaceable =
        measureSlot(ChatPaneSlot.Status, Constraints.fixedWidth(upperBounds.width).copy(maxHeight = statusLimit)) {
          Box(Modifier.clipToBounds().verticalScroll(rememberScrollState())) {
            if (tabletop) Column { status() }
          }
        }
      val statusGap = if (statusPlaceable.height > 0) spacing else 0
      val readerTop = upperBounds.top + topInset + headerPlaceable.height + headerGap
      val composerTop = lowerBounds.bottom - bottomInset - composerPlaceable.height
      val overlay = !compact && !tabletop
      val readerBottom =
        when {
          tabletop -> upperBounds.bottom - inset - statusPlaceable.height - statusGap
          overlay -> upperBounds.bottom
          else -> composerTop - spacing
        }
      val readerHeight = (readerBottom - readerTop).coerceAtLeast(0)
      val dockInset = if (overlay) composerPlaceable.height + bottomInset else 0
      val readerPlaceable =
        measureSlot(ChatPaneSlot.Transcript, Constraints.fixed(upperBounds.width, readerHeight)) {
          val canvas = ClawTheme.colors.canvas
          val dockFade =
            Modifier
              .testTag("chat-transcript-dock-fade")
              .drawWithCache {
                val clearance = ChatDockClearance.toPx()
                val start = size.height - dockInset - clearance
                val inputOffset = (dockInset - bottomInset - inputHeight.intValue).coerceAtLeast(0)
                val length = clearance + inputOffset + 16.dp.toPx()
                val pills = composerStripHeight > 0.dp
                val underPills = clearance + 28.dp.toPx()
                val stops =
                  buildList {
                    add(0f to canvas.copy(alpha = 0f))
                    add(clearance / length to canvas.copy(alpha = if (pills) 0.72f else 0.82f))
                    if (pills && underPills < length) add(underPills / length to canvas.copy(alpha = 0.92f))
                    add(1f to canvas)
                  }
                val brush = Brush.verticalGradient(*stops.toTypedArray(), startY = start, endY = start + length)
                onDrawBehind { drawRect(brush) }
              }
          Box(Modifier.recalculateWindowInsets().clipToBounds().testTag("chat-transcript")) {
            transcript(dockInset.toDp(), dockFade)
            Box(
              Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .height(20.dp)
                .background(Brush.verticalGradient(0f to canvas, 1f to canvas.copy(alpha = 0f)))
                .testTag("chat-transcript-top-fade"),
            )
          }
        }
      headerPlaceable.place(upperBounds.left, upperBounds.top + topInset)
      readerPlaceable.place(upperBounds.left, readerTop)
      statusPlaceable.place(upperBounds.left, upperBounds.bottom - inset - statusPlaceable.height)
      composerPlaceable.place(lowerBounds.left, composerTop)
    }
  }
}
