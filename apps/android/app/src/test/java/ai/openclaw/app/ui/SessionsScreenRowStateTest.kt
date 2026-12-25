package ai.openclaw.app.ui

import ai.openclaw.app.chat.ChatSessionAgentStatus
import ai.openclaw.app.chat.ChatSessionEntry
import ai.openclaw.app.ui.design.ClawSessionRowState
import ai.openclaw.app.ui.design.ClawSessionSlot
import ai.openclaw.app.ui.sessions.SessionTreeEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionsScreenRowStateTest {
  private val now = 1_000_000L

  @Test
  fun quietThreadsHaveNoSecondLineAndOnlyUnreadOnesHaveADot() {
    val idle = state(session())
    assertNull(idle.detail)
    assertNull(idle.slot)
    assertEquals("now", idle.time)
    val unread = state(session().copy(unread = true))
    assertNull(unread.detail)
    assertEquals(ClawSessionSlot.Unread, unread.slot)
    // A failure the person has already read no longer marks its row.
    assertNull(state(session().copy(status = "failed", lastRunError = "Timed out", lastReadAt = now)).slot)
  }

  @Test
  fun secondLineSaysWhyAThreadStandsOut() {
    val live = session().copy(status = "running", hasActiveRun = true)
    assertEquals("Working", state(live).detail)
    assertEquals("Waiting for a concurrency slot", state(live.copy(status = "queued")).detail)
    assertEquals("Running tests", state(live.copy(agentStatus = ChatSessionAgentStatus("Running tests", expiresAt = now + 1))).detail)
    assertEquals("Working", state(live.copy(agentStatus = ChatSessionAgentStatus("Running tests", expiresAt = now))).detail)

    val approval = state(live, attentionStatus = "Needs approval")
    assertEquals("Needs approval", approval.detail)
    assertEquals("Working", approval.unseenStatus)
    val question = state(session().copy(agentStatus = ChatSessionAgentStatus("Which branch?", expiresAt = now + 1, attention = "question")))
    assertEquals("Which branch?" to ClawSessionSlot.Attention, question.detail to question.slot)

    val failed = state(session().copy(status = "failed", unread = true, lastRunError = "Timed out"))
    assertEquals("Failed · Timed out" to ClawSessionSlot.Failure, failed.detail to failed.slot)
    // Needs you lists an unread failure even without an error text, so the row names it.
    assertEquals("Failed", state(session().copy(status = "timed_out", unread = true)).detail)

    assertEquals("Discord", state(session("agent:main:discord:channel:1")).detail)
    assertNull(state(session("agent:main:discord:channel:1"), compact = true).detail)
    assertEquals("Working", state(live, compact = true).detail)
  }

  @Test
  fun aCollapsedParentSpeaksForTheChildrenItHides() {
    val hidden = SessionDescendantState(containsCurrent = true, hasRunning = true, hasUnread = true, hasFailure = true, hasAttention = true)
    val current = SessionDescendantState(containsCurrent = true)
    for (compact in listOf(false, true)) {
      val collapsed = state(session(), hidden, hasChildren = true, expanded = false, compact = compact)
      assertEquals("Needs attention", collapsed.detail)
      assertEquals("Thread failed, Current thread, Working, Unread", collapsed.unseenStatus)
      assertEquals("Current thread", collapsed.containsCurrent)
      val expanded = state(session(), hidden, hasChildren = true, expanded = true, compact = compact)
      assertEquals(listOf(null, null, null, null), listOf(expanded.detail, expanded.unseenStatus, expanded.containsCurrent, expanded.slot))
      // With nothing else to report it is said once: on the second line, or for TalkBack alone when Compact has none.
      val quiet = state(session(), current, hasChildren = true, expanded = false, compact = compact)
      assertEquals("Current thread", quiet.containsCurrent)
      assertEquals("Current thread".takeIf { !compact } to "Current thread".takeIf { compact }, quiet.detail to quiet.unseenStatus)
    }
    // A running child that has not loaded has no row of its own.
    assertEquals(ClawSessionSlot.Working, state(session(), SessionDescendantState(hasRunning = true)).slot)
  }

  @Test
  fun snoozedThreadsAlwaysSayWhenTheyWake() {
    val snoozed = session().copy(snoozedUntil = now + 3_600_000)
    val row = state(snoozed, showWakeTime = true, compact = true)
    assertNull(row.time)
    assertTrue(row.detail.orEmpty(), row.detail.orEmpty().startsWith("Wakes "))
    val busy = state(snoozed.copy(status = "running", hasActiveRun = true), showWakeTime = true)
    assertTrue(busy.detail.orEmpty(), busy.detail.orEmpty().startsWith("Working · Wakes "))
  }

  private fun session(key: String = "agent:main:chat") = ChatSessionEntry(key = key, updatedAtMs = now, label = "Chat")

  private fun state(
    session: ChatSessionEntry,
    descendants: SessionDescendantState = SessionDescendantState(),
    hasChildren: Boolean = false,
    expanded: Boolean = true,
    attentionStatus: String? = null,
    showWakeTime: Boolean = false,
    compact: Boolean = false,
  ): ClawSessionRowState =
    sessionRowState(
      entry = SessionTreeEntry(session, depth = 0, hasChildren = hasChildren, descendantState = descendants),
      currentSessionKey = "",
      nowMs = now,
      attentionStatus = attentionStatus,
      expanded = expanded,
      showWakeTime = showWakeTime,
      compact = compact,
    )
}
