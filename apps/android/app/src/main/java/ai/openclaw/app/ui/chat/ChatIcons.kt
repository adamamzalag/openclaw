package ai.openclaw.app.ui.chat

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp

// Chat-only glyphs that ClawIcons does not carry. Keep the canonical paths and 24-unit, rounded
// 2-unit strokes aligned with ui/src/components/icon-data.ts and icon-data-tools.ts.
// Lucide/Feather notices: apps/android/THIRD_PARTY_LICENSES/openclaw/licenses/Lucide.txt.
internal object ChatIcons {
  val ArrowLeftRight: ImageVector by outline(
    "ArrowLeftRight",
    "m8 3-4 4 4 4",
    "M4 7h16",
    "m16 21 4-4-4-4",
    "M20 17H4",
  )

  val Bot: ImageVector by outline(
    "Bot",
    "M12 8V4H8",
    "M6 8h12a2 2 0 0 1 2 2v8a2 2 0 0 1 -2 2h-12a2 2 0 0 1 -2 -2v-8a2 2 0 0 1 2 -2Z",
    "M2 14h2",
    "M20 14h2",
    "M15 13v2",
    "M9 13v2",
  )

  val Braces: ImageVector by outline(
    "Braces",
    "M8 3H7a2 2 0 0 0-2 2v5a2 2 0 0 1-2 2 2 2 0 0 1 2 2v5c0 1.1.9 2 2 2h1",
    "M16 21h1a2 2 0 0 0 2-2v-5c0-1.1.9-2 2-2a2 2 0 0 1-2-2V5a2 2 0 0 0-2-2h-1",
  )

  val Brain: ImageVector by outline(
    "Brain",
    "M12 5a3 3 0 1 0-5.997.125 4 4 0 0 0-2.526 5.77 4 4 0 0 0 .556 6.588A4 4 0 1 0 12 18Z",
    "M12 5a3 3 0 1 1 5.997.125 4 4 0 0 1 2.526 5.77 4 4 0 0 1-.556 6.588A4 4 0 1 1 12 18Z",
    "M15 13a4.5 4.5 0 0 1-3-4 4.5 4.5 0 0 1-3 4",
    "M17.599 6.5a3 3 0 0 0 .399-1.375",
    "M6.003 5.125A3 3 0 0 0 6.401 6.5",
    "M3.477 10.896a4 4 0 0 1 .585-.396",
    "M19.938 10.5a4 4 0 0 1 .585.396",
    "M6 18a4 4 0 0 1-1.967-.516",
    "M19.967 17.484A4 4 0 0 1 18 18",
  )

  val CalendarClock: ImageVector by outline(
    "CalendarClock",
    "M21 7.5V6a2 2 0 0 0-2-2H5a2 2 0 0 0-2 2v14a2 2 0 0 0 2 2h3.5",
    "M16 2v4",
    "M8 2v4",
    "M3 10h5",
    "M17.5 17.5 16 16.3V14",
    "M22 16a6 6 0 1 0 -12 0a6 6 0 1 0 12 0Z",
  )

  val ChevronFirst: ImageVector by outline("ChevronFirst", "m17 18-6-6 6-6M7 6v12", autoMirror = true)

  val ChevronLast: ImageVector by outline("ChevronLast", "m7 18 6-6-6-6M17 6v12", autoMirror = true)

  val ChevronLeft: ImageVector by outline("ChevronLeft", "M15 18l-6-6 6-6", autoMirror = true)

  val ChevronUp: ImageVector by outline("ChevronUp", "m18 15-6-6-6 6")

  val Claw: ImageVector by outline("Claw", "M5.61 10.69 C6.02 4.97 10.81 1.45 15.6 2 C19.4 2.6 21.8 5.2 22.6 8.2 C20.9 7.7 19.2 7.6 17.6 7.9 L16.9 6.3 L15.2 8.5 C13.88 9.24 12.69 10.4 11.98 11.63 A5.2 5.2 0 0 1 13.03 13.28 L13.5 13 L14.3 14.5 L16 12.9 L17.5 14.6 L18.4 12.8 C19.7 12.7 21 12.9 22.3 13.2 C19 18.6 14.5 20.8 10.2 20 A5.2 5.2 0 0 1 5.61 10.69 Z")

