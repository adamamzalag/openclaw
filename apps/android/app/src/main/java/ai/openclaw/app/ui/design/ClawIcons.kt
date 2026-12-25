package ai.openclaw.app.ui.design

import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.graphics.vector.VectorPath
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

// Native counterparts of ui/src/components/icon-data.ts and icon-data-tools.ts. Keep the
// canonical paths and 24-unit, rounded 2-unit strokes aligned with the Web UI.
// Lucide/Feather notices: apps/android/THIRD_PARTY_LICENSES/openclaw/licenses/Lucide.txt.
internal object ClawIcons {
  val Settings: ImageVector by outline(
    "Settings",
    "M12.22 2h-.44a2 2 0 0 0-2 2v.18a2 2 0 0 1-1 1.73l-.43.25a2 2 0 0 1-2 0l-.15-.08a2 2 0 0 0-2.73.73l-.22.38a2 2 0 0 0 .73 2.73l.15.1a2 2 0 0 1 1 1.72v.51a2 2 0 0 1-1 1.74l-.15.09a2 2 0 0 0-.73 2.73l.22.38a2 2 0 0 0 2.73.73l.15-.08a2 2 0 0 1 2 0l.43.25a2 2 0 0 1 1 1.73V20a2 2 0 0 0 2 2h.44a2 2 0 0 0 2-2v-.18a2 2 0 0 1 1-1.73l.43-.25a2 2 0 0 1 2 0l.15.08a2 2 0 0 0 2.73-.73l.22-.39a2 2 0 0 0-.73-2.73l-.15-.08a2 2 0 0 1-1-1.74v-.5a2 2 0 0 1 1-1.74l.15-.09a2 2 0 0 0 .73-2.73l-.22-.38a2 2 0 0 0-2.73-.73l-.15.08a2 2 0 0 1-2 0l-.43-.25a2 2 0 0 1-1-1.73V4a2 2 0 0 0-2-2z",
    "M15 12a3 3 0 1 0-6 0a3 3 0 1 0 6 0Z",
  )

  val Profile: ImageVector by outline(
    "CircleUser",
    "M18 20a6 6 0 0 0-12 0",
    "M16 10a4 4 0 1 0-8 0a4 4 0 1 0 8 0Z",
    "M22 12a10 10 0 1 0-20 0a10 10 0 1 0 20 0Z",
  )

  val Mic: ImageVector by outline("Mic", "M12 2a3 3 0 0 0-3 3v7a3 3 0 0 0 6 0V5a3 3 0 0 0-3-3ZM19 10v2a7 7 0 0 1-14 0v-2M12 19v3")

  val Gateway: ImageVector by outline(
    "Radio",
    "M14 12a2 2 0 1 0-4 0a2 2 0 1 0 4 0Z",
    "M16.24 7.76a6 6 0 0 1 0 8.49m-8.48-.01a6 6 0 0 1 0-8.49m11.31-2.82a10 10 0 0 1 0 14.14m-14.14 0a10 10 0 0 1 0-14.14",
  )

  val Agents: ImageVector by outline(
    "Bot",
    "M12 8V4H8",
    "M6 8h12a2 2 0 0 1 2 2v8a2 2 0 0 1-2 2H6a2 2 0 0 1-2-2v-8a2 2 0 0 1 2-2Z",
    "M2 14h2M20 14h2M15 13v2M9 13v2",
  )

  val Providers: ImageVector by outline(
    "Box",
    "M21 16V8a2 2 0 0 0-1-1.73l-7-4a2 2 0 0 0-2 0l-7 4A2 2 0 0 0 3 8v8a2 2 0 0 0 1 1.73l7 4a2 2 0 0 0 2 0l7-4A2 2 0 0 0 21 16z",
    "M3.27 6.96 12 12.01 20.73 6.96M12 22.08V12",
  )

  val Approvals: ImageVector by outline(
    "BadgeCheck",
    "M3.85 8.62a4 4 0 0 1 4.78-4.77 4 4 0 0 1 6.74 0 4 4 0 0 1 4.78 4.78 4 4 0 0 1 0 6.74 4 4 0 0 1-4.77 4.78 4 4 0 0 1-6.75 0 4 4 0 0 1-4.78-4.77 4 4 0 0 1 0-6.76Z",
    "m9 12 2 2 4-4",
  )

