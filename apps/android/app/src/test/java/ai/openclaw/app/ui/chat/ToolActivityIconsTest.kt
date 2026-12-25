package ai.openclaw.app.ui.chat

import ai.openclaw.app.chat.ToolDisplayConfig
import ai.openclaw.app.chat.unwrapToolCallForDisplay
import ai.openclaw.app.ui.design.ClawIcons
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Test
import java.io.File

class ToolActivityIconsTest {
  private val config =
    ToolDisplayConfig.parse(
      generateSequence(File(checkNotNull(System.getProperty("user.dir"))).absoluteFile) { it.parentFile }
        .map { it.resolve("apps/shared/OpenClawKit/Sources/OpenClawKit/Resources/tool-display.json") }
        .first { it.isFile }
        .readText(),
    )

  @Test
  fun `every shared icon and row kind has a native vector`() {
    val icons =
      config.tools.values.map { it.icon } + config.fallback.icon +
        listOf("squareTerminal", "fileText", "pencil", "fileCode", "search", "globe")

    icons.toSet().forEach { name ->
      assertNotNull("Missing Android glyph for $name", toolIconVectors[name])
    }
  }

  @Test
  fun `row kind overrides shared icons and other tools use config then fallback`() {
    val cases =
      mapOf(
        "exec" to ChatIcons.SquareTerminal,
        "read_file" to ChatIcons.FileText,
        "edit" to ClawIcons.Pencil,
        "notebook_edit" to ClawIcons.Pencil,
        "write" to ChatIcons.FileCode,
        "grep" to ClawIcons.Search,
        "fetch" to ChatIcons.Globe,
        " WEB_SEARCH " to ClawIcons.Search,
        "web_fetch" to ChatIcons.Globe,
        "message" to ClawIcons.Mail,
        "cron" to ClawIcons.Clock,
        "automations" to ClawIcons.Clock,
        "memory_search" to ClawIcons.Search,
        "image_generate" to ChatIcons.Image,
        "sessions_spawn" to ChatIcons.Bot,
        "browser" to ChatIcons.Globe,
        "custom_search" to ChatIcons.Puzzle,
      )

    cases.forEach { (name, expected) ->
      assertSame(name, expected, config.iconForTool(name))
    }
    val alternateFallback = ToolDisplayConfig.parse("""{"tools":{},"fallback":{"icon":"image"}}""")
    assertSame(ChatIcons.Image, alternateFallback.iconForTool("unknown"))
  }

  @Test
  fun `dispatcher rows resolve the called tool and unknown plugins use puzzle`() {
    listOf(
      "openclaw:default:message" to ClawIcons.Mail,
      "mcp:github:search_issues" to ChatIcons.Puzzle,
    ).forEach { (id, expected) ->
      listOf("dispatch_action", "tool_call").forEach { dispatcher ->
        val call =
          unwrapToolCallForDisplay(
            dispatcher,
            Json.parseToJsonElement("""{"id":"$id","args":{}}""").jsonObject,
          )
        assertSame(id, expected, config.iconForTool(call.name))
      }
    }
  }
}