  val Cloud: ImageVector by outline("Cloud", "M17.5 19H9a7 7 0 1 1 6.71-9h1.79a4.5 4.5 0 1 1 0 9Z")

  val Cpu: ImageVector by outline(
    "Cpu",
    "M6 4h12a2 2 0 0 1 2 2v12a2 2 0 0 1 -2 2h-12a2 2 0 0 1 -2 -2v-12a2 2 0 0 1 2 -2Z",
    "M10 9h4a1 1 0 0 1 1 1v4a1 1 0 0 1 -1 1h-4a1 1 0 0 1 -1 -1v-4a1 1 0 0 1 1 -1Z",
    "M15 2v2M15 20v2M2 15h2M2 9h2M20 15h2M20 9h2M9 2v2M9 20v2",
  )

  val Download: ImageVector by outline(
    "Download",
    "M21 15v4a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-4",
    "M7 10L12 15L17 10",
    "M12 15L12 3",
  )

  val Edit: ImageVector by outline("Edit", "M11 4H4a2 2 0 0 0-2 2v14a2 2 0 0 0 2 2h14a2 2 0 0 0 2-2v-7M18.5 2.5a2.121 2.121 0 0 1 3 3L12 15l-4 1 1-4 9.5-9.5z")

  val ExternalLink: ImageVector by outline("ExternalLink", "M18 13v6a2 2 0 0 1 -2 2H5a2 2 0 0 1 -2 -2V8a2 2 0 0 1 2 -2h6M15 3h6v6M10 14L21 3")

  val FileCode: ImageVector by outline(
    "FileCode",
    "M14.5 2H6a2 2 0 0 0-2 2v16a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2V7.5L14.5 2z",
    "M14 2L14 8L20 8",
    "M10 13l-2 2 2 2M14 17l2-2-2-2",
  )

  val FileDiff: ImageVector by outline(
    "FileDiff",
    "M6 22a2 2 0 0 1-2-2V4a2 2 0 0 1 2-2h8a2.4 2.4 0 0 1 1.7.71l3.59 3.58A2.4 2.4 0 0 1 20 8v12a2 2 0 0 1-2 2z",
    "M9 10h6",
    "M12 13V7",
    "M9 17h6",
  )

  val FileText: ImageVector by outline(
    "FileText",
    "M14.5 2H6a2 2 0 0 0-2 2v16a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2V7.5L14.5 2z",
    "M14 2L14 8L20 8",
    "M16 13L8 13",
    "M16 17L8 17",
    "M10 9L8 9",
  )

  val FoldVertical: ImageVector by outline("FoldVertical", "M12 22v-6M12 8V2M4 12H2M10 12H8M16 12h-2M22 12h-2M19 9l-3 3 3 3M5 15l3-3-3-3")

  val Github: ImageVector by outline("Github", "M12 .5C5.65.5.5 5.65.5 12c0 5.08 3.29 9.39 7.86 10.91.58.11.79-.25.79-.56 0-.27-.01-1.17-.02-2.12-3.2.7-3.87-1.36-3.87-1.36-.52-1.33-1.28-1.68-1.28-1.68-1.04-.71.08-.7.08-.7 1.15.08 1.76 1.19 1.76 1.19 1.03 1.76 2.7 1.25 3.36.96.1-.75.4-1.25.72-1.54-2.55-.29-5.24-1.28-5.24-5.69 0-1.26.45-2.28 1.19-3.09-.12-.29-.52-1.46.11-3.05 0 0 .97-.31 3.18 1.18a11.1 11.1 0 0 1 5.78 0c2.21-1.49 3.18-1.18 3.18-1.18.63 1.59.23 2.76.11 3.05.74.81 1.19 1.83 1.19 3.09 0 4.42-2.7 5.39-5.26 5.68.41.35.78 1.05.78 2.12 0 1.53-.01 2.76-.01 3.14 0 .3.21.67.8.55A11.5 11.5 0 0 0 23.5 12C23.5 5.65 18.35.5 12 .5Z")

  val Globe: ImageVector by outline(
    "Globe",
    "M22 12a10 10 0 1 0 -20 0a10 10 0 1 0 20 0Z",
    "M12 2a14.5 14.5 0 0 0 0 20 14.5 14.5 0 0 0 0-20",
    "M2 12h20",
  )

