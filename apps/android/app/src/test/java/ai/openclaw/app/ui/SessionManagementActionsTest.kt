package ai.openclaw.app.ui

import ai.openclaw.app.PersonalSessionPinAccess
import ai.openclaw.app.chat.ChatSessionEntry
import ai.openclaw.app.operatorScopesAllowSessionWrite
import ai.openclaw.app.ui.SessionManagementAction.Archive
import ai.openclaw.app.ui.SessionManagementAction.Delete
import ai.openclaw.app.ui.SessionManagementAction.MarkRead
import ai.openclaw.app.ui.SessionManagementAction.MarkUnread
import ai.openclaw.app.ui.SessionManagementAction.Pin
import ai.openclaw.app.ui.SessionManagementAction.Rename
import ai.openclaw.app.ui.SessionManagementAction.Snooze
import ai.openclaw.app.ui.SessionManagementAction.Unarchive
import ai.openclaw.app.ui.SessionManagementAction.Unpin
import ai.openclaw.app.ui.SessionManagementAction.Wake
import ai.openclaw.app.ui.design.ClawIcons
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionManagementActionsTest {
  private val now = 1_000_000L
  private val writer = PersonalSessionPinAccess.Verified(ownSessionsOnly = false)
  private val session = ChatSessionEntry(key = "agent:main:dashboard:release", updatedAtMs = 1, sessionId = "release-1", ownerAgentId = "main")

  private fun actions(
    session: ChatSessionEntry,
    pinAccess: PersonalSessionPinAccess = writer,
  ) = sessionManagementItems(session, pinAccess, now).filter { it.enabled }.map { it.action }

  @Test
  fun deleteIsOfferedOnlyForArchivedSessions() {
    assertEquals(listOf(Pin, Snooze, MarkUnread, Rename, Archive), actions(session))
    assertEquals(listOf(Unarchive, Delete), actions(session.copy(archived = true)))
  }

  @Test
  fun itemsFollowTheSessionState() {
    assertEquals(listOf(Unpin, Snooze, MarkRead, Rename, Archive), actions(session.copy(pinned = true, unread = true)))
    assertEquals(listOf(Wake, MarkUnread, Rename, Archive), actions(session.copy(snoozedUntil = now + 1)))
    assertEquals(listOf(Pin, MarkUnread, Rename, Archive), actions(session.copy(isMain = true)))
  }

  @Test
  fun sheetRunsFromEverydayToOrganisingAndOnlyDeleteIsRed() {
    val chosen = mutableListOf<SessionManagementAction>()
    val active = sessionManagementSheetGroups(sessionManagementItems(session, writer, now, alertsMuted = false, canMoveToFolder = true), chosen::add)
    assertEquals(
      listOf(listOf("Pin", "Snooze", "Mark as unread", "Mute alerts"), listOf("Move to folder", "Rename…"), listOf("Archive")),
      active.map { group -> group.map { it.label } },
    )
    assertTrue("Archive can be undone, so it stays neutral", active.flatten().none { it.destructive })

    val archived = sessionManagementSheetGroups(sessionManagementItems(session.copy(archived = true), writer, now), chosen::add).single()
    assertEquals(listOf("Unarchive" to false, "Delete…" to true), archived.map { it.label to it.destructive })
    assertEquals(listOf(ClawIcons.ArchiveRestore, ClawIcons.Trash), archived.map { it.icon })
    (active.flatten() + archived).forEach { it.onAction() }
    assertEquals(listOf(Pin, Snooze, MarkUnread, SessionManagementAction.MuteAlerts, SessionManagementAction.MoveToFolder, Rename, Archive, Unarchive, Delete), chosen)
  }

  @Test
  fun sessionsWithoutADurableIdentityOfferNothing() {
    assertEquals(emptyList<SessionManagementAction>(), actions(session.copy(sessionId = null)))
    assertEquals(emptyList<SessionManagementAction>(), actions(session.copy(sessionId = " ", archived = true)))
  }

  @Test
  fun unavailablePinsStayVisibleButDisabled() {
    for (access in listOf(PersonalSessionPinAccess.Unsupported, PersonalSessionPinAccess.ReadOnly, PersonalSessionPinAccess.Verified(ownSessionsOnly = true))) {
      assertFalse(sessionManagementItems(session, access, now).single { it.action == Pin }.enabled)
    }
    assertTrue(Pin in actions(session.copy(sharingRole = "owner"), PersonalSessionPinAccess.Verified(ownSessionsOnly = true)))
  }

  @Test
  fun lifecyclePatchesCarryTheExpectedSession() {
    val archive = session.archivePatch(true)
    assertEquals("release-1", archive.expectedSessionId)
    assertEquals(true, archive.archived)
    assertEquals(42L, session.snoozePatch(42L).snoozedUntil)
    assertFalse(session.snoozePatch(42L).clearSnooze)
    assertNull(session.snoozePatch(null).snoozedUntil)
    assertTrue(session.snoozePatch(null).clearSnooze)
    assertEquals("release-1", session.snoozePatch(null).expectedSessionId)
  }

  @Test
  fun searchAddsOnlySessionsTheRosterHasNotLoaded() {
    val other = session.copy(key = "agent:main:dashboard:notes", sessionId = "notes-1")
    val conflicts = listOf(session.copy(sessionId = "release-0"), session.copy(ownerAgentId = "other"), session.copy(archived = true))
    assertEquals(listOf(session, other), manageableSessionRows(listOf(session), conflicts + other))
  }

  @Test
  fun sessionOnlyWritersManageJustTheirOwnSessions() {
    assertTrue(operatorScopesAllowSessionWrite(listOf("operator.write"), sharingRole = null))
    assertTrue(operatorScopesAllowSessionWrite(listOf("operator.sessions.write"), sharingRole = "owner"))
    assertFalse(operatorScopesAllowSessionWrite(listOf("operator.sessions.write"), sharingRole = "viewer"))
    assertFalse(operatorScopesAllowSessionWrite(listOf("operator.read"), sharingRole = "owner"))
  }
}
