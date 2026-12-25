package ai.openclaw.app.chat

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SessionGoalTest {
  private val goal = ChatSessionGoal("goal-1", "Ship it", ChatGoalStatus.Active, updatedAt = 10)

  private fun parse(json: String) = parseSessionGoal(Json.parseToJsonElement(json))

  @Test
  fun parsesEveryFieldTheSheetShows() {
    assertEquals(
      ChatSessionGoal("goal-1", "Ship it", ChatGoalStatus.BudgetLimited, updatedAt = 20, tokensUsed = 1_500, tokenBudget = 9_000, note = "Waiting on review"),
      parse(
        """{"schemaVersion":1,"id":"goal-1","objective":"Ship it","status":"budget_limited","createdAt":1,"updatedAt":20,"tokenStart":0,"tokensUsed":1500,"tokenBudget":9000,"continuationTurns":2,"lastStatusNote":"Waiting on review"}""",
      ),
    )
    for (status in ChatGoalStatus.entries) {
      assertEquals(status, parse("""{"id":"g","objective":"o","status":"${status.wireValue}","updatedAt":1}""")?.status)
    }
  }

  @Test
  fun aGoalThisBuildCannotShowIsAbsent() {
    assertNull(parseSessionGoal(null))
    assertNull(parseSessionGoal(JsonNull))
    assertNull(parse("""{"id":"g","objective":"o","status":"from_the_future","updatedAt":1}"""))
    assertNull(parse("""{"id":" ","objective":"o","status":"active","updatedAt":1}"""))
    assertNull(parse("""{"id":"g","status":"active","updatedAt":1}"""))
    assertNull(parse("""{"id":"g","objective":"o","status":"active"}"""))
  }

  @Test
  fun tokenCountsReadLikeTheWeb() {
    val expected = mapOf(-1L to "0", 0L to "0", 950L to "950", 1_000L to "1k", 1_200L to "1.2k", 184_000L to "184k", 999_499L to "999k", 999_500L to "1m", 1_500_000L to "1.5m", 12_000_000L to "12m")
    assertEquals(expected, expected.mapValues { formatGoalTokens(it.key) })
    assertNull(formatGoalUsage(goal))
    assertEquals("184k", formatGoalUsage(goal.copy(tokensUsed = 184_000)))
    assertEquals("0/500k", formatGoalUsage(goal.copy(tokenBudget = 500_000)))
  }

  @Test
  fun partialRowsKeepTheGoalUntilItIsClearedOrTheSessionIsReplaced() {
    val row = ChatSessionEntry(key = "main", updatedAtMs = 1, sessionId = "s1", goal = goal)

    fun merged(next: ChatSessionEntry) = mergeChatSessionEntry(existing = row, next = next).goal

    assertEquals(goal, merged(ChatSessionEntry(key = "main", updatedAtMs = 2)))
    assertEquals(goal, merged(ChatSessionEntry(key = "main", updatedAtMs = 2, sessionId = "s1")))
    assertNull(merged(ChatSessionEntry(key = "main", updatedAtMs = 2, sessionId = "s1", hasGoalMetadata = true)))
    assertNull(merged(ChatSessionEntry(key = "main", updatedAtMs = 2, sessionId = "s2")))
    val next = goal.copy(objective = "Ship it today", updatedAt = 11)
    assertEquals(next, merged(ChatSessionEntry(key = "main", updatedAtMs = 2, goal = next)))
  }

  @Test
  fun actionsApplyOnlyToTheGoalTheyWereMadeFor() {
    val achieved = goal.copy(status = ChatGoalStatus.Complete)
    val edit = ChatGoalAction.Edit("goal-1", "New")
    assertEquals(listOf(true, false, false, false), listOf(goal, achieved, goal.copy(id = "goal-2"), null).map(edit::appliesTo))
    val clear = ChatGoalAction.Clear("goal-1")
    assertEquals(listOf(true, true, false, false), listOf(goal, achieved, goal.copy(id = "goal-2"), null).map(clear::appliesTo))
    assertEquals(listOf(false, false, true), listOf(goal, achieved, null).map(ChatGoalAction.Start("New")::appliesTo))
    val again = ChatGoalAction.Start("New", completed = achieved)
    assertEquals(listOf(true, false, false), listOf(achieved, achieved.copy(updatedAt = 11), null).map(again::appliesTo))
  }
}
