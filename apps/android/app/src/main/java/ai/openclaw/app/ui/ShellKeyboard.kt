package ai.openclaw.app.ui

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.material3.DrawerState
import androidx.compose.material3.DrawerValue
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController

/** Puts the keyboard away, then drops focus. In that order the field still owns the input session being hidden. */
@Composable
internal fun rememberInputRelease(): () -> Unit {
  val keyboard = LocalSoftwareKeyboardController.current
  val focus = LocalFocusManager.current
  return remember(keyboard, focus) {
    {
      keyboard?.hide()
      focus.clearFocus(force = true)
    }
  }
}

/**
 * Material keeps the drawer's target at Closed until a drag is well under way, so a finger that has
 * already pulled it past [dragOrigin] counts as well. Movement without a finger does not: a
 * rotation moves the closed drawer too.
 */
internal fun isSidebarOpening(
  target: DrawerValue,
  offset: Float,
  dragOrigin: Float?,
): Boolean = target == DrawerValue.Open || (dragOrigin != null && offset > dragOrigin)

/** Runs [release] once each time [drawer] starts to open, and leaves fields inside the open drawer alone. */
@Composable
internal fun Modifier.releaseInputWhenSidebarOpens(
  drawer: DrawerState,
  release: () -> Unit,
): Modifier {
  var dragOrigin by remember(drawer) { mutableStateOf<Float?>(null) }
  val currentRelease by rememberUpdatedState(release)
  LaunchedEffect(drawer) {
    snapshotFlow { isSidebarOpening(drawer.targetValue, drawer.currentOffset, dragOrigin) }
      .collect { opening -> if (opening) currentRelease() }
  }
  return pointerInput(drawer) {
    awaitEachGesture {
      awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
      dragOrigin = drawer.currentOffset
      try {
        do {
          val event = awaitPointerEvent(PointerEventPass.Initial)
        } while (event.changes.any { it.pressed })
      } finally {
        dragOrigin = null
      }
    }
  }
}