  val Automations: ImageVector by outline(
    "CalendarClock",
    "M21 7.5V6a2 2 0 0 0-2-2H5a2 2 0 0 0-2 2v14a2 2 0 0 0 2 2h3.5",
    "M16 2v4M8 2v4M3 10h5M17.5 17.5 16 16.3V14",
    "M22 16a6 6 0 1 0-12 0a6 6 0 1 0 12 0Z",
  )

  val Usage: ImageVector by outline(
    "Coins",
    "M14 8a6 6 0 1 0-12 0a6 6 0 1 0 12 0Z",
    "M18.09 10.37A6 6 0 1 1 10.34 18",
    "M7 6h1v4",
    "m16.71 13.88.7.71-2.82 2.82",
  )

  val Skills: ImageVector by outline(
    "BookOpenText",
    "M12 5v16M16 13h2M16 9h2",
    "M20.001 19A2 2 0 0 0 22 17V5a2 2 0 0 0-1.999-2L16 3.002A5 5 0 0 0 12 5a5 5 0 0 0-4-2H4a2 2 0 0 0-2 2v12a2 2 0 0 0 1.999 2H8a5 5 0 0 1 4 2 5 5 0 0 1 4-2z",
    "M6 13h2M6 9h2",
  )

  val OpenClaw: ImageVector by lazy {
    ImageVector
      .Builder("OpenClaw", 24.dp, 24.dp, 120f, 120f)
      .apply {
        // Eye cutouts preserve the canonical mascot's face under a single tint.
        addPath(
          pathData =
            PathParser()
              .parsePathString(
                "M60 10C30 10 15 35 15 55C15 75 30 95 45 100L45 110L55 110L55 100C55 100 60 102 65 100L65 110L75 110L75 100C90 95 105 75 105 55C105 35 90 10 60 10Z " +
                  "M51 35a6 6 0 1 0-12 0a6 6 0 1 0 12 0Z M81 35a6 6 0 1 0-12 0a6 6 0 1 0 12 0Z",
              ).toNodes(),
          fill = SolidColor(Color.Black),
          pathFillType = PathFillType.EvenOdd,
        )
        addPath(
          pathData =
            PathParser()
              .parsePathString(
                "M20 45C5 40 0 50 5 60C10 70 20 65 25 55C28 48 25 45 20 45Z " +
                  "M100 45C115 40 120 50 115 60C110 70 100 65 95 55C92 48 95 45 100 45Z " +
                  "M48.5 34a2.5 2.5 0 1 0-5 0a2.5 2.5 0 1 0 5 0Z M78.5 34a2.5 2.5 0 1 0-5 0a2.5 2.5 0 1 0 5 0Z",
              ).toNodes(),
          fill = SolidColor(Color.Black),
        )
        addPath(
          pathData = PathParser().parsePathString("M45 15Q35 5 30 8M75 15Q85 5 90 8").toNodes(),
          stroke = SolidColor(Color.Black),
          strokeLineWidth = 3f,
          strokeLineCap = StrokeCap.Round,
        )
      }.build()
  }

  val Devices: ImageVector by outline(
    "MonitorSmartphone",
    "M18 8V6a2 2 0 0 0-2-2H4a2 2 0 0 0-2 2v7a2 2 0 0 0 2 2h8",
    "M10 19v-3.96 3.15M7 19h5",
    "M18 12h2a2 2 0 0 1 2 2v6a2 2 0 0 1-2 2h-2a2 2 0 0 1-2-2v-6a2 2 0 0 1 2-2Z",
  )

  val Channels: ImageVector by outline(
    "Link",
    "M10 13a5 5 0 0 0 7.54.54l3-3a5 5 0 0 0-7.07-7.07l-1.72 1.71",
    "M14 11a5 5 0 0 0-7.54-.54l-3 3a5 5 0 0 0 7.07 7.07l1.71-1.71",
  )

  val Memory: ImageVector by outline("Book", "M4 19.5v-15A2.5 2.5 0 0 1 6.5 2H20v20H6.5a2.5 2.5 0 0 1 0-5H20")

  val Terminal: ImageVector by outline("Terminal", "M4 17 10 11 4 5M12 19h8")

  val Desktop: ImageVector by outline(
    "Monitor",
    "M4 3h16a2 2 0 0 1 2 2v10a2 2 0 0 1-2 2H4a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2Z",
    "M8 21h8M12 17v4",
  )

