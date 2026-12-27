package ai.openclaw.app.ui.usage

import ai.openclaw.app.i18n.nativeString
import ai.openclaw.app.ui.design.ClawPill
import ai.openclaw.app.ui.design.ClawTheme
import ai.openclaw.app.ui.design.tabularNumerals
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import java.text.NumberFormat
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

@Composable
internal fun DailyUsageChart(usage: SessionUsage) {
  val days = usage.daily
  if (days.isEmpty()) return
  var tokens by remember { mutableStateOf(true) }
  val numbers = NumberFormat.getIntegerInstance()
  val dates = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)

  fun value(day: UsageDay) = if (tokens) day.tokens.toDouble() else day.cost
  val peak = days.maxOf { value(it) ?: 0.0 }
  val width = (106 * LocalDensity.current.fontScale.coerceIn(1f, 2f)).dp
  Text(nativeString("Daily usage · newest first"), style = ClawTheme.type.label, color = ClawTheme.colors.text)
  FlowRow(
    horizontalArrangement = Arrangement.spacedBy(ClawTheme.spacing.xs),
    verticalArrangement = Arrangement.spacedBy(ClawTheme.spacing.xxs),
  ) {
    ClawPill(nativeString("Tokens"), selected = tokens) { tokens = true }
    ClawPill(nativeString("Cost"), selected = !tokens) { tokens = false }
  }
  LazyRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(ClawTheme.spacing.xs)) {
    items(days.asReversed(), key = { it.date.toEpochDay() }) { day ->
      val date = day.date.format(dates)
      val amount = numbers.format(day.tokens)
      val cost = day.cost?.let(::formatCost) ?: nativeString("Cost unavailable")
      val description = nativeString("\$date · \$amount tokens · \$cost", date, amount, cost)
      Column(
        Modifier.width(width).clearAndSetSemantics { contentDescription = description },
        horizontalAlignment = Alignment.CenterHorizontally,
      ) {
        val ratio = if (peak > 0) (value(day) ?: 0.0) / peak else 0.0
        Box(Modifier.fillMaxWidth().height(56.dp).background(ClawTheme.colors.surfaceRaised), contentAlignment = Alignment.BottomCenter) {
          Box(Modifier.fillMaxWidth().height((56 * ratio).dp).background(ClawTheme.colors.accent))
        }
        Text(if (tokens) amount else cost, style = ClawTheme.type.label.tabularNumerals(), color = ClawTheme.colors.text)
        Text(date, style = ClawTheme.type.caption, color = ClawTheme.colors.textMuted)
      }
    }
  }
  if (days.sumOf { it.tokens } != usage.totalTokens || usage.warning != null) {
    Text(nativeString("Only reported days are shown. Daily figures may not cover the total."), style = ClawTheme.type.caption, color = ClawTheme.colors.textMuted)
  }
}
