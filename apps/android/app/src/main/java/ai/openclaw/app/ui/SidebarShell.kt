package ai.openclaw.app.ui

import ai.openclaw.app.ui.design.ClawMotion
import ai.openclaw.app.ui.design.ClawTheme
import ai.openclaw.app.ui.design.drawerScrim
import ai.openclaw.app.ui.design.hairlineOn
import ai.openclaw.app.ui.design.rememberClawMotionSpec
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.recalculateWindowInsets
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DrawerState
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.window.layout.DisplayFeature
import androidx.window.layout.FoldingFeature
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

internal val DrawerSwipeThreshold = 48.dp

/** Material deprecates the spec overload, but `open()` and `close()` cannot use the shared drawer timing. */
@Suppress("DEPRECATION")
internal suspend fun DrawerState.moveTo(
  target: DrawerValue,
  spec: FiniteAnimationSpec<Float>,
) = animateTo(target, spec)

/** An opening drawer that is reversed early reports Closed for both values while it is still on screen. */
internal val DrawerState.isRestingClosed: Boolean
  get() = currentValue == DrawerValue.Closed && targetValue == DrawerValue.Closed && !isAnimationRunning

internal class DrawerSwipeConnection(
  private val thresholdPx: Float,
  private val openingSign: Float,
  private val canOpen: () -> Boolean,
  private val onOpen: () -> Unit,
) : NestedScrollConnection {
  private var tracking = false
  private var travel = 0f

  fun startGesture() {
    tracking = true
    travel = 0f
  }

  fun endGesture() {
    tracking = false
  }

  override fun onPostScroll(
    consumed: Offset,
    available: Offset,
    source: NestedScrollSource,
  ): Offset {
    if (!tracking || source != NestedScrollSource.UserInput) return Offset.Zero
    if (consumed.x != 0f || !canOpen()) {
      endGesture()
      return Offset.Zero
    }
    if (available.x == 0f) return Offset.Zero
    travel = (travel + available.x * openingSign).coerceAtLeast(0f)
    if (travel == 0f) return Offset.Zero
    if (travel >= thresholdPx) {
      endGesture()
      onOpen()
    }
    return Offset(available.x, 0f)
  }
}

internal data class SidebarPaneBounds(
  val start: IntRect,
  val end: IntRect,
)

/** Physical window rectangles. Partial or additional separators retain the root safety fallback. */
internal fun sidebarPaneBounds(
  host: IntRect,
  features: List<DisplayFeature>,
  direction: LayoutDirection,
  density: Density,
): SidebarPaneBounds? {
  with(density) {
    if (host.height < 320.dp.roundToPx()) return null
    // Width alone may split only the whole safe host, never a reduced fold fallback.
    if (host.width >= 840.dp.roundToPx() && foldSafeRegion(host, features, direction) == host) {
      val sidebarWidth = 360.dp.roundToPx()
      return if (direction == LayoutDirection.Ltr) {
        SidebarPaneBounds(host.copy(right = host.left + sidebarWidth), host.copy(left = host.left + sidebarWidth))
      } else {
        SidebarPaneBounds(host.copy(left = host.right - sidebarWidth), host.copy(right = host.right - sidebarWidth))
      }
    }
  }
  val separator =
    features.filterIsInstance<FoldingFeature>().singleOrNull {
      (it.isSeparating || it.occlusionType == FoldingFeature.OcclusionType.FULL) &&
        it.orientation == FoldingFeature.Orientation.VERTICAL &&
        it.bounds.left > host.left && it.bounds.right < host.right &&
        it.bounds.top <= host.top && it.bounds.bottom >= host.bottom
    } ?: return null
  val left = host.copy(right = separator.bounds.left)
  val right = host.copy(left = separator.bounds.right)
  val panes = if (direction == LayoutDirection.Ltr) SidebarPaneBounds(left, right) else SidebarPaneBounds(right, left)
  with(density) {
    // Reserve a usable navigation header and a phone-width destination, not a fixed drawer width.
    if (panes.start.width < 280.dp.roundToPx() || panes.end.width < 320.dp.roundToPx()) {
      return null
    }
  }
  if (foldSafeRegion(left, features, direction) != left || foldSafeRegion(right, features, direction) != right) return null
  return panes
}

@Suppress("DEPRECATION")
internal suspend fun DrawerState.moveSidebar(
  target: DrawerValue,
  animationsEnabled: Boolean,
) {
  if (animationsEnabled) {
    animateTo(target, ClawMotion.spec(ClawMotion.DrawerDurationMs, animationsEnabled))
  } else {
    snapTo(target)
  }
}