  val Notifications: ImageVector by outline(
    "Bell",
    "M10.268 21a2 2 0 0 0 3.464 0M3.262 15.326A1 1 0 0 0 4 17h16a1 1 0 0 0 .74-1.673C19.41 13.956 18 12.499 18 8A6 6 0 0 0 6 8c0 4.499-1.411 5.956-2.738 7.326",
  )

  val Permissions: ImageVector by outline("ShieldCheck", "M20 13c0 5-3.5 7.5-8 9-4.5-1.5-8-4-8-9V5l8-3 8 3zM9 12l2 2 4-4")

  val Appearance: ImageVector by outline(
    "Palette",
    "M12 22a1 1 0 0 1 0-20 10 9 0 0 1 10 9 5 5 0 0 1-5 5h-2.25a1.75 1.75 0 0 0-1.4 2.8l.3.4a1.75 1.75 0 0 1-1.4 2.8z",
    "M14 6.5a.5.5 0 1 0-1 0a.5.5 0 1 0 1 0Z M18 10.5a.5.5 0 1 0-1 0a.5.5 0 1 0 1 0Z " +
      "M7 12.5a.5.5 0 1 0-1 0a.5.5 0 1 0 1 0Z M9 7.5a.5.5 0 1 0-1 0a.5.5 0 1 0 1 0Z",
  )

  val Health: ImageVector by outline("Activity", "M22 12h-4l-3 9L9 3l-3 9H2")

  val About: ImageVector by outline(
    "FileText",
    "M14.5 2H6a2 2 0 0 0-2 2v16a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2V7.5L14.5 2z",
    "M14 2v6h6M16 13H8M16 17H8M10 9H8",
  )

  val Licenses: ImageVector by outline(
    "ScrollText",
    "M8 21h12a2 2 0 0 0 2-2v-2H10v2a2 2 0 1 1-4 0V5a2 2 0 1 0-4 0v3h4",
    "M19 17V5a2 2 0 0 0-2-2H4M15 8h-5M15 12h-5",
  )

  val Overview: ImageVector by outline(
    "LayoutDashboard",
    "M4 3h5a1 1 0 0 1 1 1v7a1 1 0 0 1-1 1H4a1 1 0 0 1-1-1V4a1 1 0 0 1 1-1Z",
    "M15 3h5a1 1 0 0 1 1 1v3a1 1 0 0 1-1 1h-5a1 1 0 0 1-1-1V4a1 1 0 0 1 1-1Z",
    "M15 12h5a1 1 0 0 1 1 1v7a1 1 0 0 1-1 1h-5a1 1 0 0 1-1-1v-7a1 1 0 0 1 1-1Z",
    "M4 16h5a1 1 0 0 1 1 1v3a1 1 0 0 1-1 1H4a1 1 0 0 1-1-1v-3a1 1 0 0 1 1-1Z",
  )

  val Chat: ImageVector by outline("MessageSquare", "M21 15a2 2 0 0 1-2 2H7l-4 4V5a2 2 0 0 1 2-2h14a2 2 0 0 1 2 2z")

  val Threads: ImageVector get() = About

  val MenuTwoLine: ImageVector by outline("MenuTwoLine", "M4 9h16M4 15h10", autoMirror = true)

  val FilterLines: ImageVector by outline("ListFilter", "M3 6h18M7 12h10M10 18h4")

  val Search: ImageVector by outline(
    "Search",
    "M19 11a8 8 0 1 0-16 0a8 8 0 1 0 16 0Z",
    "m21 21-4.3-4.3",
  )

  val Folder: ImageVector by outline(
    "Folder",
    "M20 20a2 2 0 0 0 2-2V8a2 2 0 0 0-2-2h-7.9a2 2 0 0 1-1.69-.9L9.6 3.9A2 2 0 0 0 7.93 3H4a2 2 0 0 0-2 2v13a2 2 0 0 0 2 2Z",
  )

  val FolderPlus: ImageVector by outline(
    "FolderPlus",
    "M20 20a2 2 0 0 0 2-2V8a2 2 0 0 0-2-2h-7.9a2 2 0 0 1-1.69-.9L9.6 3.9A2 2 0 0 0 7.93 3H4a2 2 0 0 0-2 2v13a2 2 0 0 0 2 2Z",
    "M12 10v6M9 13h6",
  )

  val File: ImageVector get() = About

  val ChevronUp: ImageVector by outline("ChevronUp", "M6 15l6-6 6 6")

  val ChevronDown: ImageVector by outline("ChevronDown", "M6 9l6 6 6-6")

