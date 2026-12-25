package ai.openclaw.app.ui.sessions

import ai.openclaw.app.i18n.nativeString
import ai.openclaw.app.ui.SessionFilter
import ai.openclaw.app.ui.design.ClawCircleIconButton
import ai.openclaw.app.ui.design.ClawDot
import ai.openclaw.app.ui.design.ClawFilterChoice
import ai.openclaw.app.ui.design.ClawFilterGroup
import ai.openclaw.app.ui.design.ClawFilterSheet
import ai.openclaw.app.ui.design.ClawIcons
import ai.openclaw.app.ui.design.ClawSheetController
import ai.openclaw.app.ui.design.ClawSheetReset
import ai.openclaw.app.ui.design.ClawTheme
import ai.openclaw.app.ui.design.rememberClawSheetController
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

internal data class SessionViewOptions(
  val status: SessionFilter = SessionFilter.Recent,
  val newest: Boolean = true,
  val folders: Boolean = true,
) {
  val modified get() = this != SessionViewOptions()

  fun encode() = listOf(status.name, newest, folders).joinToString(":")

  companion object {
    fun decode(raw: String?): SessionViewOptions {
      val parts = raw?.split(':') ?: return SessionViewOptions()
      return SessionViewOptions(
        status = SessionFilter.entries.firstOrNull { it.name == parts.first() } ?: SessionFilter.Recent,
        newest = parts.getOrNull(1)?.toBooleanStrictOrNull() ?: true,
        folders = parts.getOrNull(2)?.toBooleanStrictOrNull() ?: true,
      )
    }
  }
}

internal fun sessionStatusLabel(status: SessionFilter): String =
  when (status) {
    SessionFilter.Recent -> nativeString("Active")
    SessionFilter.Current -> nativeString("Current")
    SessionFilter.Snoozed -> nativeString("Snoozed")
    SessionFilter.Automations -> nativeString("Automations")
    SessionFilter.Archived -> nativeString("Archived")
  }

/** Collects the sheet's chip groups; callers add theirs with [Choices]. */
internal class SessionFilterGroups {
  val groups = mutableListOf<ClawFilterGroup>()
}

internal fun <T> SessionFilterGroups.Choices(
  title: String,
  selected: T,
  choices: List<Pair<T, String>>,
  select: (T) -> Unit,
) {
  groups += ClawFilterGroup(title, choices.map { (value, label) -> ClawFilterChoice(label, selected == value) { select(value) } })
}

@Composable
internal fun SessionFilterButton(
  options: SessionViewOptions,
  onChange: (SessionViewOptions) -> Unit,
  dotRing: Color = ClawTheme.colors.canvas,
  extraChoices: SessionFilterGroups.() -> Unit = {},
) {
  val sheet = rememberClawSheetController()
  ClawCircleIconButton(
    icon = ClawIcons.FilterLines,
    contentDescription = if (options.modified) nativeString("Filter and sort, filters applied") else nativeString("Filter and sort"),
    onClick = { sheet.open() },
    dot = ClawDot.Applied.takeIf { options.modified },
    dotRing = dotRing,
  )
  if (sheet.isOpen) SessionFilterSheet(sheet, options, onChange, extraChoices)
}

@Composable
private fun SessionFilterSheet(
  controller: ClawSheetController,
  options: SessionViewOptions,
  onChange: (SessionViewOptions) -> Unit,
  extraChoices: SessionFilterGroups.() -> Unit,
) {
  val choices =
    SessionFilterGroups().apply {
      Choices(
        nativeString("Status"),
        options.status,
        listOf(SessionFilter.Recent, SessionFilter.Current, SessionFilter.Snoozed, SessionFilter.Automations, SessionFilter.Archived).map { it to sessionStatusLabel(it) },
      ) { onChange(options.copy(status = it)) }
      Choices(
        nativeString("Sort"),
        options.newest,
        listOf(
          true to nativeString("Last updated (newest)"),
          false to nativeString("Oldest first"),
        ),
      ) { onChange(options.copy(newest = it)) }
      Choices(
        nativeString("Group by"),
        options.folders,
        listOf(
          true to nativeString("Folders"),
          false to nativeString("None"),
        ),
      ) { onChange(options.copy(folders = it)) }
      extraChoices()
    }
  ClawFilterSheet(
    controller = controller,
    title = nativeString("Filter and sort"),
    groups = choices.groups,
    reset = ClawSheetReset(nativeString("Reset"), enabled = options.modified) { onChange(SessionViewOptions()) },
    doneLabel = nativeString("Done"),
  )
}
