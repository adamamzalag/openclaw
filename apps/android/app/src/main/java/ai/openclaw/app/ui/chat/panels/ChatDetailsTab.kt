package ai.openclaw.app.ui.chat.panels

import ai.openclaw.app.chat.ChatPanelOutput
import ai.openclaw.app.chat.ChatProgressCard
import ai.openclaw.app.chat.ChatProgressRefresh
import ai.openclaw.app.chat.ChatProgressRefreshPhase
import ai.openclaw.app.chat.ChatPullRequest
import ai.openclaw.app.chat.ChatPullRequests
import ai.openclaw.app.chat.ChatSessionDetails
import ai.openclaw.app.chat.ChatWorkers
import ai.openclaw.app.chat.ChatWorkspaceAccess
import ai.openclaw.app.chat.SessionDiffSnapshot
import ai.openclaw.app.i18n.nativeString
import ai.openclaw.app.ui.chat.ChatIcons
import ai.openclaw.app.ui.chat.ChatProgressContent
import ai.openclaw.app.ui.chat.progressPosition
import ai.openclaw.app.ui.chat.workerStatusLine
import ai.openclaw.app.ui.chat.workerTitle
import ai.openclaw.app.ui.chat.workersSummary
import ai.openclaw.app.ui.design.ClawGroupedCard
import ai.openclaw.app.ui.design.ClawGroupedRow
import ai.openclaw.app.ui.design.ClawIcons
import ai.openclaw.app.ui.design.ClawSecondaryButton
import ai.openclaw.app.ui.design.ClawTheme
import ai.openclaw.app.ui.relativeSessionTime
import android.text.format.Formatter
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag

private const val SUMMARY_ROWS = 3

/** What the chat screen already knows, as opposed to what the sheet reads for itself. */
internal data class ChatDetailsChat(
  val running: Boolean = false,
  val progress: ChatProgressCard? = null,
  val progressPaused: Boolean = false,
  val progressRefresh: ChatProgressRefresh? = null,
  val workers: ChatWorkers = ChatWorkers(),
  val versions: Int = 0,
)

internal enum class ChatDetailsSection { People, Progress, Subagents, Workspace, PullRequests, Outputs, Versions }

/** Only sections with something real in them. Nothing is listed just to say it is empty. */
internal fun chatDetailsSections(
  chat: ChatDetailsChat,
  details: ChatSessionDetails?,
  diff: SessionDiffSnapshot?,
  pullRequests: ChatPullRequests?,
  outputs: List<ChatPanelOutput>?,
): List<ChatDetailsSection> =
  ChatDetailsSection.entries.filter { section ->
    when (section) {
      ChatDetailsSection.People -> details != null && (details.owner != null || details.participantCount > 0 || details.visibility != null)
      ChatDetailsSection.Progress -> chat.progress != null
      ChatDetailsSection.Subagents -> chat.workers.all.isNotEmpty() || chat.workers.unlistedActivity
      ChatDetailsSection.Workspace -> details?.branch != null || details?.folder != null || diff?.reviewable == true
      ChatDetailsSection.PullRequests -> pullRequests != null && (pullRequests.pullRequests.isNotEmpty() || pullRequests.createUrl != null)
      ChatDetailsSection.Outputs -> !outputs.isNullOrEmpty()
      ChatDetailsSection.Versions -> chat.versions > 1
    }
  }

private val SessionDiffSnapshot.reviewable: Boolean get() = unavailableReason == null

@Composable
internal fun ChatDetailsTab(
  host: ChatDetailsPanelsHost,
  access: ChatPanelAccess,
  chat: ChatDetailsChat,
  onRefreshProgress: (() -> Unit)?,
  onOpenVersions: () -> Unit,
) {
  Column(
    modifier =
      Modifier
        .fillMaxWidth()
        .testTag("chat-details-tab")
        .verticalScroll(rememberScrollState())
        .padding(horizontal = ClawTheme.spacing.sm, vertical = ClawTheme.spacing.xs),
    verticalArrangement = Arrangement.spacedBy(ClawTheme.spacing.sm),
  ) {
    when (host.state.page) {
      null -> DetailsSummary(host, access, chat, onOpenVersions)
      ChatDetailsPage.People -> PeoplePage(host.details.value ?: ChatSessionDetails())
      ChatDetailsPage.Progress -> ProgressPage(chat, onRefreshProgress)
      ChatDetailsPage.PullRequests -> PullRequestRows(host.pullRequests.value ?: ChatPullRequests(), limit = Int.MAX_VALUE)
      ChatDetailsPage.Outputs -> OutputsPage(host.outputs.value.orEmpty())
    }
  }
}