  val ChevronRight: ImageVector by outline("ChevronRight", "M9 18l6-6-6-6", autoMirror = true)

  val ArrowLeft: ImageVector by outline("ArrowLeft", "m12 19-7-7 7-7M19 12H5", autoMirror = true)

  val LogOut: ImageVector by outline("LogOut", "M9 21H5a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2h4M16 17l5-5-5-5M21 12H9", autoMirror = true)

  val ArrowDown: ImageVector by outline("ArrowDown", "M12 5v14m7-7-7 7-7-7")

  val ArrowUp: ImageVector by outline("ArrowUp", "M12 19V5m-7 7 7-7 7 7")

  val Pin: ImageVector by outline(
    "Pin",
    "M12 17v5",
    "M5 17h14v-1.76a2 2 0 0 0-1.11-1.79l-1.78-.9A2 2 0 0 1 15 10.76V6h1a2 2 0 0 0 0-4H8a2 2 0 0 0 0 4h1v4.76a2 2 0 0 1-1.11 1.79l-1.78.9A2 2 0 0 0 5 15.24Z",
  )

  val PinOff: ImageVector by outline(
    "PinOff",
    "M2 2l20 20M12 17v5",
    "M9 9v1.76a2 2 0 0 1-1.11 1.79l-1.78.9A2 2 0 0 0 5 15.24V17h14v-1.76a2 2 0 0 0-1.11-1.79l-1.78-.9A2 2 0 0 1 15 10.76V6h1a2 2 0 0 0 0-4H8a2 2 0 0 0-.39.04",
  )

  val Archive: ImageVector by outline(
    "Archive",
    "M3 3h18a1 1 0 0 1 1 1v3a1 1 0 0 1-1 1H3a1 1 0 0 1-1-1V4a1 1 0 0 1 1-1Z",
    "M4 8v11a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2V8M10 12h4",
  )

  val Trash: ImageVector by outline("Trash", "M3 6h18M19 6v14c0 1-1 2-2 2H7c-1 0-2-1-2-2V6M8 6V4c0-1 1-2 2-2h4c1 0 2 1 2 2v2M10 11v6M14 11v6")

  val Pencil: ImageVector by outline(
    "Pencil",
    "M21.174 6.812a1 1 0 0 0-3.986-3.987L3.842 16.174a2 2 0 0 0-.5.83l-1.321 4.352a.5.5 0 0 0 .623.622l4.353-1.32a2 2 0 0 0 .83-.497z",
    "m15 5 4 4",
  )

  val Mail: ImageVector by outline(
    "Mail",
    "M4 4h16a2 2 0 0 1 2 2v12a2 2 0 0 1-2 2H4a2 2 0 0 1-2-2V6a2 2 0 0 1 2-2Z",
    "m22 7-8.97 5.7a1.94 1.94 0 0 1-2.06 0L2 7",
  )

  val BellOff: ImageVector by outline(
    "BellOff",
    "M10.268 21a2 2 0 0 0 3.464 0",
    "M17 17H4a1 1 0 0 1-.74-1.673C4.59 13.956 6 12.499 6 8a6 6 0 0 1 .258-1.742",
    "M8.668 3.01A6 6 0 0 1 18 8c0 2.687.77 4.653 1.707 6.05",
    "m2 2 20 20",
  )

  val Clock: ImageVector by outline(
    "Clock",
    "M22 12a10 10 0 1 0-20 0a10 10 0 1 0 20 0Z",
    "M12 6v6l4 2",
  )

  val Refresh: ImageVector by outline(
    "Refresh",
    "M21 4v5h-5M3 20v-5h5",
    "M21 9a9.5 9.5 0 0 0-17.5-1M3 15a9.5 9.5 0 0 0 17.5 1",
  )

  val History: ImageVector by outline(
    "History",
    "M3 5v5h5M3 10a9 9 0 1 1 1.5 7M12 7v5l3 2",
  )

  val Lock: ImageVector by outline(
    "Lock",
    "M5 10h14a2 2 0 0 1 2 2v7a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-7a2 2 0 0 1 2-2ZM7 10V7a5 5 0 0 1 10 0v3M12 14v3",
  )

  val Play: ImageVector by outline("Play", "M6 4l14 8-14 8Z")

  val Pause: ImageVector by outline("Pause", "M5 4h4v16H5ZM15 4h4v16h-4Z")

  val Save: ImageVector by outline("Save", "M5 3h11l5 5v11a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2ZM8 3v6h7V3M7 21v-7h10v7")

