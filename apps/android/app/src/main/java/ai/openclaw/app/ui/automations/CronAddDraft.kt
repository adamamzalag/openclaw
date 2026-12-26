package ai.openclaw.app.ui.automations

import ai.openclaw.app.formatCronInterval
import ai.openclaw.app.i18n.NativeText
import ai.openclaw.app.i18n.nativeString
import ai.openclaw.app.i18n.resolveNativeText
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.text.DateFormat
import java.time.DayOfWeek
import java.time.format.TextStyle
import java.util.Date
import java.util.Locale
import java.util.TimeZone

internal enum class CronPreset {
  Minutes,
  Hours,
  Daily,
  Weekly,
  Custom,
  ;

  fun label(): String =
    when (this) {
      Minutes -> nativeString("Minutes")
      Hours -> nativeString("Hours")
      Daily -> nativeString("Daily")
      Weekly -> nativeString("Weekly")
      Custom -> nativeString("Custom cron")
    }
}

internal data class CronAddDraft(
  val name: String = "",
  val prompt: String = "",
  val preset: CronPreset = CronPreset.Daily,
  val interval: String = "1",
  val time: String = "08:00",
  val weekdays: Set<DayOfWeek> = emptySet(),
  val expression: String = "",
  val agentId: String? = null,
  val enabled: Boolean = true,
) {
  private val intervalUnit: Long
    get() = if (preset == CronPreset.Minutes) 60_000L else 3_600_000L

  private fun scheduleError(): String? =
    when (preset) {
      CronPreset.Minutes, CronPreset.Hours -> {
        if ((interval.toLongOrNull() ?: 0L) !in 1L..(8_640_000_000_000_000L / intervalUnit)) nativeString("Enter a positive whole number within the supported interval.") else null
      }

      CronPreset.Daily, CronPreset.Weekly -> {
        when {
          !time.matches(Regex("([01][0-9]|2[0-3]):[0-5][0-9]")) -> nativeString("Enter a time from 00:00 to 23:59.")
          preset == CronPreset.Weekly && weekdays.isEmpty() -> nativeString("Choose at least one weekday.")
          else -> null
        }
      }

      CronPreset.Custom -> {
        if (!validCronFields(expression)) {
          nativeString("Enter a valid cron expression with five or six fields.")
        } else {
          null
        }
      }
    }

  fun error(): String? =
    when {
      name.isBlank() -> nativeString("Enter a name.")
      prompt.isBlank() -> nativeString("Enter an instruction.")
      else -> scheduleError()
    }

  fun preview(zone: String): String {
    scheduleError()?.let { return it }
    val summary =
      when (preset) {
        CronPreset.Minutes -> {
          if (interval == "1") nativeString("Every minute") else nativeString("Every \$interval minutes", interval)
        }

        CronPreset.Hours -> {
          if (interval == "1") nativeString("Every hour") else nativeString("Every \$interval hours", interval)
        }

        CronPreset.Daily -> {
          nativeString("Every day at \$time", time)
        }

        CronPreset.Weekly -> {
          val days = weekdays.sorted().joinToString(", ") { it.getDisplayName(TextStyle.SHORT, Locale.getDefault()) }
          nativeString("\$days at \$time", days, time)
        }

        CronPreset.Custom -> {
          customPreview(expression.trim())
        }
      }
    return "$summary · $zone"
  }

  fun params(zone: String): JsonObject {
    require(error() == null && zone.isNotBlank())
    val schedule =
      buildJsonObject {
        when (preset) {
          CronPreset.Minutes, CronPreset.Hours -> {
            put("kind", "every")
            put("everyMs", interval.toLong() * intervalUnit)
          }

          CronPreset.Daily, CronPreset.Weekly, CronPreset.Custom -> {
            put("kind", "cron")
            put("tz", zone)
            if (preset == CronPreset.Custom) {
              put("expr", expression.trim())
            } else {
              val days = if (preset == CronPreset.Daily) "*" else weekdays.map { it.value % 7 }.sorted().joinToString(",")
              val (hour, minute) = time.split(':').map(String::toInt)
              put("expr", "$minute $hour * * $days")
              put("staggerMs", 0)
            }
          }
        }
      }
    return buildJsonObject {
      put("name", name.trim())
      put("enabled", enabled)
      agentId?.takeIf { it.isNotBlank() }?.let { put("agentId", it) }
      put("schedule", schedule)
      put("sessionTarget", "isolated")
      put("wakeMode", "now")
      put(
        "payload",
        buildJsonObject {
          put("kind", "agentTurn")
          put("message", prompt.trim())
        },
      )
      put("delivery", buildJsonObject { put("mode", "none") })
    }
  }
}

private fun validCronFields(expression: String): Boolean {
  val fields = expression.trim().split(Regex("\\s+"))
  if (fields.size !in 5..6) return false
  val ranges = listOf(0..59, 0..59, 0..23, 1..31, 1..12, 0..7).takeLast(fields.size)
  val fieldPattern = Regex("[0-9*/?,#LW-]+")
  val names = Regex("JAN|FEB|MAR|APR|MAY|JUN|JUL|AUG|SEP|OCT|NOV|DEC|MON|TUE|WED|THU|FRI|SAT|SUN")
  return fields.zip(ranges).all { (field, range) ->
    val normalized = if (range.last == 12 || range.last == 7) names.replace(field.uppercase(), "1") else field.uppercase()
    fieldPattern.matches(normalized) && (normalized.toIntOrNull()?.let { it in range } ?: true)
  }
}