  val Image: ImageVector by outline(
    "Image",
    "M5 3h14a2 2 0 0 1 2 2v14a2 2 0 0 1 -2 2h-14a2 2 0 0 1 -2 -2v-14a2 2 0 0 1 2 -2Z",
    "M11 9a2 2 0 1 0 -4 0a2 2 0 1 0 4 0Z",
    "m21 15-3.086-3.086a2 2 0 0 0-2.828 0L6 21",
  )

  val Key: ImageVector by outline(
    "Key",
    "m2 21 9.6-9.6",
    "m7.5 15.5 2.3 2.3a1 1 0 0 1 0 1.4l-2.1 2.1a1 1 0 0 1-1.4 0L4 19",
    "M21 7.5a5.5 5.5 0 1 0 -11 0a5.5 5.5 0 1 0 11 0Z",
  )

  val Layers: ImageVector by outline(
    "Layers",
    "m12 3 10 5-10 5L2 8Z",
    "m2 12 10 5 10-5M2 16l10 5 10-5",
  )

  val LayoutDashboard: ImageVector by outline(
    "LayoutDashboard",
    "M4 3h5a1 1 0 0 1 1 1v7a1 1 0 0 1 -1 1h-5a1 1 0 0 1 -1 -1v-7a1 1 0 0 1 1 -1Z",
    "M15 3h5a1 1 0 0 1 1 1v3a1 1 0 0 1 -1 1h-5a1 1 0 0 1 -1 -1v-3a1 1 0 0 1 1 -1Z",
    "M15 12h5a1 1 0 0 1 1 1v7a1 1 0 0 1 -1 1h-5a1 1 0 0 1 -1 -1v-7a1 1 0 0 1 1 -1Z",
    "M4 16h5a1 1 0 0 1 1 1v3a1 1 0 0 1 -1 1h-5a1 1 0 0 1 -1 -1v-3a1 1 0 0 1 1 -1Z",
  )

  val ListChecks: ImageVector by outline(
    "ListChecks",
    "m3 17 2 2 4-4",
    "m3 7 2 2 4-4",
    "M13 6h8",
    "M13 12h8",
    "M13 18h8",
  )

  val ListTree: ImageVector by outline("ListTree", "M21 12h-8M21 6H8M21 18h-8M3 6v4c0 1.1.9 2 2 2h3M3 10v6c0 1.1.9 2 2 2h3", autoMirror = true)

  val Lock: ImageVector by outline(
    "Lock",
    "M5 11h14a2 2 0 0 1 2 2v7a2 2 0 0 1 -2 2h-14a2 2 0 0 1 -2 -2v-7a2 2 0 0 1 2 -2Z",
    "M7 11V7a5 5 0 0 1 10 0v4",
  )

  val MapPin: ImageVector by outline(
    "MapPin",
    "M20 10c0 4.993-5.539 10.193-7.399 11.799a1 1 0 0 1-1.202 0C9.539 20.193 4 14.993 4 10a8 8 0 0 1 16 0",
    "M15 10a3 3 0 1 0-6 0a3 3 0 1 0 6 0Z",
  )

  val MonitorSmartphone: ImageVector by outline(
    "MonitorSmartphone",
    "M18 8V6a2 2 0 0 0-2-2H4a2 2 0 0 0-2 2v7a2 2 0 0 0 2 2h8",
    "M10 19v-3.96 3.15",
    "M7 19h5",
    "M18 12h2a2 2 0 0 1 2 2v6a2 2 0 0 1 -2 2h-2a2 2 0 0 1 -2 -2v-6a2 2 0 0 1 2 -2Z",
  )

  val Music: ImageVector by outline(
    "Music",
    "M9 18V5l12-2v13",
    "M9 18a3 3 0 1 0 -6 0a3 3 0 1 0 6 0Z",
    "M21 16a3 3 0 1 0 -6 0a3 3 0 1 0 6 0Z",
  )

  val Palette: ImageVector by outline(
    "Palette",
    "M12 22a1 1 0 0 1 0-20 10 9 0 0 1 10 9 5 5 0 0 1-5 5h-2.25a1.75 1.75 0 0 0-1.4 2.8l.3.4a1.75 1.75 0 0 1-1.4 2.8z",
    "M13.5 6.5h.01",
    "M17.5 10.5h.01",
    "M6.5 12.5h.01",
    "M8.5 7.5h.01",
  )