  val QrCode: ImageVector by outline(
    "QrCode",
    "M3 3h6v6H3ZM15 3h6v6h-6ZM3 15h6v6H3ZM13 13h3v3h-3ZM20 13h1v4M13 20v1h3M19 19v2h2",
  )

  val Cloud: ImageVector by outline("Cloud", "M7 19a5 5 0 0 1-1-9.9 6.5 6.5 0 0 1 12.6 1.5A4.25 4.25 0 0 1 18 19Z")

  val ExternalLink: ImageVector by outline("ExternalLink", "M10 4H5a2 2 0 0 0-2 2v13a2 2 0 0 0 2 2h13a2 2 0 0 0 2-2v-5M14 3h7v7M21 3 10 14", autoMirror = true)

  val Share: ImageVector by outline(
    "Share",
    "M9 12a3 3 0 1 1-6 0a3 3 0 1 1 6 0ZM21 5a3 3 0 1 1-6 0a3 3 0 1 1 6 0ZM21 19a3 3 0 1 1-6 0a3 3 0 1 1 6 0Z",
    "M8.6 10.5l6.8-4M8.6 13.5l6.8 4",
  )

  val Check: ImageVector by outline("Check", "M20 6 9 17l-5-5")

  val CheckCircle: ImageVector by outline(
    "CircleCheck",
    "M22 12a10 10 0 1 0-20 0a10 10 0 1 0 20 0Z",
    "m9 12 2 2 4-4",
  )

  val AlertCircle: ImageVector by outline(
    "CircleAlert",
    "M22 12a10 10 0 1 0-20 0a10 10 0 1 0 20 0Z",
    "M12 8v4M12 16h.01",
  )

  val Copy: ImageVector by outline(
    "Copy",
    "M10 8h10a2 2 0 0 1 2 2v10a2 2 0 0 1-2 2H10a2 2 0 0 1-2-2V10a2 2 0 0 1 2-2Z",
    "M4 16c-1.1 0-2-.9-2-2V4c0-1.1.9-2 2-2h10c1.1 0 2 .9 2 2",
  )

  val Plus: ImageVector by outline("Plus", "M5 12h14M12 5v14")

  val Close: ImageVector by outline("X", "M18 6 6 18M6 6l12 12")

  val MoreHorizontal: ImageVector by outline(
    "Ellipsis",
    "M6 12a1 1 0 1 0-2 0a1 1 0 1 0 2 0Z",
    "M13 12a1 1 0 1 0-2 0a1 1 0 1 0 2 0Z",
    "M20 12a1 1 0 1 0-2 0a1 1 0 1 0 2 0Z",
  )

  val MicOff: ImageVector by outline(
    "MicOff",
    "m2 2 20 20",
    "M18.89 13.23A7.12 7.12 0 0 0 19 12v-2M5 10v2a7 7 0 0 0 12 5",
    "M15 9.34V5a3 3 0 0 0-5.68-1.33M9 9v3a3 3 0 0 0 5.12 2.12M12 19v3",
  )

  val Waveform: ImageVector by outline("AudioLines", "M2 10v3M6 6v11M10 3v18M14 8v7M18 5v13M22 10v3")

  val Volume: ImageVector by outline(
    "Volume2",
    "M11 5 6 9H2v6h4l5 4V5Z",
    "M15.54 8.46a5 5 0 0 1 0 7.07M19.07 4.93a10 10 0 0 1 0 14.14",
    autoMirror = true,
  )

  val Camera: ImageVector by outline(
    "Camera",
    "M14.5 4 16 7h3a2 2 0 0 1 2 2v9a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V9a2 2 0 0 1 2-2h3l1.5-3z",
    "M15 13a3 3 0 1 0-6 0a3 3 0 1 0 6 0Z",
  )

  val Sparkles: ImageVector by outline(
    "Sparkles",
    "M9.937 15.5A2 2 0 0 0 8.5 14.063l-6.135-1.582a.5.5 0 0 1 0-.962L8.5 9.936A2 2 0 0 0 9.937 8.5l1.582-6.135a.5.5 0 0 1 .963 0L14.063 8.5A2 2 0 0 0 15.5 9.937l6.135 1.581a.5.5 0 0 1 0 .964L15.5 14.063a2 2 0 0 0-1.437 1.437l-1.582 6.135a.5.5 0 0 1-.963 0z",
    "M20 3v4M22 5h-4M4 17v2M5 18H3",
  )