private val weekend = setOf(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY)
private val workweek = DayOfWeek.entries.toSet() - weekend

private fun customPreview(expression: String): String {
  weeklyCronTime(expression)?.let { (minuteOfDay, days) ->
    val time = String.format(Locale.ROOT, "%02d:%02d", minuteOfDay / 60, minuteOfDay % 60)
    when (days.size) {
      7 -> return nativeString("Every day at \$time", time)
      5 -> if (days == workweek) return nativeString("Weekdays at \$time", time)
      2 -> if (days == weekend) return nativeString("Weekends at \$time", time)
    }
  }
  return nativeString("Custom cron: \$expression", expression)
}

/** Plain wording for the schedule label of a listed automation. An unusual cron expression stays as written. */
internal fun cronScheduleSummary(label: NativeText): String =
  when (label) {
    is NativeText.Resource -> intervalSummary(label)
    is NativeText.Verbatim -> cronExpressionSummary(label.value)
    is NativeText.Composite -> null
  } ?: label.resolveNativeText()

private fun intervalSummary(label: NativeText.Resource): String? {
  val count = label.formatArgs.singleOrNull() as? Long ?: return null
  return when (label) {
    formatCronInterval(count * 60_000L) -> everyMinutes(count)
    formatCronInterval(count * 3_600_000L) -> everyHours(count)
    formatCronInterval(count * 86_400_000L) -> if (count == 1L) nativeString("Every day") else nativeString("Every \$count days", count)
    else -> null
  }
}

private fun everyMinutes(minutes: Long): String = if (minutes == 1L) nativeString("Every minute") else nativeString("Every \$minutes min", minutes)

private fun everyHours(hours: Long): String = if (hours == 1L) nativeString("Every hour") else nativeString("Every \$interval hours", hours)

private fun cronExpressionSummary(expression: String): String? {
  weeklyCronTime(expression)?.let { (minuteOfDay, days) ->
    val time = shortTime(minuteOfDay)
    return when {
      days.size == 7 -> nativeString("Daily at \$time", time)
      days == workweek -> nativeString("Weekdays at \$time", time)
      days == weekend -> nativeString("Weekends at \$time", time)
      else -> nativeString("\$days at \$time", days.sorted().joinToString(", ") { it.getDisplayName(TextStyle.SHORT, Locale.getDefault()) }, time)
    }
  }
  val fields = cronFields(expression) ?: return null
  if (fields.drop(2).any { it != "*" }) return null
  val (minute, hour) = fields
  return when {
    hour == "*" && minute == "0" -> everyHours(1)
    hour == "*" -> evenStep(minute, 60)?.let(::everyMinutes)
    minute == "0" -> evenStep(hour, 24)?.let(::everyHours)
    else -> null
  }
}

/** The gap a cron step really keeps. An uneven one, such as every 25 minutes, restarts each hour and has no single gap. */
private fun evenStep(
  field: String,
  cycle: Int,
): Long? {
  if (field == "*") return 1L
  val step = field.removePrefix("*/").takeIf { it != field }?.toIntOrNull() ?: return null
  return step.toLong().takeIf { step in 1 until cycle && cycle % step == 0 }
}

/** Five-field form, or null when the expression sets seconds other than zero. */
private fun cronFields(expression: String): List<String>? {
  val fields = expression.trim().split(Regex("\\s+"))
  return if (fields.size == 6 && fields.first() == "0") fields.drop(1) else fields.takeIf { it.size == 5 }
}

/** The minute of the day and the weekdays of a schedule that runs once on each of them. */
private fun weeklyCronTime(expression: String): Pair<Int, Set<DayOfWeek>>? {
  val fields = cronFields(expression) ?: return null
  val minute = fields[0].toIntOrNull()?.takeIf { it in 0..59 } ?: return null
  val hour = fields[1].toIntOrNull()?.takeIf { it in 0..23 } ?: return null
  if (fields[2] != "*" || fields[3] != "*") return null
  val days = cronWeekdays(fields[4]) ?: return null
  return hour * 60 + minute to days
}

private fun cronWeekdays(field: String): Set<DayOfWeek>? {
  if (field == "*") return DayOfWeek.entries.toSet()
  return field
    .split(',')
    .flatMap { part ->
      val ends = part.split('-').mapIndexed { index, day -> cronWeekday(day, endsRange = index == 1) ?: return null }
      when {
        ends.size == 1 -> ends
        ends.size == 2 && ends[0] <= ends[1] -> (ends[0]..ends[1]).toList()
        else -> return null
      }
    }.mapTo(mutableSetOf()) { DayOfWeek.of(if (it == 0) 7 else it) }
}

/** The Gateway reads the name SUN as 7 at the end of a range and as 0 elsewhere, so SUN-SUN is the whole week. */
private fun cronWeekday(
  value: String,
  endsRange: Boolean,
): Int? {
  value.toIntOrNull()?.let { return it.takeIf { day -> day in 0..7 } }
  val day = listOf("SUN", "MON", "TUE", "WED", "THU", "FRI", "SAT").indexOf(value.uppercase(Locale.ROOT))
  return if (day == 0 && endsRange) 7 else day.takeIf { it >= 0 }
}

/** Follows the phone's 12- or 24-hour setting. */
private fun shortTime(minuteOfDay: Int): String =
  DateFormat
    .getTimeInstance(DateFormat.SHORT)
    .apply { timeZone = TimeZone.getTimeZone("UTC") }
    .format(Date(minuteOfDay * 60_000L))
