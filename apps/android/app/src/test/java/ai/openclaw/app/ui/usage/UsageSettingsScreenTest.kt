package ai.openclaw.app.ui.usage

import ai.openclaw.app.GatewaySummaryState
import ai.openclaw.app.GatewayUsageProviderSummary
import ai.openclaw.app.GatewayUsageSummary
import ai.openclaw.app.ui.UsageSettingsScreen
import ai.openclaw.app.ui.design.ClawDesignTheme
import ai.openclaw.app.ui.usageProviderSubtitle
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.FontScale
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDate
import kotlin.coroutines.Continuation
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "en-rUS-w390dp-h860dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class UsageSettingsScreenTest {
  @get:Rule
  val ui = createComposeRule()
  private var quotaRefreshes = 0

  private fun render(
    currentAgentId: String? = "coder",
    usage: () -> GatewaySummaryState<GatewayUsageSummary> = {
      GatewaySummaryState(summary = GatewayUsageSummary(null, listOf(GatewayUsageProviderSummary("Example AI", "Team", null, emptyList()))))
    },
    load: suspend (JsonObject) -> JsonObject?,
  ) {
    ui.setContent {
      ClawDesignTheme {
        UsageSettingsScreen(
          usageState = usage(),
          isConnected = true,
          revision = 1L,
          currentAgentId = currentAgentId,
          refreshUsage = { quotaRefreshes++ },
          load = load,
          onBack = {},
        )
      }
    }
    ui.waitForIdle()
  }

  @Test
  fun emptyProvidersOnlyReadZeroAfterRefreshConverges() {
    val empty = GatewayUsageSummary(null, emptyList())
    val state = mutableStateOf(GatewaySummaryState(summary = empty, refreshing = true))
    render(usage = { state.value }) { null }
    ui.onAllNodesWithText("0").assertCountEquals(0)
    ui.runOnIdle { state.value = GatewaySummaryState(summary = empty.copy(refreshing = true)) }
    ui.onAllNodesWithText("0").assertCountEquals(0)
    ui.runOnIdle { state.value = GatewaySummaryState(summary = empty) }
    ui.onAllNodesWithText("0").assertCountEquals(2)
    ui.onNodeWithText("No usage data yet.").assertExists()
  }

  @Test
  fun quotaStaysInPlaceWhenTheCostReportArrives() {
    lateinit var response: Continuation<JsonObject>
    render { suspendCoroutine { response = it } }
    val quota = ui.onNodeWithText("Example AI")
    val before = quota.fetchSemanticsNode().positionInRoot.y
    ui.runOnIdle { response.resume(reportFixture()) }
    ui.onNodeWithText("Usage & Cost").assertExists()
    assertEquals(before, quota.fetchSemanticsNode().positionInRoot.y, 1f)
  }

  @Test
  fun planSubtitlesOmitCredentialsButKeepPlanNames() {
    val provider = GatewayUsageProviderSummary("Example", null, null, emptyList())
    val plans =
      listOf(
        "Pro",
        "Max",
        "Plus",
        "Team",
        "Team Plan",
        "Max 5x",
        "Max (20x)",
        "Enterprise",
        "self_serve_business_usage_based",
        "enterprise_cbp_usage_based",
        "self_serve_business_prolite",
        "enterprise_cbp_automation",
        "Token Plan",
        "MiniMax Token Plan",
      )
    for (plan in plans) {
      assertEquals(plan, usageProviderSubtitle(provider.copy(plan = plan)))
    }
    val credentials =
      listOf(
        "sk-abc…1234",
        "acct_****1234",
        "abc...xyz",
        "••••9021",
        "xxxxxxxx1234",
        "abc@example.org",
        "deadbeef9123",
        "deadbeef",
        "aBcDeFgHiJkLmNoPqRsT",
        "sk-test-123456",
        "pk-example",
        "proj_abcdefghijklmnopqrstuvwx",
        "key_example",
        "tok_example",
        "token abc123",
        "key abc123",
        "abcXYZ987654321qwerty",
      )
    for (credential in credentials) {
      assertEquals(credential, "No limits reported", usageProviderSubtitle(provider.copy(plan = credential)))
      assertEquals(credential, "Admin API", usageProviderSubtitle(provider.copy(plan = "Admin API · $credential")))
    }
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
    ui.onNodeWithText("Today").performClick().assertIsSelected()
    ui.onNodeWithText("Today since midnight", substring = true).assertExists()
    assertEquals(listOf(UsagePeriod.Month.params(), UsagePeriod.Week.params(), UsagePeriod.Day.params()), calls)
    ui.onNodeWithText("All agents").assertIsSelected()
    ui.onNodeWithText("Current agent").performClick().assertIsSelected()
    ui.onNodeWithText("coder · Today since midnight", substring = true).assertExists()
    assertEquals(UsagePeriod.Day.params(agentId = "coder"), calls.last())
    ui.onNodeWithText("All agents").performClick().assertIsSelected()
    assertEquals(UsagePeriod.Day.params(), calls.last())
    assertEquals(1, quotaRefreshes)
    ui.onNodeWithText("Refresh").performScrollTo().performClick()
    ui.waitForIdle()
    assertEquals(2, quotaRefreshes)
    assertEquals(6, calls.size)
    assertEquals(UsagePeriod.Day.params(), calls.last())
  }

  @Test
  fun unverifiedRoutingOnlyOffersAllAgents() {
    val calls = mutableListOf<JsonObject>()
    render(currentAgentId = null) {
      calls.add(it)
      reportFixture()
    }
    ui.onNodeWithText("All agents").assertIsSelected()
    ui.onNodeWithText("Current agent").assertDoesNotExist()
    assertEquals(listOf(UsagePeriod.Month.params()), calls)
  }

  @Test
  fun switchingRangeOrAgentKeepsThePreviousReportUntilItsReplacementArrives() {
    lateinit var pending: Continuation<JsonObject>
    var first = true
    render {
      if (first) {
        first = false
        reportFixture()
      } else {
        suspendCoroutine { pending = it }
      }
    }
    for (label in listOf("Today", "Current agent")) {
      ui.onNodeWithText(label).performClick()
      ui.onNodeWithText("Loading usage… Showing the previous report.").assertExists()
      ui.onNodeWithText("$1.25").assertExists()
      ui.onNodeWithText("coder · Today since midnight", substring = true).assertDoesNotExist()
      ui.runOnIdle { pending.resume(reportFixture()) }
      ui.onNodeWithText("Loading usage… Showing the previous report.").assertDoesNotExist()
    }
    ui.onNodeWithText("coder · Today since midnight", substring = true).assertExists()
  }

  @Test
  fun todayUsesTheNewLocalDayOnReselectionAndRefresh() {
    val calls = mutableListOf<JsonObject>()
    var day = LocalDate.of(2026, 12, 31)
    val refresh = mutableStateOf(0)
    ui.setContent {
      ClawDesignTheme {
        Column {
          UsageCostSection(1, refresh.value, null, load = {
            calls.add(it)
            reportFixture()
          }, today = { day })
        }
      }
    }
    ui.onNodeWithText("Today").performClick()
    ui.waitForIdle()
    assertEquals(UsagePeriod.Day.params(today = day), calls.last())
    day = day.plusDays(1)
    ui.onNodeWithText("Today").performClick()
    ui.waitForIdle()
    assertEquals(UsagePeriod.Day.params(today = day), calls.last())
    day = day.plusDays(1)
    ui.runOnIdle { refresh.value++ }
    ui.waitForIdle()
    assertEquals(UsagePeriod.Day.params(today = day), calls.last())
  }

  @Test
  fun lateAllAgentsResponseDoesNotReplaceCurrentAgentReport() {
    lateinit var allAgents: Continuation<JsonObject>
    var lateResponseReturned = false
    render { query ->
      if ("agentScope" in query) {
        suspendCoroutine<JsonObject> { allAgents = it }.also { lateResponseReturned = true }
      } else {
        assertEquals(UsagePeriod.Month.params(agentId = "coder"), query)
        reportFixture()
      }
    }
    ui.onNodeWithText("Loading usage…").assertExists()
    ui.onNodeWithText("Current agent").performClick().assertIsSelected()
    ui.onNodeWithText("$1.25").assertExists()

    val lateReport =
      Json
        .parseToJsonElement(
          """{"totals":{"input":40,"output":2,"cacheRead":0,"cacheWrite":0,"totalTokens":42,"totalCost":9.99},"aggregates":{"sessionCount":1}}""",
        ).jsonObject
    ui.runOnIdle { allAgents.resume(lateReport) }
    ui.waitForIdle()
    assertTrue(lateResponseReturned)
    ui.onNodeWithText("Current agent").assertIsSelected()
    ui.onNodeWithText("$1.25").assertExists()
    ui.onNodeWithText("$9.99").assertDoesNotExist()
  }

  @Test
  fun failedRefreshMarksRetainedReportStaleUntilRecoveryAndPermissionLossClearsIt() {
    var attempt = 0
    render {
      when (++attempt) {
        2 -> error("offline")
        4 -> throw SecurityException()
        else -> reportFixture()
      }
    }

    fun refresh() {
      ui.onNodeWithText("Refresh").performScrollTo().performClick()
      ui.waitForIdle()
    }

    ui.onNodeWithText("Session usage fetched", substring = true).assertExists()
    refresh()
    ui.onNodeWithText("Session usage is stale", substring = true).assertExists()
    ui.onNodeWithText("Session usage fetched", substring = true).assertExists()
    ui.onNodeWithText("$1.25").assertExists()
    refresh()
    ui.onNodeWithText("Session usage is stale", substring = true).assertDoesNotExist()
    refresh()
    ui.onNodeWithText("You need permission to view session usage.").assertExists()
    ui.onNodeWithText("$1.25").assertDoesNotExist()
    ui.onNodeWithText("Session usage fetched", substring = true).assertDoesNotExist()
    ui.onNodeWithText("Example AI").assertExists()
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
           ],"byProvider":[{"provider":"openai","totals":{"totalTokens":2}}]}}
          """.trimIndent(),
        ).jsonObject
    }
    ui.onNodeWithText("OpenAI").assertExists()
    ui.onNode(hasText("Anthropic")).assertExists()
    ui.onNode(hasText("OpenRouter")).assertExists()
    ui.onAllNodesWithText("Claude Opus 5.6").assertCountEquals(2)
    ui.onNodeWithText("GPT 5.5").assertExists()
    ui.onAllNodesWithText("claude-opus-5-6", substring = true).assertCountEquals(0)
  }

  @Test
  fun modelNamesAreNeverBlankAndNeverShared() {
    fun titles(vararg refs: String) = usageModelNames(refs.toList()).values.map { it.title to it.provider }

    assertEquals(listOf("foo/" to "OpenRouter"), titles("openrouter/foo/"))
    assertEquals(listOf("foo/large" to "OpenRouter", "bar/large" to "OpenRouter"), titles("openrouter/foo/large", "openrouter/bar/large"))
    assertEquals("Another provider already tells them apart", listOf("large" to "OpenRouter", "large" to "Mistral"), titles("openrouter/foo/large", "mistral/large"))
    assertEquals("Two providers can share a name", listOf("ollama_local/x" to "Ollama Local", "ollama-local/x" to "Ollama Local"), titles("ollama_local/x", "ollama-local/x"))
    val awkward = titles("ollama/x", "ollama-local/x", "ollama/ollama/x", "ollama/", "ollama/a-b", "ollama/a_b")
    assertEquals(awkward.toString(), 6, awkward.toSet().size)
    assertTrue(awkward.toString(), awkward.none { it.first.isBlank() })
  }

  @Test
  fun modelsThatWouldReadTheSameShowTheirPath() {
    render {
      Json
        .parseToJsonElement(
          """
          {"totals":{"input":1,"output":1,"cacheRead":0,"cacheWrite":0,"totalTokens":2},
           "aggregates":{"sessionCount":1,"byModel":[
             {"provider":"openrouter","model":"foo/large","totals":{"totalTokens":4}},
             {"provider":"openrouter","model":"bar/large","totals":{"totalTokens":3}},
             {"provider":"openrouter","model":"foo/","totals":{"totalTokens":2}}
           ]}}
          """.trimIndent(),
        ).jsonObject
    }
    listOf("foo/large", "bar/large", "foo/").forEach { ui.onNodeWithText(it).assertExists() }
    ui.onAllNodesWithText("OpenRouter").assertCountEquals(3)
  }

  @Test
  fun partialZeroTotalsAreNotReportedAsEmpty() {
    render {
      Json
        .parseToJsonElement(
          """{"totals":{"input":0,"output":0,"cacheRead":0,"cacheWrite":0,"totalTokens":0},"aggregates":{"sessionCount":0},"partial":{"reason":"time-budget"}}""",
        ).jsonObject
    }
    ui.onNodeWithText("Usage data may be incomplete.").assertExists()
    ui.onNodeWithText("No usage in this date range.").assertDoesNotExist()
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
    ui.onNodeWithText("Today").performClick()
    ui.onNodeWithText("Could not load usage. Refresh to try again.").assertExists()
    ui.onNodeWithText("Total cost").assertDoesNotExist()
    ui.onNodeWithText("Example AI").assertExists()
  }

  @Test
  fun historyAndAgentSelectionUseServerScopeAndDisplayIncompleteWarning() {
    val calls = mutableListOf<JsonObject>()
    render { request ->
      calls += request
      JsonObject(detailedReport() + ("partial" to Json.parseToJsonElement("""{"reason":"time-budget","message":"Time limit"}""")))
    }
    for (preset in listOf("90d", "1y", "All")) {
      ui
        .onNodeWithText(preset)
        .performScrollTo()
        .performClick()
        .assertIsSelected()
    }
    ui
      .onNodeWithText("helper")
      .performScrollTo()
      .performClick()
      .assertIsSelected()
    ui.onNodeWithText("History may be incomplete", substring = true).performScrollTo().assertIsDisplayed()
    assertEquals(UsagePeriod.All.params(agentId = "helper"), calls.last())
    ui
      .onNodeWithText("All agents")
      .performScrollTo()
      .performClick()
      .assertIsSelected()
    ui.waitForIdle()
    assertEquals(UsagePeriod.All.params(), calls.last())
  }

  @Test
  @Config(qualifiers = "en-rUS-w320dp-h720dp-mdpi")
  fun dailyBarsExposeBothValuesAndFollowProviderAndModelChips() {
    render { detailedReport() }
    for (label in listOf("Today", "7d", "All", "All agents", "Current agent", "Tokens", "Cost", "Provider: OpenAI", "Model: one · OpenAI")) {
      ui.onNodeWithText(label).assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp)
    }
    ui.onNodeWithText("Cache read").performScrollTo().assertIsDisplayed()
    ui.onNodeWithText("Cache write").performScrollTo().assertIsDisplayed()
    ui.onNodeWithContentDescription("20 tokens · $1.25", substring = true).performScrollTo().assertIsDisplayed()
    ui
      .onNodeWithText("Cost")
      .performScrollTo()
      .performClick()
      .assertIsSelected()
    ui
      .onNodeWithText("Provider: OpenAI")
      .performScrollTo()
      .performClick()
      .assertIsSelected()
    ui.onNodeWithContentDescription("18 tokens · $1.25", substring = true).performScrollTo().assertIsDisplayed()
    ui
      .onNodeWithText("Model: one · OpenAI")
      .performScrollTo()
      .performClick()
      .assertIsSelected()
    ui.onNodeWithContentDescription("17 tokens · $1.20", substring = true).performScrollTo().assertIsDisplayed()
    ui.onNodeWithText("All providers").performScrollTo().performClick()
    ui.onNodeWithText("Cost excludes usage without pricing.").performScrollTo().assertIsDisplayed()
  }

  @Test
  @Config(qualifiers = "en-rUS-w320dp-h720dp-mdpi")
  fun largeTypeChartKeepsDateAndCostVisible() {
    val report = parseSessionUsage(detailedReport())
    ui.setContent {
      DeviceConfigurationOverride(DeviceConfigurationOverride.FontScale(1.8f)) {
        ClawDesignTheme {
          Column { DailyUsageChart(report) }
        }
      }
    }
    ui.onNodeWithText("Cost").performClick().assertIsSelected()
    val bar = ui.onNodeWithContentDescription("20 tokens · $1.25", substring = true).assertIsDisplayed().fetchSemanticsNode()
    assertTrue(bar.boundsInRoot.width in 160f..320f)
    assertTrue(bar.boundsInRoot.height > 56f)
  }
}
