package ai.openclaw.app.ui.automations

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertThrows
import org.junit.Test
import java.time.DayOfWeek

class CronAddDraftTest {
  private val zone = "America/Los_Angeles"
  private val draft = CronAddDraft(name = " Daily news ", prompt = " Summarize the news. ")

  @Test
  fun dailyTaskIsAnIsolatedAgentTurnAtExactLocalTime() {
    val expected =
      Json.parseToJsonElement(
        """
        {
          "name":"Daily news", "agentId":"analyst", "enabled":false,
          "schedule":{"kind":"cron","expr":"0 8 * * *","tz":"America/Los_Angeles","staggerMs":0},
          "sessionTarget":"isolated", "wakeMode":"now",
          "payload":{"kind":"agentTurn","message":"Summarize the news."},
          "delivery":{"mode":"none"}
        }
        """.trimIndent(),
      )
    assertEquals(expected, draft.copy(agentId = "analyst", enabled = false).params(zone))
    assertEquals("Every day at 08:00 · America/Los_Angeles", draft.preview(zone))
  }

  @Test
  fun intervalsAreDurationsNotWallClockExpressions() {
    val minutes = draft.copy(preset = CronPreset.Minutes, interval = "15")
    val hours = draft.copy(preset = CronPreset.Hours, interval = "4")
    assertEquals(Json.parseToJsonElement("""{"kind":"every","everyMs":900000}"""), minutes.params(zone)["schedule"])
    assertEquals(Json.parseToJsonElement("""{"kind":"every","everyMs":14400000}"""), hours.params(zone)["schedule"])
    assertEquals("Every 15 minutes · America/Los_Angeles", minutes.preview(zone))
    assertEquals("Every 4 hours · America/Los_Angeles", hours.preview(zone))
    assertFalse("agentId" in minutes.params(zone))
  }

  @Test
  fun weeklyMapsSundayToZeroAndCustomKeepsTheExpression() {
    val weekly = draft.copy(preset = CronPreset.Weekly, time = "00:05", weekdays = setOf(DayOfWeek.FRIDAY, DayOfWeek.SUNDAY, DayOfWeek.MONDAY))
    val custom = draft.copy(preset = CronPreset.Custom, expression = " */15 9-17 * * MON-FRI ")
    assertEquals("Weekdays at 08:00 · UTC", custom.copy(expression = "0 8 * * 1-5").preview("UTC"))
    assertEquals(Json.parseToJsonElement("""{"kind":"cron","expr":"5 0 * * 0,1,5","tz":"Asia/Kolkata","staggerMs":0}"""), weekly.params("Asia/Kolkata")["schedule"])
    assertEquals(Json.parseToJsonElement("""{"kind":"cron","expr":"*/15 9-17 * * MON-FRI","tz":"UTC"}"""), custom.params("UTC")["schedule"]?.jsonObject)
  }

  @Test
  fun invalidInputCannotBuildAnRpc() {
    val invalid =
      listOf(
        draft.copy(name = " "),
        draft.copy(prompt = " "),
        draft.copy(preset = CronPreset.Weekly),
        draft.copy(preset = CronPreset.Custom, expression = "not a cron"),
        draft.copy(preset = CronPreset.Custom, expression = "60 12 * * *"),
        draft.copy(preset = CronPreset.Custom, expression = "this is not a schedule"),
        draft.copy(time = "24:00"),
        draft.copy(time = "09:60"),
        draft.copy(time = "9:00"),
      ) + listOf("", "0", "-1", "1.5", Long.MAX_VALUE.toString()).map { draft.copy(preset = CronPreset.Hours, interval = it) }
    invalid.forEach {
      assertNotNull(it.error())
      assertThrows(IllegalArgumentException::class.java) { it.params(zone) }
    }
  }
}
