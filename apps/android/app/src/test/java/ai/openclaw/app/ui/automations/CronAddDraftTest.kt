package ai.openclaw.app.ui.automations

import ai.openclaw.app.cronScheduleLabel
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertThrows
import org.junit.Test
import java.time.DayOfWeek
import java.util.Locale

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
  fun listedSchedulesReadAsPlainWordsAndUnusualOnesStayRaw() {
    val locale = Locale.getDefault()
    Locale.setDefault(Locale.US)
    try {
      val expressions =
        mapOf(
          "0 9 * * *" to "Daily at 9:00 AM",
          "0 0 9 * * *" to "Daily at 9:00 AM",
          "30 17 * * 0-6" to "Daily at 5:30 PM",
          "0 8 * * 1-5" to "Weekdays at 8:00 AM",
          "0 8 * * MON-FRI" to "Weekdays at 8:00 AM",
          "0 8 * * 6,0" to "Weekends at 8:00 AM",
          "5 0 * * 0,1,5" to "Mon, Fri, Sun at 12:05 AM",
          // Checked against Croner, which reads SUN as 7 at the end of a range and as 0 elsewhere.
          "0 9 * * 0" to "Sun at 9:00 AM",
          "0 9 * * 7" to "Sun at 9:00 AM",
          "0 9 * * SUN" to "Sun at 9:00 AM",
          "0 9 * * 0-0" to "Sun at 9:00 AM",
          "0 9 * * 7-7" to "Sun at 9:00 AM",
          "0 9 * * SUN-SUN" to "Daily at 9:00 AM",
          "0 9 * * sun-sun" to "Daily at 9:00 AM",
          "0 9 * * 0-SUN" to "Daily at 9:00 AM",
          "0 9 * * MON-SUN" to "Daily at 9:00 AM",
          "0 9 * * SUN-SUN,MON" to "Daily at 9:00 AM",
          "0 9 * * SUN-MON" to "Mon, Sun at 9:00 AM",
          "0 9 * * FRI-SUN" to "Fri, Sat, Sun at 9:00 AM",
          "0 9 * * SAT-SUN" to "Weekends at 9:00 AM",
          "0 9 * * SAT,SUN" to "Weekends at 9:00 AM",
          "0 9 * * MON-FRI" to "Weekdays at 9:00 AM",
          "*/30 * * * *" to "Every 30 min",
          "* * * * *" to "Every minute",
          "0 * * * *" to "Every hour",
          "0 */4 * * *" to "Every 4 hours",
        )
      val raw =
        listOf("*/25 * * * *", "0 */5 * * *", "15 * * * *", "*/15 9-17 * * MON-FRI", "0 9 1 * *", "0 9 * 1 *", "30 0 9 * * *", "60 9 * * *", "0 9 * * 5-1", "0 9 * * MON#1", "@daily") +
          // Croner rejects these.
          listOf("0 9 * * 6-0", "0 9 * * MON-0", "0 9 * * 7-0", "0 9 * * 7-1")
      for ((expression, expected) in expressions + raw.associateWith { it }) {
        val label = cronScheduleLabel("cron", Json.parseToJsonElement("""{"expr":"$expression"}""").jsonObject)
        // Newer locale data puts a narrow no-break space before AM and PM.
        assertEquals(expression, expected, cronScheduleSummary(label).replace('\u202F', ' '))
      }
      val intervals =
        mapOf(60_000L to "Every minute", 1_800_000L to "Every 30 min", 5_400_000L to "Every 90 min", 3_600_000L to "Every hour", 14_400_000L to "Every 4 hours") +
          mapOf(86_400_000L to "Every day", 172_800_000L to "Every 2 days") +
          mapOf(5_000L to "Every 5s", 90_000L to "Every 90s", 3_601_000L to "Every 3601s", 60_001L to "Every 60001ms", 0L to "Repeating")
      for ((everyMs, expected) in intervals) {
        assertEquals(expected, cronScheduleSummary(cronScheduleLabel("every", Json.parseToJsonElement("""{"everyMs":$everyMs}""").jsonObject)))
      }
      assertEquals("One time", cronScheduleSummary(cronScheduleLabel("at", null)))
    } finally {
      Locale.setDefault(locale)
    }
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
