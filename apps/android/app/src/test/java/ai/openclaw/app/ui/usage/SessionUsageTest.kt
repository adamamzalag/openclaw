package ai.openclaw.app.ui.usage

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

internal fun reportFixture() =
  Json
    .parseToJsonElement(
      """
      {
        "overview":{"selectedSessionCount":231,"total":800},
        "sessions":[{"key":"one"}],
        "totals":{"input":900,"output":101,"cacheRead":10,"cacheWrite":45,"totalTokens":1056,"totalCost":1.25,"missingCostEntries":0},
        "aggregates":{
          "sessionCount":800,
          "byModel":[
            {"provider":"a","model":"small","totals":{"totalTokens":11,"totalCost":0.25}},
            {"provider":"b","model":"large","totals":{"totalTokens":745,"totalCost":0.50}},
            {"provider":"a","model":"medium","totals":{"totalTokens":300,"totalCost":0.50}}
          ],
          "byProvider":[
            {"provider":"b","totals":{"totalTokens":745,"totalCost":0.50}},
            {"provider":"a","totals":{"totalTokens":311,"totalCost":0.75}}
          ]
        }
      }
      """.trimIndent(),
    ).jsonObject

internal fun detailedReport(): JsonObject =
  Json
    .parseToJsonElement(
      """
      {
        "totals":{"input":8,"output":4,"cacheRead":3,"cacheWrite":5,"totalTokens":20,"totalCost":1.25,"missingCostEntries":1},
        "overview":{"selectedSessionCount":70,"limit":50,"filterOptions":{"agent":["other"]}},
        "aggregates":{
          "byAgent":[{"agentId":"coder"},{"agentId":"helper"}],
          "byProvider":[
            {"provider":"openai","totals":{"input":6,"output":4,"cacheRead":3,"cacheWrite":5,"totalTokens":18,"totalCost":1.25,"missingCostEntries":0}},
            {"provider":"xai","totals":{"input":2,"output":0,"cacheRead":0,"cacheWrite":0,"totalTokens":2,"totalCost":0,"missingCostEntries":1}}
          ],
          "byModel":[
            {"provider":"openai","model":"one","totals":{"input":5,"output":4,"cacheRead":3,"cacheWrite":5,"totalTokens":17,"totalCost":1.20}},
            {"provider":"openai","model":"two","totals":{"totalTokens":1,"totalCost":0.05}},
            {"provider":"xai","model":"one","totals":{"totalTokens":2,"totalCost":0,"missingCostEntries":1}}
          ],
          "costDaily":[{"date":"2026-11-04","totalTokens":20,"totalCost":1.25,"missingCostEntries":1}],
          "modelDaily":[
            {"date":"2026-11-04","provider":"openai","model":"one","tokens":17,"cost":1.20},
            {"date":"2026-11-04","provider":"openai","model":"two","tokens":1,"cost":0.05},
            {"date":"2026-11-04","provider":"xai","model":"one","tokens":2,"cost":0}
          ]
        }
      }
      """.trimIndent(),
    ).jsonObject

class SessionUsageTest {
  @Test
  fun longerPresetsKeepCivilDaysAndAllUsesTheUnboundedGatewayPreset() {
    val zone = ZoneId.of("America/Los_Angeles")
    val day = LocalDate.of(2024, 3, 11)
    for (period in listOf(UsagePeriod.Quarter, UsagePeriod.Year)) {
      val query = period.params(zone, day)
      assertEquals(day.minusDays(if (period == UsagePeriod.Year) 364 else 89).toString(), query.getValue("startDate").jsonPrimitive.content)
    }
    val history = UsagePeriod.All.params(zone, day, "helper")
    assertEquals("all", history.getValue("range").jsonPrimitive.content)
    assertEquals("helper", history.getValue("agentId").jsonPrimitive.content)
    assertFalse(history.keys.any { it in setOf("startDate", "endDate", "agentScope") })
  }