  val Paperclip: ImageVector by outline("Paperclip", "m21.44 11.05-9.19 9.19a6 6 0 0 1-8.49-8.49l8.57-8.57A4 4 0 1 1 18 8.84l-8.59 8.57a2 2 0 0 1-2.83-2.83l8.49-8.48")

  val PanelRight: ImageVector by outline(
    "PanelRight",
    "M5 3h14a2 2 0 0 1 2 2v14a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2Z",
    "M15 3v18",
  )

  val Pause: ImageVector by outline(
    "Pause",
    "M15 4h2a1 1 0 0 1 1 1v14a1 1 0 0 1 -1 1h-2a1 1 0 0 1 -1 -1v-14a1 1 0 0 1 1 -1Z",
    "M7 4h2a1 1 0 0 1 1 1v14a1 1 0 0 1 -1 1h-2a1 1 0 0 1 -1 -1v-14a1 1 0 0 1 1 -1Z",
  )

  val PenLine: ImageVector by outline("PenLine", "M12 20h9M16.5 3.5a2.121 2.121 0 0 1 3 3L7 19l-4 1 1-4L16.5 3.5z")

  val Play: ImageVector by outline("Play", "M6 3L20 12L6 21L6 3Z")

  val Plug: ImageVector by outline("Plug", "M12 22v-5M9 8V2M15 8V2M18 8v5a4 4 0 0 1-4 4h-4a4 4 0 0 1-4-4V8Z")

  val Puzzle: ImageVector by outline("Puzzle", "M19.439 7.85c-.049.322.059.648.289.878l1.568 1.568c.47.47.706 1.087.706 1.704s-.235 1.233-.706 1.704l-1.611 1.611a.98.98 0 0 1-.837.276c-.47-.07-.802-.48-.968-.925a2.501 2.501 0 1 0-3.214 3.214c.446.166.855.497.925.968a.979.979 0 0 1-.276.837l-1.61 1.61a2.404 2.404 0 0 1-1.705.707 2.402 2.402 0 0 1-1.704-.706l-1.568-1.568a1.026 1.026 0 0 0-.877-.29c-.493.074-.84.504-1.02.968a2.5 2.5 0 1 1-3.237-3.237c.464-.18.894-.527.967-1.02a1.026 1.026 0 0 0-.289-.877l-1.568-1.568A2.402 2.402 0 0 1 1.998 12c0-.617.236-1.234.706-1.704L4.23 8.77c.24-.24.581-.353.917-.303.515.076.874.54 1.02 1.02a2.5 2.5 0 1 0 3.237-3.237c-.48-.146-.944-.505-1.02-1.02a.98.98 0 0 1 .303-.917l1.526-1.526A2.402 2.402 0 0 1 11.998 2c.617 0 1.234.236 1.704.706l1.568 1.568c.23.23.556.338.877.29.493-.074.84-.504 1.02-.968a2.5 2.5 0 1 1 3.236 3.236c-.464.18-.894.527-.967 1.02Z")

  val Radio: ImageVector by outline(
    "Radio",
    "M14 12a2 2 0 1 0 -4 0a2 2 0 1 0 4 0Z",
    "M16.24 7.76a6 6 0 0 1 0 8.49m-8.48-.01a6 6 0 0 1 0-8.49m11.31-2.82a10 10 0 0 1 0 14.14m-14.14 0a10 10 0 0 1 0-14.14",
  )

  val Send: ImageVector by outline("Send", "m22 2-7 20-4-9-9-4ZM22 2 11 13", autoMirror = true)

  val Shield: ImageVector by outline("Shield", "M20 13c0 5-3.5 7.5-7.66 8.95a1 1 0 0 1-.67-.01C7.5 20.5 4 18 4 13V6a1 1 0 0 1 1-1c2 0 4.5-1.2 6.24-2.72a1.17 1.17 0 0 1 1.52 0C14.51 3.81 17 5 19 5a1 1 0 0 1 1 1z")

