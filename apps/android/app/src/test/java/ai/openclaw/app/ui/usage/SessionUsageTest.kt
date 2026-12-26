package ai.openclaw.app.ui.usage

import kotlinx.serialization.json.Json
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

class SessionUsageTest {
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
