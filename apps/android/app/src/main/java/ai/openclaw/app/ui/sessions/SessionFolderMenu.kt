package ai.openclaw.app.ui.sessions

import ai.openclaw.app.MainViewModel
import ai.openclaw.app.chat.ChatSessionEntry
import ai.openclaw.app.chat.FolderEdit
import ai.openclaw.app.chat.FolderOwner
import ai.openclaw.app.i18n.nativeString
import ai.openclaw.app.ui.AppAlertDialog
import ai.openclaw.app.ui.AppDropdownMenu
import ai.openclaw.app.ui.SessionDeleteDialog
import ai.openclaw.app.ui.SessionMenuItem
import ai.openclaw.app.ui.SessionTextDialog
import ai.openclaw.app.ui.design.ClawCircleIconButton
import ai.openclaw.app.ui.design.ClawIcons
import ai.openclaw.app.ui.design.ClawPlainIconButton
import ai.openclaw.app.ui.design.ClawTheme
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier

private sealed interface FolderDialog {
  data class Pick(
    val session: ChatSessionEntry,
  ) : FolderDialog

  /** With a [key], the new folder receives that session, still identified by the [sessionId] it was picked with. */
  data class Create(
    val key: String? = null,
    val sessionId: String? = null,
  ) : FolderDialog

  data class Rename(
    val name: String,
    val group: Boolean,
  ) : FolderDialog

  data class Delete(
    val name: String,
    val group: Boolean,
  ) : FolderDialog
}

private fun folderDialogSaver(owner: FolderOwner): Saver<FolderDialog?, ArrayList<String>> {
  val identity = listOf(owner.gatewayId.orEmpty(), owner.epoch.toString(), owner.agentId.orEmpty())
  return Saver(
    save = {
      val fields =
        when (it) {
          is FolderDialog.Rename -> arrayListOf("rename", it.name, it.group.toString())
          is FolderDialog.Delete -> arrayListOf("delete", it.name, it.group.toString())
          is FolderDialog.Create -> arrayListOf("create", it.key.orEmpty(), it.sessionId.orEmpty())
          else -> null
        }
      fields?.apply { addAll(identity) }
    },
    restore = {
      if (it.takeLast(identity.size) != identity) return@Saver null
      when (it.first()) {
        "rename" -> FolderDialog.Rename(it[1], it[2].toBoolean())
        "delete" -> FolderDialog.Delete(it[1], it[2].toBoolean())
        "create" -> FolderDialog.Create(it[1].ifEmpty { null }, it[2].ifEmpty { null })
        else -> null
      }
    },
  )
}

internal class SessionFolderActions(
  val names: List<String>,
  val local: Boolean,
  val create: () -> Unit,
  val pick: (ChatSessionEntry) -> Unit,
  val rename: (String, Boolean) -> Unit,
  val delete: (String, Boolean) -> Unit,
  val submit: (FolderEdit) -> Unit,
)

