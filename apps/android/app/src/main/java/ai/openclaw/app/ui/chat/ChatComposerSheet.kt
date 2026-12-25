package ai.openclaw.app.ui.chat

import ai.openclaw.app.ui.FoldAwareSheetState
import ai.openclaw.app.ui.design.ClawSheetContainer
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics

/** The search, effort and attachment panes each own their scrolling and admission checks. */
@Composable
internal fun ChatComposerSheet(
  geometry: FoldAwareSheetState,
  title: String,
  admit: () -> Boolean,
  onDismiss: () -> Unit,
  content: @Composable (admit: () -> Boolean) -> Unit,
) {
  ClawSheetContainer(
    geometry = geometry,
    onDismissRequest = onDismiss,
    modifier = Modifier.semantics { paneTitle = title },
    scrollable = false,
  ) {
    content(admit)
  }
}