  val ArchiveRestore: ImageVector by outline(
    "ArchiveRestore",
    "M3 3h18a1 1 0 0 1 1 1v3a1 1 0 0 1-1 1H3a1 1 0 0 1-1-1V4a1 1 0 0 1 1-1Z",
    "M4 8v11a2 2 0 0 0 2 2h2M20 8v11a2 2 0 0 1-2 2h-2M9 15l3-3 3 3M12 12v9",
  )

  val Reply: ImageVector by outline("Reply", "M20 18v-2a4 4 0 0 0-4-4H4M9 17l-5-5 5-5", autoMirror = true)

  val Share: ImageVector by outline("Share", "M4 12v8a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2v-8M16 6l-4-4-4 4M12 2v13")

  val Refresh: ImageVector by outline("RotateCw", "M21 12a9 9 0 1 1-9-9c2.52 0 4.93 1 6.74 2.74L21 8M21 3v5h-5")

  val History: ImageVector by outline("History", "M3 12a9 9 0 1 0 9-9 9.75 9.75 0 0 0-6.74 2.74L3 8M3 3v5h5M12 7v5l4 2")

  val Fork: ImageVector by outline(
    "GitBranch",
    "M6 3v12M18 9a9 9 0 0 1-9 9",
    "M21 6a3 3 0 1 0-6 0a3 3 0 1 0 6 0Z",
    "M9 18a3 3 0 1 0-6 0a3 3 0 1 0 6 0Z",
  )

  val SelectText: ImageVector by outline(
    "TextCursor",
    "M17 22h-1a4 4 0 0 1-4-4V6a4 4 0 0 1 4-4h1M7 22h1a4 4 0 0 0 4-4v-1M7 2h1a4 4 0 0 1 4 4v1",
  )

  val Smile: ImageVector by outline(
    "Smile",
    "M22 12a10 10 0 1 0-20 0a10 10 0 1 0 20 0Z",
    "M8 14s1.5 2 4 2 4-2 4-2M9 9h.01M15 9h.01",
  )

  val Stop: ImageVector by outline("Square", "M5 3h14a2 2 0 0 1 2 2v14a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2Z")

  val Compact: ImageVector by outline("Minimize2", "M4 14h6v6M20 10h-6V4M14 10l7-7M3 21l7-7")

  val Bell: ImageVector get() = Notifications

  val GatewaySignal: ImageVector get() = Gateway

  val Bot: ImageVector get() = Agents

  val Subagent: ImageVector get() = Agents
}

@Composable
internal fun ClawIcon(
  icon: ImageVector,
  contentDescription: String?,
  modifier: Modifier = Modifier,
  size: Dp = ClawTheme.spacing.iconV3,
  tint: Color = LocalContentColor.current,
) {
  Icon(
    imageVector = remember(icon, size) { icon.withPaintedStroke(size) },
    contentDescription = contentDescription,
    modifier = modifier.size(size),
    tint = tint,
  )
}

internal fun ImageVector.withPaintedStroke(size: Dp): ImageVector {
  if (viewportWidth != 24f || viewportHeight != 24f) return this
  val paths = root.map { it as? VectorPath ?: return this }
  if (paths.none { it.stroke != null }) return this
  return ImageVector
    .Builder(name, size, size, viewportWidth, viewportHeight, autoMirror = autoMirror)
    .apply {
      paths.forEach { path ->
        addPath(
          pathData = path.pathData,
          pathFillType = path.pathFillType,
          name = path.name,
          fill = path.fill,
          fillAlpha = path.fillAlpha,
          stroke = path.stroke,
          strokeAlpha = path.strokeAlpha,
          strokeLineWidth = if (path.stroke == null) path.strokeLineWidth else 40f / size.value,
          strokeLineCap = path.strokeLineCap,
          strokeLineJoin = path.strokeLineJoin,
          strokeLineMiter = path.strokeLineMiter,
        )
      }
    }.build()
}

private fun outline(
  name: String,
  vararg paths: String,
  autoMirror: Boolean = false,
): Lazy<ImageVector> =
  lazy {
    ImageVector
      .Builder(name, 24.dp, 24.dp, 24f, 24f, autoMirror = autoMirror)
      .apply {
        paths.forEach { path ->
          addPath(
            pathData = PathParser().parsePathString(path).toNodes(),
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 2f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
          )
        }
      }.build()
  }