  val ShieldAlert: ImageVector by outline(
    "ShieldAlert",
    "M20 13c0 5-3.5 7.5-7.66 8.95a1 1 0 0 1-.67-.01C7.5 20.5 4 18 4 13V6a1 1 0 0 1 1-1c2 0 4.5-1.2 6.24-2.72a1.17 1.17 0 0 1 1.52 0C14.51 3.81 17 5 19 5a1 1 0 0 1 1 1z",
    "M12 8v4",
    "M12 16h.01",
  )

  val ShieldCog: ImageVector by outline(
    "ShieldCog",
    "m10.929 14.467-.383.924",
    "M10.929 8.923 10.546 8",
    "M13.225 8.923 13.608 8",
    "m13.607 15.391-.382-.924",
    "m14.849 10.547.923-.383",
    "m14.849 12.843.923.383",
    "M20 13c0 5-3.5 7.5-7.66 8.95a1 1 0 0 1-.67-.01C7.5 20.5 4 18 4 13V6a1 1 0 0 1 1-1c2 0 4.5-1.2 6.24-2.72a1.17 1.17 0 0 1 1.52 0C14.51 3.81 17 5 19 5a1 1 0 0 1 1 1z",
    "m9.305 10.547-.923-.383",
    "m9.305 12.843-.923.383",
    "M15.077 11.695a3 3 0 1 0 -6 0a3 3 0 1 0 6 0Z",
  )

  val ShieldLock: ImageVector by outline(
    "ShieldLock",
    "M20 9.807V6a1 1 0 0 0-1-1c-2 0-4.49-1.19-6.24-2.72a1.17 1.17 0 0 0-1.52 0C9.5 3.8 7 5 5 5a1 1 0 0 0-1 1v7c0 3.88 2.107 6.254 5 7.796",
    "M19 17v-2a2 2 0 0 0-4 0v2",
    "M14 17h6a1 1 0 0 1 1 1v3a1 1 0 0 1 -1 1h-6a1 1 0 0 1 -1 -1v-3a1 1 0 0 1 1 -1Z",
  )

  val ShieldQuestion: ImageVector by outline(
    "ShieldQuestion",
    "M20 13c0 5-3.5 7.5-7.66 8.95a1 1 0 0 1-.67-.01C7.5 20.5 4 18 4 13V6a1 1 0 0 1 1-1c2 0 4.5-1.2 6.24-2.72a1.17 1.17 0 0 1 1.52 0C14.51 3.81 17 5 19 5a1 1 0 0 1 1 1z",
    "M9.1 9a3 3 0 0 1 5.82 1c0 2-3 3-3 3",
    "M12 17h.01",
  )

  val SlidersHorizontal: ImageVector by outline(
    "SlidersHorizontal",
    "M10 5H3",
    "M12 19H3",
    "M14 3v4",
    "M16 17v4",
    "M21 12h-9",
    "M21 19h-5",
    "M21 5h-7",
    "M8 10v4",
    "M8 12H3",
  )

  val Spark: ImageVector by outline("Spark", "M9.937 15.5A2 2 0 0 0 8.5 14.063l-6.135-1.582a.5.5 0 0 1 0-.962L8.5 9.936A2 2 0 0 0 9.937 8.5l1.582-6.135a.5.5 0 0 1 .963 0L14.063 8.5A2 2 0 0 0 15.5 9.937l6.135 1.581a.5.5 0 0 1 0 .964L15.5 14.063a2 2 0 0 0-1.437 1.437l-1.582 6.135a.5.5 0 0 1-.963 0z")

  val SquareTerminal: ImageVector by outline(
    "SquareTerminal",
    "m7 11 2-2-2-2M11 13h4",
    "M5 3h14a2 2 0 0 1 2 2v14a2 2 0 0 1 -2 2h-14a2 2 0 0 1 -2 -2v-14a2 2 0 0 1 2 -2Z",
  )

  val Star: ImageVector by outline("Star", "M11.525 1.795a.53.53 0 0 1 .95 0l2.31 4.679a2.123 2.123 0 0 0 1.595 1.16l5.166.756a.53.53 0 0 1 .294.904l-3.736 3.638a2.123 2.123 0 0 0-.611 1.878l.882 5.14a.53.53 0 0 1-.771.56l-4.618-2.428a2.122 2.122 0 0 0-1.973 0L6.396 20.51a.53.53 0 0 1-.77-.56l.881-5.139a2.122 2.122 0 0 0-.611-1.879L2.16 9.295a.53.53 0 0 1 .294-.906l5.165-.755a2.122 2.122 0 0 0 1.597-1.16z")

