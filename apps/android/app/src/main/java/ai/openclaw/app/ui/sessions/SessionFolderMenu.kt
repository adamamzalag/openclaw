package ai.openclaw.app.ui.sessions

import ai.openclaw.app.MainViewModel
import ai.openclaw.app.chat.ChatSelection
import ai.openclaw.app.chat.ChatSessionEntry
import ai.openclaw.app.chat.FolderEdit
import ai.openclaw.app.chat.FolderOwner
import ai.openclaw.app.i18n.nativeString
import ai.openclaw.app.ui.SessionDeleteDialog
import ai.openclaw.app.ui.SessionTextDialog
import ai.openclaw.app.ui.design.ClawActionSheet
import ai.openclaw.app.ui.design.ClawCircleIconButton
import ai.openclaw.app.ui.design.ClawIcons
import ai.openclaw.app.ui.design.ClawPlainIconButton
import ai.openclaw.app.ui.design.ClawSheetAction
import ai.openclaw.app.ui.design.ClawTheme
import ai.openclaw.app.ui.design.rememberClawSheetRequests
import ai.openclaw.app.ui.sessionPresentationTitle
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.Text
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

/** Both belong to the [owner] they were opened for; another Gateway or agent does not inherit them. */
private sealed interface FolderSheet {
  val owner: FolderOwner

  data class Pick(
    override val owner: FolderOwner,
    val session: ChatSessionEntry,
  ) : FolderSheet

  data class Menu(
    override val owner: FolderOwner,
    val name: String,
    val group: Boolean,
  ) : FolderSheet
}

private sealed interface FolderDialog {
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

private fun folderDialogSaver(
  owner: FolderOwner,
  chatSelection: ChatSelection?,
): Saver<FolderDialog?, ArrayList<String>> {
  val identity =
    listOf(
      owner.gatewayId.orEmpty(),
      owner.epoch.toString(),
      owner.agentId.orEmpty(),
      chatSelection?.owner?.gatewayStableId.orEmpty(),
      chatSelection?.owner?.agentId.orEmpty(),
      chatSelection?.owner?.sessionKey.orEmpty(),
      chatSelection?.generation?.toString().orEmpty(),
    )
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
  val openMenu: (name: String, group: Boolean) -> Unit,
)

@Composable
internal fun sessionFolderActions(
  viewModel: MainViewModel,
  onOpenChat: () -> Unit,
  chatSelection: ChatSelection? = null,
): SessionFolderActions {
  val gateway by viewModel.activeGatewayStableId.collectAsState()
  val epoch by viewModel.gatewayCatalogRevision.collectAsState()
  val agent by viewModel.chatSessionOwnerAgentId.collectAsState()
  val defaultAgent by viewModel.gatewayDefaultAgentId.collectAsState()
  val catalog by viewModel.sessionGroupCatalog.collectAsState()
  val sessions by viewModel.chatSessions.collectAsState()
  val owner = FolderOwner(gateway, epoch, agent ?: defaultAgent)
  val names = (catalog.orderedNames + sessions.mapNotNull { it.category?.trim()?.takeIf(String::isNotEmpty) }.distinct().sortedWith(String.CASE_INSENSITIVE_ORDER)).distinct()
  val saver = remember(owner, chatSelection) { folderDialogSaver(owner, chatSelection) }
  var dialog by rememberSaveable(owner, chatSelection, stateSaver = saver) { mutableStateOf<FolderDialog?>(null) }
  val sheets = rememberClawSheetRequests<FolderSheet>()
  return key(owner, chatSelection) {
    fun submit(edit: FolderEdit) {
      dialog = null
      if (chatSelection != null && !viewModel.isCurrentChatSelection(chatSelection.owner, chatSelection.generation)) return
      viewModel.editFolder(owner, edit, onOpenChat)
    }
    when (val target = sheets.shown?.takeIf { it.owner == owner }) {
      is FolderSheet.Pick -> {
        val session = target.session
        val current = session.category?.trim()?.takeIf(String::isNotEmpty)

        fun assign(name: String?) = submit(FolderEdit.Assign(session.key, name, expectedSessionId = session.sessionId))
        ClawActionSheet(
          controller = sheets.controller,
          title = nativeString("Move to folder"),
          subtitle = sessionPresentationTitle(session) { nativeString("Main thread") },
          groups =
            listOf(
              buildList {
                add(ClawSheetAction(nativeString("New folder"), ClawIcons.FolderPlus) { dialog = FolderDialog.Create(session.key, session.sessionId) })
                if (current != null) add(ClawSheetAction(nativeString("Remove from folder"), ClawIcons.Close) { assign(null) })
              },
              names.map { name ->
                ClawSheetAction(name, ClawIcons.Folder, selected = name == current) { if (name != current) assign(name) }
              },
            ),
        )
      }

      is FolderSheet.Menu -> {
        val name = target.name
        val index = names.indexOf(name)
        ClawActionSheet(
          controller = sheets.controller,
          title = name,
          groups =
            listOf(
              listOf(ClawSheetAction(nativeString("New chat in folder"), ClawIcons.Plus) { submit(FolderEdit.NewChat(name)) }),
              buildList {
                add(
                  ClawSheetAction(if (target.group) nativeString("Rename group…") else nativeString("Rename"), ClawIcons.Pencil) {
                    dialog = FolderDialog.Rename(name, target.group)
                  },
                )
                if (!catalog.localOnly) {
                  add(ClawSheetAction(nativeString("Move up"), ClawIcons.ArrowUp, enabled = index > 0) { submit(FolderEdit.Move(name, up = true)) })
                  add(
                    ClawSheetAction(nativeString("Move down"), ClawIcons.ArrowDown, enabled = index >= 0 && index < names.lastIndex) {
                      submit(FolderEdit.Move(name, up = false))
                    },
                  )
                }
              },
              listOf(
                ClawSheetAction(
                  if (target.group) nativeString("Delete group…") else nativeString("Delete folder"),
                  ClawIcons.Trash,
                  destructive = true,
                ) { dialog = FolderDialog.Delete(name, target.group) },
              ),
            ),
        )
      }

      null -> {}
    }
    when (val target = dialog) {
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
      pick = { sheets.show(FolderSheet.Pick(owner, it)) },
      openMenu = { name, group -> sheets.show(FolderSheet.Menu(owner, name, group)) },
    )
  }
}

@Composable
internal fun SessionFolderMenu(
  name: String,
  actions: SessionFolderActions,
  showTitle: Boolean = false,
) {
  val label = nativeString("Folder actions: \$name", name)
  if (!showTitle) {
    ClawCircleIconButton(ClawIcons.MoreHorizontal, label, { actions.openMenu(name, false) })
    return
  }
  Row(verticalAlignment = Alignment.CenterVertically) {
    Box(
      Modifier.weight(1f).heightIn(min = ClawTheme.spacing.touchTarget).combinedClickable(
        onClick = { actions.openMenu(name, false) },
        onLongClick = { actions.openMenu(name, true) },
      ),
      contentAlignment = Alignment.CenterStart,
    ) { Text(name, style = ClawTheme.type.section, color = ClawTheme.colors.textMuted) }
    ClawPlainIconButton(ClawIcons.MoreHorizontal, label, { actions.openMenu(name, false) })
  }
}
