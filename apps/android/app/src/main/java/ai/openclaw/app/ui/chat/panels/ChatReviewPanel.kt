package ai.openclaw.app.ui.chat.panels

import ai.openclaw.app.i18n.nativeString
import ai.openclaw.app.ui.chat.SessionDiffContent
import ai.openclaw.app.ui.chat.SessionDiffFileView
import ai.openclaw.app.ui.chat.prepareSessionDiffFiles
import ai.openclaw.app.ui.design.ClawTheme
import ai.openclaw.app.ui.design.sheetBackground
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The existing Review viewer over the changes Details already counted. Closing it returns to the launcher. */
@Composable
internal fun ChatReviewPanel(
  host: ChatDetailsPanelsHost,
  onReference: (String) -> Unit,
) {
  val snapshot = host.diff.value
  val files by produceState<List<SessionDiffFileView>?>(null, snapshot) {
    value = snapshot?.let { withContext(Dispatchers.Default) { prepareSessionDiffFiles(it) } }
  }
  SessionDiffContent(
    snapshot = snapshot,
    files = files.orEmpty(),
    loading = (host.diff.loading && snapshot == null) || (snapshot != null && files == null),
    error = nativeString("Couldn’t load changes. Try refreshing.").takeIf { host.diff.failed && snapshot == null },
    onRefresh = host::refresh,
    onClose = { host.update { it.closePanel(ChatPanelId.Review) } },
    onReference = onReference,
    modifier = Modifier.fillMaxSize().testTag("chat-review-panel").background(ClawTheme.colors.sheetBackground),
  )
}
