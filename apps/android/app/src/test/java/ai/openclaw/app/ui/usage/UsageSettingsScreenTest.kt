package ai.openclaw.app.ui.usage

import ai.openclaw.app.GatewaySummaryState
import ai.openclaw.app.GatewayUsageProviderSummary
import ai.openclaw.app.GatewayUsageSummary
import ai.openclaw.app.ui.UsageSettingsScreen
import ai.openclaw.app.ui.design.ClawDesignTheme
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "en-rUS-w390dp-h860dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class UsageSettingsScreenTest {
  @get:Rule
  val ui = createComposeRule()
  private var quotaRefreshes = 0

  private fun render(load: suspend (JsonObject) -> JsonObject?) {
    val provider = GatewayUsageProviderSummary("Example AI", "Team", null, emptyList())
    ui.setContent {
      ClawDesignTheme {
        UsageSettingsScreen(
          usageState = GatewaySummaryState(summary = GatewayUsageSummary(null, listOf(provider))),
          isConnected = true,
          revision = 1L,
          refreshUsage = { quotaRefreshes++ },
          load = load,
          onBack = {},
        )
      }
    }
    ui.waitForIdle()
  }

  @Test
  fun periodsRequestNewTotalsWithoutReplacingCurrentQuota() {
    val calls = mutableListOf<JsonObject>()
    render {
      calls.add(it)
      reportFixture()
    }
    ui.onNodeWithText("30d").assertIsSelected()
    listOf("Usage & Cost", "Total cost", "$1.25", "900", "101", "55", "231", "By Model", "large", "By Provider", "311 tokens · $0.75", "Example AI").forEach {
      ui.onNodeWithText(it).assertExists()
    }
    ui.onNodeWithText("7d").performClick().assertIsSelected()
    ui.onNodeWithText("24h").performClick().assertIsSelected()
    ui.onNodeWithText("Today since midnight", substring = true).assertExists()
    assertEquals(listOf(UsagePeriod.Month.params(), UsagePeriod.Week.params(), UsagePeriod.Day.params()), calls)
    assertEquals(1, quotaRefreshes)
    ui.onNodeWithText("Refresh").performScrollTo().performClick()
    ui.waitForIdle()
    assertEquals(2, quotaRefreshes)
    assertEquals(4, calls.size)
    assertEquals(UsagePeriod.Day.params(), calls.last())
  }

  @Test
  fun modelsUseTheirPickerNamesWithTheProviderBeneath() {
    render {
      Json
        .parseToJsonElement(
          """
          {"totals":{"input":1,"output":1,"cacheRead":0,"cacheWrite":0,"totalTokens":2},
           "aggregates":{"sessionCount":1,"byModel":[
             {"provider":"anthropic","model":"claude-opus-5-6","totals":{"totalTokens":4}},
             {"provider":"openrouter","model":"anthropic/claude-opus-5-6","totals":{"totalTokens":3}},
             {"model":"gpt-5.5","totals":{"totalTokens":2}}
           ]}}
          """.trimIndent(),
        ).jsonObject
    }
    ui.onNode(hasText("Anthropic")).assertExists()
    ui.onNode(hasText("OpenRouter")).assertExists()
    ui.onAllNodesWithText("Claude Opus 5.6").assertCountEquals(2)
    ui.onNodeWithText("GPT 5.5").assertExists()
    ui.onAllNodesWithText("claude-opus-5-6", substring = true).assertCountEquals(0)
  }

  @Test
  fun unsupportedEmptyAndFailedQueriesLeaveProviderLimitsVisible() {
    var attempt = 0
    render {
      when (++attempt) {
        1 -> {
          null
        }

        2 -> {
          Json
            .parseToJsonElement(
              """{"totals":{"input":0,"output":0,"cacheRead":0,"cacheWrite":0,"totalTokens":0},"aggregates":{"sessionCount":0}}""",
            ).jsonObject
        }

        else -> {
          error("offline")
        }
      }
    }
    ui.onNodeWithText("This gateway does not support session usage.").assertExists()
    ui.onNodeWithText("Example AI").assertExists()
    ui.onNodeWithText("7d").performClick()
    ui.onNodeWithText("No usage in this date range.").assertExists()
    ui.onNodeWithText("24h").performClick()
    ui.onNodeWithText("Could not load usage. Refresh to try again.").assertExists()
    ui.onNodeWithText("Total cost").assertDoesNotExist()
    ui.onNodeWithText("Example AI").assertExists()
  }
}