  @Test
  fun flagsPartialDataNotOverviewPagination() {
    val root = detailedReport()
    assertNull(parseSessionUsage(root).warning)
    for (fragment in listOf(
      """{"overview":{"selectedUsageComplete":false}}""",
      """{"overview":{"queryWarnings":["Capped"]}}""",
      """{"cacheStatus":{"status":"fresh","pendingFiles":1}}""",
      """{"partial":{"reason":"aggregate-boundary","message":"Only recent records"}}""",
    )) {
      assertTrue(parseSessionUsage(JsonObject(root + Json.parseToJsonElement(fragment).jsonObject)).warning != null)
    }
  }

  @Test
  fun filtersUseBilledAttributionAndNeverBorrowGlobalTotals() {
    val report = parseSessionUsage(detailedReport())
    assertEquals(listOf("coder", "helper", "other"), report.agents)
    assertEquals(70L, report.sessions)
    assertEquals(20L, report.daily.single().tokens)
    val provider = report.filtered("openai", null)
    assertEquals(18L, provider.totalTokens)
    assertEquals(18L, provider.daily.single().tokens)
    assertEquals(1.25, provider.daily.single().cost)
    assertEquals(UsageMix(6, 4, 3, 5), provider.mix)
    assertNull(provider.sessions)
    val model = report.filtered("openai", "openai/one")
    assertEquals(17L, model.totalTokens)
    assertEquals(17L, model.daily.single().tokens)
    assertNull(report.filtered(null, "openai/two").mix)
    val missing = report.filtered("xai", null)
    assertTrue(missing.missingPrices)
    assertNull(missing.daily.single().cost)
    assertNull(missing.cost)
  }

  @Test
  fun queryUsesInclusiveCalendarDaysAcrossDstAndLeapDay() {
    val zone = ZoneId.of("America/Los_Angeles")
    val date = LocalDate.of(2024, 3, 11)
    val week =
      Json.parseToJsonElement(
        """
        {
          "startDate":"2024-03-05","endDate":"2024-03-11","agentScope":"all",
          "mode":"specific","timeZone":"America/Los_Angeles","groupBy":"family",
          "projection":"overview","limit":50,"includeContextWeight":false,"sort":"tokens","sortDirection":"desc"
        }
        """.trimIndent(),
      )
    assertEquals(week, UsagePeriod.Week.params(zone, date))
    val today = UsagePeriod.Day.params(zone, date, agentId = "coder")
    assertEquals("2024-03-11", today.getValue("startDate").jsonPrimitive.content)
    assertEquals("2024-03-11", today.getValue("endDate").jsonPrimitive.content)
    assertEquals("coder", today.getValue("agentId").jsonPrimitive.content)
    assertFalse(today.containsKey("agentScope"))
    assertEquals(
      "2024-02-11",
      UsagePeriod.Month
        .params(zone, date)
        .getValue("startDate")
        .jsonPrimitive.content,
    )
  }

  @Test
  fun parsesGlobalTotalsRatherThanTheFirstPageAndOrdersCostThenTokens() {
    val report = parseSessionUsage(reportFixture())
    assertEquals(231L, report.sessions)
    assertEquals(900L, report.input)
    assertEquals(101L, report.output)
    assertEquals(55L, report.cached)
    assertEquals(1.25, report.cost)
    assertEquals(listOf("b/large", "a/medium", "a/small"), report.models.map { it.label })
    assertEquals(listOf(UsageAttribution("a", 311, 0.75), UsageAttribution("b", 745, 0.50)), report.providers)
    assertNull(report.warning)
  }

  @Test
  fun incompleteReportsAreNotZeroCostOrEmptyUsage() {
    val root =
      Json
        .parseToJsonElement(
          """
          {"totals":{"input":0,"output":0,"cacheRead":0,"cacheWrite":0,"totalTokens":0,"totalCost":0,"missingCostEntries":4},
           "aggregates":{"sessionCount":73},"partial":{"message":"Still summarizing"},"cacheStatus":{"status":"refreshing"}}
          """.trimIndent(),
        ).jsonObject
    val pending = parseSessionUsage(root)
    assertEquals("Still summarizing", pending.warning)
    assertNull(pending.cost)
    assertTrue(pending.missingPrices)
    assertEquals(73L, pending.sessions)
    assertFalse(pending.hasUsage)
    assertThrows(IllegalArgumentException::class.java) { parseSessionUsage(Json.parseToJsonElement("{}").jsonObject) }
  }
}