@Composable
internal fun sessionFolderActions(
  viewModel: MainViewModel,
  onOpenChat: () -> Unit,
): SessionFolderActions {
  val gateway by viewModel.activeGatewayStableId.collectAsState()
  val epoch by viewModel.gatewayCatalogRevision.collectAsState()
  val agent by viewModel.chatSessionOwnerAgentId.collectAsState()
  val defaultAgent by viewModel.gatewayDefaultAgentId.collectAsState()
  val catalog by viewModel.sessionGroupCatalog.collectAsState()
  val sessions by viewModel.chatSessions.collectAsState()
  val owner = FolderOwner(gateway, epoch, agent ?: defaultAgent)
  val names = (catalog.orderedNames + sessions.mapNotNull { it.category?.trim()?.takeIf(String::isNotEmpty) }.distinct().sortedWith(String.CASE_INSENSITIVE_ORDER)).distinct()
  val saver = remember(owner) { folderDialogSaver(owner) }
  var dialog by rememberSaveable(owner, stateSaver = saver) { mutableStateOf<FolderDialog?>(null) }
  return key(owner) {
    fun submit(edit: FolderEdit) {
      dialog = null
      viewModel.editFolder(owner, edit, onOpenChat)
    }
    when (val target = dialog) {
      is FolderDialog.Pick -> {
        AppAlertDialog(
          onDismissRequest = { dialog = null },
          containerColor = ClawTheme.colors.surfaceRaised,
          title = { Text(nativeString("Move to folder"), style = ClawTheme.type.title) },
          text = {
            val session = target.session
            Column(
              Modifier.verticalScroll(rememberScrollState()),
            ) {
              SessionMenuItem(nativeString("New folder")) { dialog = FolderDialog.Create(session.key, session.sessionId) }
              if (!session.category.isNullOrBlank()) {
                SessionMenuItem(nativeString("Remove from folder")) { submit(FolderEdit.Assign(session.key, null, expectedSessionId = session.sessionId)) }
              }
              names.forEach { name ->
                SessionMenuItem(name, enabled = session.category != name) { submit(FolderEdit.Assign(session.key, name, expectedSessionId = session.sessionId)) }
              }
            }
          },
          confirmButton = { TextButton(onClick = { dialog = null }) { Text(nativeString("Cancel")) } },
        )
      }

      is FolderDialog.Create -> {
        SessionTextDialog(
          title = if (catalog.localOnly) nativeString("New folder on this device") else nativeString("New folder"),
          stateKey = "new",
          initialValue = "",
          confirmLabel = nativeString("Create"),
          allowEmpty = false,
          onDismiss = { dialog = null },
          onConfirm = {
            val name = it.trim()
            submit(if (target.key == null) FolderEdit.Create(name) else FolderEdit.Assign(target.key, name, create = true, expectedSessionId = target.sessionId))
          },
        )
      }

      is FolderDialog.Rename -> {
        SessionTextDialog(
          title = if (target.group) nativeString("Rename group") else nativeString("Rename folder"),
          stateKey = target.name,
          initialValue = target.name,
          confirmLabel = nativeString("Rename"),
          allowEmpty = false,
          onDismiss = { dialog = null },
          onConfirm = {
            dialog = null
            if (it.trim() != target.name) submit(FolderEdit.Rename(target.name, it.trim()))
          },
        )
      }

      is FolderDialog.Delete -> {
        SessionDeleteDialog(
          title = if (target.group) nativeString("Delete group?") else nativeString("Delete folder?"),
          text = nativeString("Threads in \"\$group\" are kept and move back to Ungrouped.", target.name),
          onDismiss = { dialog = null },
          onConfirm = { submit(FolderEdit.Delete(target.name)) },
        )
      }

      null -> {}
    }
    SessionFolderActions(
      names,
      catalog.localOnly,
      create = { dialog = FolderDialog.Create() },
      pick = { dialog = FolderDialog.Pick(it) },
      rename = { name, group -> dialog = FolderDialog.Rename(name, group) },
      delete = { name, group -> dialog = FolderDialog.Delete(name, group) },
      submit = ::submit,
    )
  }
}

@Composable
internal fun NewFolderButton(actions: SessionFolderActions) {
  ClawPlainIconButton(
    icon = Icons.Default.CreateNewFolder,
    contentDescription = nativeString("New folder"),
    onClick = actions.create,
  )
}

@Composable
internal fun SessionFolderMenu(
  name: String,
  actions: SessionFolderActions,
  showTitle: Boolean = false,
) {
  var open by remember(name) { mutableStateOf(false) }
  var group by remember(name) { mutableStateOf(false) }

  fun show(longPress: Boolean) {
    group = longPress
    open = true
  }
  val index = actions.names.indexOf(name)
  Row(verticalAlignment = Alignment.CenterVertically) {
    if (showTitle) {
      Box(
        Modifier.weight(1f).heightIn(min = ClawTheme.spacing.touchTarget).combinedClickable(
          onClick = { show(false) },
          onLongClick = { show(true) },
        ),
        contentAlignment = Alignment.CenterStart,
      ) { Text(name, style = ClawTheme.type.section, color = ClawTheme.colors.textMuted) }
    }
    Box {
      val label = nativeString("Folder actions: \$name", name)
      if (showTitle) {
        ClawPlainIconButton(icon = Icons.Default.MoreHoriz, contentDescription = label, onClick = { show(false) })
      } else {
        ClawCircleIconButton(ClawIcons.MoreHorizontal, label, { show(false) })
      }
      AppDropdownMenu(expanded = open, onDismissRequest = { open = false }) {
        SessionMenuItem(nativeString("New chat in folder")) {
          open = false
          actions.submit(FolderEdit.NewChat(name))
        }
        SessionMenuItem(if (group) nativeString("Rename group…") else nativeString("Rename")) {
          open = false
          actions.rename(name, group)
        }
        if (!actions.local) {
          SessionMenuItem(nativeString("Move up"), enabled = index > 0) {
            open = false
            actions.submit(FolderEdit.Move(name, up = true))
          }
          SessionMenuItem(nativeString("Move down"), enabled = index >= 0 && index < actions.names.lastIndex) {
            open = false
            actions.submit(FolderEdit.Move(name, up = false))
          }
        }
        SessionMenuItem(if (group) nativeString("Delete group…") else nativeString("Delete folder")) {
          open = false
          actions.delete(name, group)
        }
      }
    }
  }
}