  val SwitchCamera: ImageVector by outline(
    "SwitchCamera",
    "M11 19H6.5a4.5 4.5 0 0 1 0-9H8",
    "m8 16 3 3-3 3",
    "M13 5h4.5a4.5 4.5 0 0 1 0 9H16",
    "m16 8-3-3 3-3",
  )

  val Target: ImageVector by outline(
    "Target",
    "M12 13V2l8 4-8 4",
    "M20.561 10.222a9 9 0 1 1-12.55-5.29",
    "M8.002 9.997a5 5 0 1 0 8.9 2.02",
  )

  val Users: ImageVector by outline(
    "Users",
    "M16 21v-2a4 4 0 0 0-4-4H6a4 4 0 0 0-4 4v2",
    "M13 7a4 4 0 1 0 -8 0a4 4 0 1 0 8 0Z",
    "M22 21v-2a4 4 0 0 0-3-3.87",
    "M16 3.13a4 4 0 0 1 0 7.75",
  )

  val Video: ImageVector by outline(
    "Video",
    "m16 13 5.223 3.482a.5.5 0 0 0 .777-.416V7.87a.5.5 0 0 0-.752-.432L16 10.5",
    "M4 6h10a2 2 0 0 1 2 2v8a2 2 0 0 1-2 2H4a2 2 0 0 1-2-2V8a2 2 0 0 1 2-2Z",
  )

  val VideoOff: ImageVector by outline("VideoOff", "M10.66 6H14a2 2 0 0 1 2 2v2.5l5.248-3.062A.5.5 0 0 1 22 7.87v8.196M16 16a2 2 0 0 1-2 2H4a2 2 0 0 1-2-2V8a2 2 0 0 1 2-2h2M2 2l20 20")

  val Wrench: ImageVector by outline("Wrench", "M14.7 6.3a1 1 0 0 0 0 1.4l1.6 1.6a1 1 0 0 0 1.4 0l3.77-3.77a6 6 0 0 1-7.94 7.94l-6.91 6.91a2.12 2.12 0 0 1-3-3l6.91-6.91a6 6 0 0 1 7.94-7.94l-3.76 3.76z")

  val Zap: ImageVector by outline("Zap", "M13 2L3 14L12 14L11 22L21 10L12 10L13 2Z")

  /** The pinned state is the one filled glyph, so it differs from [Star] without a color. */
  val StarFilled: ImageVector by lazy { chatIcon("StarFilled", listOf(StarPath), filled = true) }
}

private const val StarPath = "M11.525 1.795a.53.53 0 0 1 .95 0l2.31 4.679a2.123 2.123 0 0 0 1.595 1.16l5.166.756a.53.53 0 0 1 .294.904l-3.736 3.638a2.123 2.123 0 0 0-.611 1.878l.882 5.14a.53.53 0 0 1-.771.56l-4.618-2.428a2.122 2.122 0 0 0-1.973 0L6.396 20.51a.53.53 0 0 1-.77-.56l.881-5.139a2.122 2.122 0 0 0-.611-1.879L2.16 9.295a.53.53 0 0 1 .294-.906l5.165-.755a2.122 2.122 0 0 0 1.597-1.16z"

private fun outline(
  name: String,
  vararg paths: String,
  autoMirror: Boolean = false,
): Lazy<ImageVector> = lazy { chatIcon(name, paths.toList(), autoMirror = autoMirror) }

private fun chatIcon(
  name: String,
  paths: List<String>,
  autoMirror: Boolean = false,
  filled: Boolean = false,
): ImageVector =
  ImageVector
    .Builder(name, 24.dp, 24.dp, 24f, 24f, autoMirror = autoMirror)
    .apply {
      paths.forEach { path ->
        addPath(
          pathData = PathParser().parsePathString(path).toNodes(),
          fill = if (filled) SolidColor(Color.Black) else null,
          stroke = SolidColor(Color.Black),
          strokeLineWidth = 2f,
          strokeLineCap = StrokeCap.Round,
          strokeLineJoin = StrokeJoin.Round,
        )
      }
    }.build()
