package ai.openclaw.app.ui.chat

import ai.openclaw.app.ui.FoldAwareSheetState
import ai.openclaw.app.ui.design.ClawSheetContainer
import ai.openclaw.app.ui.design.ClawTheme
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

internal class ChatSheetFocus {
  var transferring = false
    private set

  fun transfer(clear: () -> Unit) {
    transferring = true
    try {
      clear()
    } finally {
      transferring = false
    }
  }
}

@Composable
internal fun rememberChatSheetLauncher(
  focus: ChatSheetFocus = remember { ChatSheetFocus() },
  current: () -> Boolean = { true },
): (() -> Unit) -> Unit {
  val keyboardController = LocalSoftwareKeyboardController.current
  val focusManager = LocalFocusManager.current
  val ime = WindowInsets.ime
  val density = LocalDensity.current
  val scope = rememberCoroutineScope()
  var pending by remember { mutableStateOf<Job?>(null) }

  return { show ->
    if (current()) {
      pending?.cancel()
      keyboardController?.hide()
      focus.transfer { focusManager.clearFocus() }
      if (ime.getBottom(density) == 0) {
        show()
      } else {
        pending =
          scope.launch {
            val started = withFrameMillis { it }
            while (ime.getBottom(density) > 0 && withFrameMillis { it } - started < 500L) {
              if (!current()) return@launch
            }
            if (current()) show()
          }
      }
    }
  }
}

/** The search, effort and attachment panes each own their scrolling and admission checks. */
@Composable
internal fun ChatComposerSheet(
  geometry: FoldAwareSheetState,
  title: String,
  admit: () -> Boolean,
  onDismiss: () -> Unit,
  showTitle: Boolean = false,
  backButton: (@Composable () -> Unit)? = null,
  content: @Composable (admit: () -> Boolean) -> Unit,
) {
  ClawSheetContainer(
    geometry = geometry,
    onDismissRequest = onDismiss,
    title = title.takeIf { showTitle && backButton == null },
    modifier = Modifier.semantics { paneTitle = title },
    scrollable = false,
  ) {
    if (backButton != null) {
      Row(
        modifier = Modifier.fillMaxWidth().padding(start = 8.dp, end = 12.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        backButton()
        Text(title, style = ClawTheme.type.title, color = ClawTheme.colors.text, modifier = Modifier.semantics { heading() })
      }
    }
    content(admit)
  }
}