@Composable
private fun DetailsSummary(
  host: ChatDetailsPanelsHost,
  access: ChatPanelAccess,
  chat: ChatDetailsChat,
  onOpenVersions: () -> Unit,
) {
  val details = host.details.value
  val diff = host.diff.value.takeIf { access.workspace == ChatWorkspaceAccess.Allowed }
  val pulls = host.pullRequests.value
  val outputs = host.outputs.value
  val sections = chatDetailsSections(chat, details, diff, pulls, outputs)
  val loading = host.details.loading || host.diff.loading || host.outputs.loading
  if (host.details.failed) {
    ChatPanelNote(nativeString("Some details couldn’t be loaded."))
    ClawSecondaryButton(nativeString("Try again"), host::refresh, Modifier.fillMaxWidth(), enabled = !loading)
  } else if (sections.isEmpty()) {
    ChatPanelNote(
      when {
        !access.connected -> nativeString("Offline. Reconnect to your Gateway to see details.")
        loading -> nativeString("Loading details…")
        else -> nativeString("Nothing to show for this chat yet.")
      },
    )
  }
  val openReview: (() -> Unit)? = if (access.allows(ChatPanelId.Review)) ({ host.update { it.openPanel(ChatPanelId.Review) } }) else null
  sections.forEach { section ->
    key(section) {
      when (section) {
        ChatDetailsSection.People -> {
          ClawGroupedCard {
            ClawGroupedRow(
              title = nativeString("People and sharing"),
              subtitle = listOfNotNull(details?.owner, details?.visibility?.let { visibilityLabel(it) }).joinToString(" · ").ifEmpty { null },
              icon = ChatIcons.Users,
              value = details?.participantCount?.takeIf { it > 0 }?.toString(),
              onClick = { host.update { it.openPage(ChatDetailsPage.People) } },
            )
          }
        }

        ChatDetailsSection.Progress -> {
          chat.progress?.let { card -> ProgressSummary(card, chat) { host.update { it.openPage(ChatDetailsPage.Progress) } } }
        }

        ChatDetailsSection.Subagents -> {
          SubagentsSummary(host, chat.workers, canOpen = access.allows(ChatPanelId.Subagents))
        }

        ChatDetailsSection.Workspace -> {
          WorkspaceSummary(details, diff, openReview)
        }

        ChatDetailsSection.PullRequests -> {
          val all = pulls ?: ChatPullRequests()
          PullRequestRows(all, limit = SUMMARY_ROWS) { host.update { it.openPage(ChatDetailsPage.PullRequests) } }
        }

        ChatDetailsSection.Outputs -> {
          ClawGroupedCard {
            ClawGroupedRow(
              title = nativeString("Outputs"),
              icon = ChatIcons.FileText,
              value = outputs.orEmpty().size.toString(),
              onClick = { host.update { it.openPage(ChatDetailsPage.Outputs) } },
            )
          }
        }

        ChatDetailsSection.Versions -> {
          ClawGroupedCard { ClawGroupedRow(title = nativeString("Versions"), icon = ClawIcons.History, value = chat.versions.toString(), onClick = onOpenVersions) }
        }
      }
    }
  }
}

@Composable
private fun visibilityLabel(visibility: String): String =
  when (visibility) {
    "shared" -> nativeString("Shared")
    "read-only" -> nativeString("Read-only")
    "suggest" -> nativeString("Suggest")
    "draft" -> nativeString("Draft")
    else -> visibility
  }

