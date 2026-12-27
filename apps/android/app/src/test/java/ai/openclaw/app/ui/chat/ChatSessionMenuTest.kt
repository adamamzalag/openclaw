package ai.openclaw.app.ui.chat

import ai.openclaw.app.PersonalSessionPinAccess
import ai.openclaw.app.chat.ChatComposerOwner
import ai.openclaw.app.chat.ChatSelection
import ai.openclaw.app.chat.ChatSessionEntry
import ai.openclaw.app.chat.chatControllerTestSetup
import ai.openclaw.app.ui.SessionManagementAction
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ChatSessionMenuTest {
  private val session = ChatSessionEntry("agent:a:demo", 1, "stored", "a", sharingRole = "owner")
  private val methods = setOf("sessions.patch", "sessions.create", "sessions.assignOwner", "session.members.list", "session.visibility.set", "sessions.delete")

  private fun menu(
    row: ChatSessionEntry? = session,
    scopes: List<String> = listOf("operator.write"),
    advertised: Set<String> = methods,
    pins: PersonalSessionPinAccess = PersonalSessionPinAccess.Verified(false),
    move: Boolean = true,
    identified: Boolean = true,
  ) = chatSessionMenuAccess(row, scopes, advertised::contains, pins, move, identified)

  @Test
  fun storedWritableRowsOfferActionsDirectlyAndReflectCurrentState() {
    val access = menu()
    val actions = access.management.map { it.action }
    assertTrue(actions.containsAll(listOf(SessionManagementAction.Pin, SessionManagementAction.Rename, SessionManagementAction.MarkUnread, SessionManagementAction.MoveToFolder, SessionManagementAction.Archive)))
    assertTrue(access.appearance && access.fork && access.assign && access.sharing)
    val changed = menu(session.copy(unread = true, pinned = true)).management.map { it.action }
    assertTrue(SessionManagementAction.MarkRead in changed && SessionManagementAction.Unpin in changed)
    assertFalse(SessionManagementAction.MarkUnread in changed || SessionManagementAction.Pin in changed)
    val archived = menu(session.copy(archived = true))
    assertEquals(listOf(SessionManagementAction.Unarchive, SessionManagementAction.Delete), archived.management.map { it.action })
    assertFalse(archived.appearance || archived.fork || archived.sharing || archived.assign)
  }

  @Test
  fun noWriteOrMissingDurableIdentityLeavesOnlyLocalDisplayControls() {
    assertEquals(ChatSessionMenuAccess(), menu(null))
    assertEquals(ChatSessionMenuAccess(), menu(session.copy(sessionId = null)))
    assertEquals(ChatSessionMenuAccess(), menu(scopes = listOf("operator.read")))
    assertEquals(ChatSessionMenuAccess(), menu(session.copy(sharingRole = "viewer"), scopes = listOf("operator.sessions.write")))
    assertEquals(ChatSessionMenuAccess(), menu(advertised = emptySet()))
  }

  @Test
  fun unsupportedRowsDisappearRatherThanBeingDisabled() {
    val access = menu(pins = PersonalSessionPinAccess.Unsupported, move = false, identified = false)
    assertTrue(access.management.none { !it.enabled || it.action == SessionManagementAction.Pin || it.action == SessionManagementAction.MoveToFolder })
    assertFalse(access.assign)
    assertFalse(menu(session.copy(modelSelectionLocked = true)).fork)
    assertFalse(menu(advertised = methods - "sessions.create").fork)
    assertFalse(menu(advertised = methods - "session.members.list").sharing)
    assertFalse(menu(advertised = methods - "sessions.assignOwner").assign)
    assertFalse(menu(advertised = methods - "sessions.patch").appearance)
    assertTrue(menu(advertised = methods - "sessions.patch").management.isEmpty())
    assertFalse(menu(session.copy(sharingRole = "member")).sharing)
  }

  @Test
  fun sessionOnlyWritersCannotAssignShareOrDelete() {
    val scopes = listOf("operator.sessions.write")
    val access = menu(scopes = scopes)
    assertTrue(access.appearance && access.fork)
    assertFalse(access.sharing || access.assign)
    assertEquals(listOf(SessionManagementAction.Unarchive), menu(session.copy(archived = true), scopes).management.map { it.action })
  }

  @Test
  fun forkRefreshesAndReturnsTheChildEvenIfTheParentStartsRunning() =
    runTest {
      var idle = true
      val (controller, requests) =
        chatControllerTestSetup {
          respond("sessions.create") {
            idle = false
            """{"session":{"key":"agent:main:forked"}}"""
          }
          respond("sessions.list", """{"sessions":[{"key":"main","reasoningLevel":"off","reasoningDefault":"on"}]}""")
        }
      val child = controller.forkSession("main", ownerCurrent = { true }, canFork = { idle })
      assertEquals("agent:main:forked", child)
      assertTrue(requests.any { it.first == "sessions.list" })
      val parent = controller.sessions.value.single { it.key == "main" }
      assertEquals("off", parent.reasoningLevel)
      assertEquals("on", parent.reasoningDefault)
      assertNull(controller.forkSession("main", ownerCurrent = { true }, canFork = { idle }))
      assertEquals(1, requests.count { it.first == "sessions.create" })
    }

  @Test
  fun nestedBackUnwindsOneLevelAtATime() {
    val advanced = ChatSessionMenuPage.Appearance.back()
    assertEquals(ChatSessionMenuPage.Advanced, advanced)
    assertEquals(ChatSessionMenuPage.Menu, advanced?.back())
    assertEquals(ChatSessionMenuPage.Menu, ChatSessionMenuPage.Assign.back())
    assertEquals(ChatSessionMenuPage.Menu, ChatSessionMenuPage.Sharing.back())
    assertNull(ChatSessionMenuPage.Menu.back())
  }

  @Test
  fun linksKeepTheMountAndNeverForwardCredentialsOrAmbiguousKeys() {
    val selection = ChatSelection(ChatComposerOwner("gw", "a", "agent:a:chat&other"), 3)
    assertEquals("https://example.org/base/chat?session=agent%3Aa%3Achat%26other", chatSessionLink("https://example.org/base/", selection))
    for (url in listOf("https://user@example.org", "https://example.org/?query", "https://example.org/#fragment", "file:///local")) assertNull(chatSessionLink(url, selection))
    assertNull(chatSessionLink("https://example.org", selection.copy(owner = selection.owner.copy(sessionKey = "main"))))
  }
}
