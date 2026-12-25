package ai.openclaw.app.ui.chat

import ai.openclaw.app.chat.ToolDisplayConfig
import ai.openclaw.app.ui.design.ClawIcons
import androidx.compose.ui.graphics.vector.ImageVector

internal val toolIconVectors: Map<String, ImageVector> by lazy {
  mapOf(
    "arrowLeftRight" to ChatIcons.ArrowLeftRight,
    "audioLines" to ClawIcons.Waveform,
    "automations" to ClawIcons.Clock,
    "barChart" to ClawIcons.Usage,
    "bot" to ChatIcons.Bot,
    "braces" to ChatIcons.Braces,
    "brain" to ChatIcons.Brain,
    "calendarClock" to ChatIcons.CalendarClock,
    "claw" to ChatIcons.Claw,
    "clock" to ClawIcons.Clock,
    "edit" to ChatIcons.Edit,
    "fileCode" to ChatIcons.FileCode,
    "fileDiff" to ChatIcons.FileDiff,
    "fileText" to ChatIcons.FileText,
    "github" to ChatIcons.Github,
    "globe" to ChatIcons.Globe,
    "image" to ChatIcons.Image,
    "key" to ChatIcons.Key,
    "layers" to ChatIcons.Layers,
    "layoutDashboard" to ChatIcons.LayoutDashboard,
    "listChecks" to ChatIcons.ListChecks,
    "mail" to ClawIcons.Mail,
    "messageSquare" to ClawIcons.Chat,
    "mic" to ClawIcons.Mic,
    "monitor" to ClawIcons.Desktop,
    "monitorSmartphone" to ChatIcons.MonitorSmartphone,
    "music" to ChatIcons.Music,
    "palette" to ChatIcons.Palette,
    "paperclip" to ChatIcons.Paperclip,
    "pause" to ChatIcons.Pause,
    "pencil" to ClawIcons.Pencil,
    "penLine" to ChatIcons.PenLine,
    "play" to ChatIcons.Play,
    "plug" to ChatIcons.Plug,
    "puzzle" to ChatIcons.Puzzle,
    "radio" to ChatIcons.Radio,
    "search" to ClawIcons.Search,
    "send" to ChatIcons.Send,
    "settings" to ClawIcons.Settings,
    "shieldCheck" to ClawIcons.Permissions,
    "shieldQuestion" to ChatIcons.ShieldQuestion,
    "spark" to ChatIcons.Spark,
    "squareTerminal" to ChatIcons.SquareTerminal,
    "target" to ChatIcons.Target,
    "trash" to ClawIcons.Trash,
    "users" to ChatIcons.Users,
    "wrench" to ChatIcons.Wrench,
  )
}

internal fun ToolDisplayConfig.iconForTool(
  name: String,
  kind: CompletedToolKind = completedToolKind(name),
): ImageVector {
  val rowIcon =
    when (kind) {
      CompletedToolKind.Command -> "squareTerminal"
      CompletedToolKind.Read -> "fileText"
      CompletedToolKind.Edit -> "pencil"
      CompletedToolKind.Write -> "fileCode"
      CompletedToolKind.Search -> "search"
      CompletedToolKind.Fetch -> "globe"
      CompletedToolKind.Progress, CompletedToolKind.Other -> null
    }
  val icon = rowIcon ?: tools[name.trim().lowercase()]?.icon ?: fallback.icon
  return toolIconVectors[icon] ?: toolIconVectors.getValue("puzzle")
}