@Composable
private fun roleLabel(role: String): String =
  when (role) {
    "admin" -> nativeString("Administrator")
    "owner" -> nativeString("Owner")
    "member" -> nativeString("Member")
    "viewer" -> nativeString("Viewer")
    else -> role
  }

@Composable
private fun PeoplePage(details: ChatSessionDetails) {
  ClawGroupedCard(header = nativeString("Sharing")) {
    details.visibility?.let { ClawGroupedRow(title = nativeString("Visibility"), value = visibilityLabel(it)) }
    details.sharingRole?.let { ClawGroupedRow(title = nativeString("Your access"), value = roleLabel(it)) }
    details.owner?.let { ClawGroupedRow(title = nativeString("Owner"), value = it) }
  }
  if (details.participantCount > 0) {
    ClawGroupedCard(header = nativeString("Participants")) {
      details.participants.forEach { ClawGroupedRow(title = it, icon = ClawIcons.Profile) }
      val unnamed = details.participantCount - details.participants.size
      if (unnamed > 0) {
        ClawGroupedRow(title = if (details.participants.isEmpty()) nativeString("\$count people", unnamed) else nativeString("\$count more", unnamed))
      }
    }
  }
}

@Composable
private fun ProgressSummary(
  card: ChatProgressCard,
  chat: ChatDetailsChat,
  onOpen: () -> Unit,
) {
  val progress = progressPosition(card, chat.running)
  val time = relativeSessionTime(card.updatedAt.takeIf { it > 0L } ?: System.currentTimeMillis())
  ClawGroupedCard(header = nativeString("Task progress")) {
    ClawGroupedRow(
      title = progress.step?.step ?: nativeString("Latest update"),
      titleMaxLines = 2,
      subtitle =
        when {
          progress.complete -> nativeString("Completed \$activityTime", time)
          chat.progressPaused -> nativeString("Paused")
          else -> nativeString("Updated \$activityTime", time)
        },
      icon = ChatIcons.ListChecks,
      value = if (card.steps.isEmpty()) null else "${progress.position}/${card.steps.size}",
      onClick = onOpen,
    )
  }
}

@Composable
private fun ProgressPage(
  chat: ChatDetailsChat,
  onRefresh: (() -> Unit)?,
) {
  val card = chat.progress
  if (card == null) {
    ChatPanelNote(nativeString("This chat has no task progress any more."))
    return
  }
  val phase = chat.progressRefresh?.phase
  ChatProgressContent(card, chat.running, chat.progressPaused, phase.takeIf { onRefresh != null })
  if (onRefresh != null) {
    ClawSecondaryButton(
      text =
        when (phase) {
          ChatProgressRefreshPhase.Pending -> nativeString("Refreshing…")
          ChatProgressRefreshPhase.Failed, ChatProgressRefreshPhase.TimedOut -> nativeString("Try again")
          ChatProgressRefreshPhase.Updated, null -> nativeString("Refresh")
        },
      onClick = onRefresh,
      modifier = Modifier.fillMaxWidth(),
      enabled = phase != ChatProgressRefreshPhase.Pending,
      icon = ClawIcons.Refresh,
    )
  }
}

@Composable
private fun SubagentsSummary(
  host: ChatDetailsPanelsHost,
  workers: ChatWorkers,
  canOpen: Boolean,
) {
  val shown = (workers.unfinished + workers.finished).take(SUMMARY_ROWS)
  val total = workers.all.size
  ClawGroupedCard(header = nativeString("Subagents")) {
    shown.forEach { worker ->
      key(worker.key) {
        ClawGroupedRow(
          title = workerTitle(worker),
          titleMaxLines = 1,
          subtitle = workerStatusLine(worker),
          icon = ChatIcons.Bot,
          onClick = if (canOpen) ({ host.update { state -> state.openPanelAt(ChatPanelId.Subagents, worker.key) } }) else null,
        )
      }
    }
    if (canOpen && (total > shown.size || shown.isEmpty())) {
      ClawGroupedRow(
        title = nativeString("All subagents"),
        subtitle = workersSummary(workers),
        value = if (total > 0) total.toString() else null,
        onClick = { host.update { it.openPanelAt(ChatPanelId.Subagents, null) } },
      )
    }
  }
}