@Composable
internal fun SidebarNavigationShell(
  drawerState: DrawerState,
  sidebarPanes: SidebarPaneBounds? = null,
  sidebarBand: IntRect? = null,
  gesturesEnabled: Boolean = true,
  drawerContent: @Composable () -> Unit,
  content: @Composable () -> Unit,
) {
  val currentSidebar by rememberUpdatedState(drawerContent)
  val sidebar = remember { movableContentOf { currentSidebar() } }
  val swipeScope = rememberCoroutineScope()
  val openingSign = if (LocalLayoutDirection.current == LayoutDirection.Ltr) 1f else -1f
  val swipeThresholdPx = with(LocalDensity.current) { DrawerSwipeThreshold.toPx() }
  val swipeEnabled by rememberUpdatedState(sidebarPanes == null && gesturesEnabled)
  val drawerSpec by rememberUpdatedState(rememberClawMotionSpec<Float>(ClawMotion.DrawerDurationMs))
  val drawerSwipe =
    remember(drawerState, openingSign, swipeThresholdPx) {
      DrawerSwipeConnection(
        thresholdPx = swipeThresholdPx,
        openingSign = openingSign,
        canOpen = { swipeEnabled && drawerState.isClosed },
        onOpen = { swipeScope.launch { drawerState.moveTo(DrawerValue.Open, drawerSpec) } },
      )
    }

  BoxWithConstraints(Modifier.fillMaxSize()) {
    val density = LocalDensity.current
    // The panel has its own colour and outline, so it starts below the status bar instead of running behind it.
    val safeTop = WindowInsets.safeDrawing.getTop(density)
    val bandTop = maxOf(sidebarBand?.top ?: 0, safeTop)
    val bandBottom = sidebarBand?.bottom ?: constraints.maxHeight
    val bandInsets =
      with(density) {
        PaddingValues(top = bandTop.toDp(), bottom = (constraints.maxHeight - bandBottom).toDp())
      }
    val surface = MaterialTheme.colorScheme.surfaceContainer
    val radius = ClawTheme.radii.sheetV3
    val line = ClawTheme.colors.hairlineOn(surface)
    val drawerWidth = minOf(maxWidth * 0.84f, 360.dp)
    ModalNavigationDrawer(
      scrimColor = ClawTheme.colors.drawerScrim,
      drawerState = drawerState,
      gesturesEnabled = sidebarPanes == null && gesturesEnabled,
      drawerContent = {
        // Discard predictive-Back mechanics, never the destination's layout ancestry.
        key(drawerState) {
          ModalDrawerSheet(
            drawerState = drawerState,
            drawerContainerColor = surface,
            drawerShape = RoundedCornerShape(topEnd = radius, bottomEnd = radius),
            modifier =
              Modifier
                .width(drawerWidth)
                .offset {
                  val overshoot =
                    drawerState.currentOffset
                      .takeUnless { it.isNaN() }
                      ?.roundToInt()
                      ?.coerceAtLeast(0) ?: 0
                  IntOffset(-overshoot, 0)
                }.layout { measurable, constraints ->
                  // Keep Material's real width anchors; only the stationary vertical band changes.
                  val height = (bandBottom - bandTop).coerceAtLeast(0)
                  val sheet = measurable.measure(Constraints.fixed(constraints.maxWidth, height))
                  layout(sheet.width, constraints.maxHeight) {
                    sheet.place(0, bandTop)
                  }
                }
                // Consume only the stationary band's vertical displacement. Recalculating
                // insets on the sliding sheet turns its offset into changing content padding.
                .consumeWindowInsets(bandInsets)
                .drawWithContent {
                  drawContent()
                  val stroke = 1.dp.toPx()
                  val rtl = layoutDirection == LayoutDirection.Rtl
                  val corner = radius.toPx()
                  clipRect(left = if (rtl) 0f else size.width - corner, right = if (rtl) corner else size.width) {
                    drawRoundRect(
                      color = line,
                      topLeft = Offset(stroke / 2, stroke / 2),
                      size = Size(size.width - stroke, size.height - stroke),
                      cornerRadius = CornerRadius(corner - stroke / 2),
                      style = Stroke(stroke),
                    )
                  }
                }.testTag("sidebar-drawer"),
          ) {
            // The closed empty sheet retains real measured anchors in permanent mode.
            if (sidebarPanes == null) sidebar()
          }
        }
      },
    ) {
      Box(modifier = Modifier.fillMaxSize()) {
        Layout(
          content = {
            // Keep the focused destination attached to the same parents across mode changes.
            Box(
              Modifier
                .recalculateWindowInsets()
                .clipToBounds()
                .pointerInput(drawerSwipe) {
                  awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    drawerSwipe.startGesture()
                    do {
                      val event = awaitPointerEvent(PointerEventPass.Final)
                    } while (event.changes.any { it.pressed })
                    drawerSwipe.endGesture()
                  }
                }.nestedScroll(drawerSwipe),
            ) { content() }
            if (sidebarPanes != null) {
              Box(Modifier.recalculateWindowInsets().clipToBounds().testTag("sidebar-permanent")) { sidebar() }
            }
          },
          modifier = Modifier.fillMaxSize(),
        ) { measurables, constraints ->
          val destinationBounds = sidebarPanes?.end ?: IntRect(0, 0, constraints.maxWidth, constraints.maxHeight)
          val destinationPlaceable =
            measurables[0].measure(Constraints.fixed(destinationBounds.width, destinationBounds.height))
          val sidebarPlaceable =
            sidebarPanes?.let { measurables[1].measure(Constraints.fixed(it.start.width, it.start.height)) }
          layout(constraints.maxWidth, constraints.maxHeight) {
            destinationPlaceable.place(destinationBounds.left, destinationBounds.top)
            sidebarPanes?.let { sidebarPlaceable?.place(it.start.left, it.start.top) }
          }
        }
      }
    }
  }
}
