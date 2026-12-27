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

internal enum class SessionGrouping {
  Category,
  Project,
  Person,
  None,
}

private fun SessionGrouping.label(): String =
  when (this) {
    SessionGrouping.Category -> nativeString("Category")
    SessionGrouping.Project -> nativeString("Project")
    SessionGrouping.Person -> nativeString("Person")
    SessionGrouping.None -> nativeString("None")
  }

internal data class SessionViewOptions(
  val status: SessionFilter = SessionFilter.Recent,
  val newest: Boolean = true,
  val grouping: SessionGrouping = SessionGrouping.Category,
  val automations: Boolean = false,
  val system: Boolean = false,
  val hideEmpty: Boolean = false,
  val preview: Boolean = false,
) {
  constructor(
    status: SessionFilter = SessionFilter.Recent,
    newest: Boolean = true,
    folders: Boolean,
  ) : this(status, newest, if (folders) SessionGrouping.Category else SessionGrouping.None)

  val folders get() = grouping == SessionGrouping.Category
  val modified get() = this != SessionViewOptions()
  val extended get() = status == SessionFilter.All || grouping == SessionGrouping.Person || grouping == SessionGrouping.Project || automations || system || hideEmpty || preview

  fun summary(): String =
    listOfNotNull(
      sessionStatusLabel(status),
      grouping.label(),
      if (newest) nativeString("Newest first") else nativeString("Oldest first"),
      nativeString("Automations").takeIf { automations },
      nativeString("System").takeIf { system },
      nativeString("Hide empty groups").takeIf { hideEmpty },
      nativeString("Show preview").takeIf { preview },
    ).joinToString(" · ")

  // The first three fields remain readable by older apps.
  fun encode() = listOf(status.name, newest, folders, grouping.name, automations, system, hideEmpty, preview).joinToString(":")

  companion object {
    // Three-field preferences predate Include. Archived and Snoozed showed both kinds of thread.
    fun restore(raw: String?): SessionViewOptions {
      val options = decode(raw)
      val legacy = raw?.count { it == ':' } == 2
      return if (legacy && (options.status == SessionFilter.Archived || options.status == SessionFilter.Snoozed)) {
        options.copy(automations = true, system = true)
      } else {
        options
      }
    }

    fun decode(raw: String?): SessionViewOptions {
      val parts = raw?.split(':') ?: return SessionViewOptions()

      fun flag(
        index: Int,
        fallback: Boolean = false,
      ) = parts.getOrNull(index)?.toBooleanStrictOrNull() ?: fallback
      val legacy = if (flag(2, true)) SessionGrouping.Category else SessionGrouping.None
      return SessionViewOptions(
        status = SessionFilter.entries.firstOrNull { it.name == parts.first() } ?: SessionFilter.Recent,
        newest = flag(1, true),
        grouping = SessionGrouping.entries.firstOrNull { it.name == parts.getOrNull(3) } ?: legacy,
        automations = flag(4),
        system = flag(5),
        hideEmpty = flag(6),
        preview = flag(7),
      )
    }
  }
}

internal fun sessionStatusLabel(status: SessionFilter): String =
  when (status) {
    SessionFilter.Recent -> nativeString("Active")
    SessionFilter.All -> nativeString("All")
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
  sidebar: Boolean = false,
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
  if (sheet.isOpen) {
    val extended = androidx.compose.runtime.remember { sidebar || options.extended }
    SessionFilterSheet(sheet, options, onChange, extended, extraChoices)
  }
}

@Composable
private fun SessionFilterSheet(
  controller: ClawSheetController,
  options: SessionViewOptions,
  onChange: (SessionViewOptions) -> Unit,
  extended: Boolean,
  extraChoices: SessionFilterGroups.() -> Unit,
) {
  val choices =
    SessionFilterGroups().apply {
      val statuses =
        if (extended) {
          listOf(SessionFilter.Recent, SessionFilter.Current, SessionFilter.Snoozed, SessionFilter.Archived, SessionFilter.All) +
            listOfNotNull(SessionFilter.Automations.takeIf { options.status == it })
        } else {
          listOf(SessionFilter.Recent, SessionFilter.Current, SessionFilter.Snoozed, SessionFilter.Automations, SessionFilter.Archived)
        }
      Choices(
        nativeString("Status"),
        options.status,
        statuses.map { it to if (extended && it == SessionFilter.Automations) nativeString("Automation threads only") else sessionStatusLabel(it) },
      ) { onChange(options.copy(status = it)) }

      fun includeGroup() =
        ClawFilterGroup(
          nativeString("Include"),
          listOf(
            ClawFilterChoice(if (extended) nativeString("Automations") else nativeString("Automation threads"), options.automations) { onChange(options.copy(automations = !options.automations)) },
            ClawFilterChoice(nativeString("System"), options.system) { onChange(options.copy(system = !options.system)) },
          ),
          singleChoice = false,
        )
      if (extended && options.status != SessionFilter.Automations && options.status != SessionFilter.Current) {
        groups += includeGroup()
      }
      Choices(
        nativeString("Sort"),
        options.newest,
        listOf(
          true to nativeString("Last updated (newest)"),
          false to nativeString("Oldest first"),
        ),
      ) { onChange(options.copy(newest = it)) }
      if (extended) {
        Choices(nativeString("Group by"), options.grouping, SessionGrouping.entries.map { it to it.label() }) {
          onChange(options.copy(grouping = it))
        }
        groups +=
          ClawFilterGroup(
            nativeString("Display"),
            listOf(
              ClawFilterChoice(nativeString("Hide empty groups"), options.hideEmpty) { onChange(options.copy(hideEmpty = !options.hideEmpty)) },
              ClawFilterChoice(nativeString("Show preview"), options.preview) { onChange(options.copy(preview = !options.preview)) },
            ),
            singleChoice = false,
          )
      } else {
        Choices(
          nativeString("Group by"),
          options.folders,
          listOf(true to nativeString("Folders"), false to nativeString("None")),
        ) { onChange(options.copy(grouping = if (it) SessionGrouping.Category else SessionGrouping.None)) }
        if (options.status == SessionFilter.Archived || options.status == SessionFilter.Snoozed) groups += includeGroup()
      }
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