@Composable
private fun WorkspaceSummary(
  details: ChatSessionDetails?,
  diff: SessionDiffSnapshot?,
  openReview: (() -> Unit)?,
) {
  ClawGroupedCard(header = nativeString("Workspace")) {
    (details?.branch ?: diff?.branch)?.let { branch ->
      ClawGroupedRow(
        title = branch,
        titleMaxLines = 2,
        subtitle = listOfNotNull(details?.repository, nativeString("Worktree").takeIf { details?.worktree == true }).joinToString(" · ").ifEmpty { null },
        icon = ClawIcons.Fork,
      )
    }
    details?.folder?.let { ClawGroupedRow(title = it.trimEnd('/').substringAfterLast('/').ifEmpty { it }, subtitle = it, icon = ClawIcons.Folder) }
    if (diff?.reviewable == true) {
      val count = diff.files.size
      ClawGroupedRow(
        title = nativeString("Changes"),
        subtitle = if (count == 0) nativeString("No uncommitted changes") else "+${diff.additions} −${diff.deletions}",
        icon = ChatIcons.FileDiff,
        value =
          when (count) {
            0 -> null
            1 -> nativeString("1 file")
            else -> nativeString("\$count files", count)
          },
        onClick = openReview.takeIf { count > 0 },
      )
    }
  }
}

@Composable
private fun PullRequestRows(
  pulls: ChatPullRequests,
  limit: Int,
  onShowAll: () -> Unit = {},
) {
  val uriHandler = LocalUriHandler.current
  ClawGroupedCard(header = nativeString("Pull requests")) {
    pulls.pullRequests.take(limit).forEach { pull ->
      key(pull.repository, pull.number) {
        ClawGroupedRow(
          title = pull.title.ifBlank { "#${pull.number}" },
          titleMaxLines = 2,
          subtitle = pullRequestStatus(pull),
          icon = ChatIcons.Github,
          onClick = pull.url?.let { url -> { runCatching { uriHandler.openUri(url) } } },
        )
      }
    }
    if (pulls.pullRequests.size > limit) {
      ClawGroupedRow(title = nativeString("All pull requests"), value = pulls.pullRequests.size.toString(), onClick = onShowAll)
    }
    if (pulls.pullRequests.isEmpty()) {
      pulls.createUrl?.let { url ->
        ClawGroupedRow(
          title = nativeString("Create a pull request"),
          subtitle = pulls.branch,
          icon = ChatIcons.Github,
          onClick = { runCatching { uriHandler.openUri(url) } },
        )
      }
    }
  }
}

@Composable
private fun pullRequestStatus(pull: ChatPullRequest): String {
  val state =
    when (pull.state) {
      "open" -> nativeString("Open")
      "draft" -> nativeString("Draft")
      "merged" -> nativeString("Merged")
      "closed" -> nativeString("Closed")
      else -> pull.state
    }
  val checks =
    pull.checks?.let { checks ->
      when (checks.state) {
        "failing" -> nativeString("\$count checks failing", checks.failed)
        "pending" -> nativeString("Checks running")
        "passing" -> nativeString("Checks passed")
        else -> null
      }
    }
  return listOfNotNull("${pull.repository}#${pull.number}", state, checks).joinToString(" · ")
}

/** What the chat produced, by name. Opening one stays with the message that carries it. */
@Composable
private fun OutputsPage(outputs: List<ChatPanelOutput>) {
  val context = LocalContext.current
  ClawGroupedCard {
    outputs.forEach { output ->
      key(output.id) {
        ClawGroupedRow(
          title = output.title,
          titleMaxLines = 2,
          subtitle = listOfNotNull(output.mimeType, output.sizeBytes?.let { Formatter.formatShortFileSize(context, it) }).joinToString(" · ").ifEmpty { null },
          icon = ChatIcons.FileText,
        )
      }
    }
  }
}
