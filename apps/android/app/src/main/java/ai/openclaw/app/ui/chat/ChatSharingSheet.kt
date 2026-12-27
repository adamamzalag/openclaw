package ai.openclaw.app.ui.chat

import ai.openclaw.app.i18n.nativeString
import ai.openclaw.app.ui.design.ClawGroupedRow
import ai.openclaw.app.ui.design.ClawIcons
import ai.openclaw.app.ui.design.ClawSheetContainer
import ai.openclaw.app.ui.design.ClawSheetController
import ai.openclaw.app.ui.design.ClawTheme
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException

private fun visibilityLabel(mode: String): String =
  when (mode) {
    "shared" -> nativeString("Shared")
    "suggest" -> nativeString("Suggest")
    "read-only" -> nativeString("Read only")
    else -> nativeString("Draft")
  }

@Composable
internal fun ChatSharingSheet(
  controller: ClawSheetController,
  gateway: ChatSessionMenuGateway,
  onSelect: (String) -> Unit,
) {
  var modes by remember(gateway) { mutableStateOf<List<String>?>(null) }
  var pending by remember(gateway) { mutableStateOf<String?>(null) }
  LaunchedEffect(gateway) {
    modes =
      try {
        gateway.visibilityChoices()
      } catch (error: CancellationException) {
        throw error
      } catch (_: Exception) {
        emptyList()
      }
  }
  ClawSheetContainer(controller = controller, title = nativeString("Sharing options")) { sheet ->
    val choices = modes
    if (choices.isNullOrEmpty()) {
      Text(
        if (choices == null) nativeString("Loading") else nativeString("Sharing options unavailable"),
        modifier = Modifier.padding(20.dp),
        color = ClawTheme.colors.textMuted,
      )
    } else {
      choices.forEach { mode ->
        val selected = gateway.session.visibility == mode
        ClawGroupedRow(
          title = visibilityLabel(mode),
          icon = if (selected) ClawIcons.Check else ClawIcons.Permissions,
          onClick = if (selected) null else ({ sheet.update { pending = mode } }),
        )
      }
    }
    pending?.let { mode ->
      AlertDialog(
        onDismissRequest = { pending = null },
        title = { Text(nativeString("Change session visibility?")) },
        text = { Text(nativeString("This changes who can access this session.")) },
        dismissButton = { TextButton(onClick = { pending = null }) { Text(nativeString("Cancel")) } },
        confirmButton = {
          TextButton(onClick = { sheet.finish { onSelect(mode) } }) { Text(visibilityLabel(mode)) }
        },
      )
    }
  }
}
