package ai.openclaw.app.ui

import androidx.compose.runtime.saveable.SaverScope
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ShellNavigationChatOriginTest {
  private fun chat(
    name: String,
    gateway: String = "gateway",
    agent: String? = "main",
  ) = ChatDestination(gateway, agent, name)

  private fun origin(name: String) = ChatOrigin(chat(name), "Chat $name")

  private fun chatNavigation() = ShellNavigation().apply { selectTab(Tab.Chat) }

  private fun ShellNavigation.open(
    from: String,
    to: String,
  ) = openLinkedChat(origin(from), chat(to))

  private fun ShellNavigation.backFrom(open: String) = popChatOrigin(chat(open))

  @Test
  fun backUnwindsNestedThreadsBeforeLeavingChat() {
    val nav = chatNavigation()
    nav.open("a", "b")
    nav.retainChatOrigins(chat("b"))
    nav.open("b", "c")
    nav.retainChatOrigins(chat("c"))
    assertEquals(origin("b"), nav.chatOrigin)
    assertEquals(origin("b"), nav.backFrom("c"))
    nav.retainChatOrigins(chat("b"))
    assertEquals(origin("a"), nav.backFrom("b"))
    nav.retainChatOrigins(chat("a"))
    assertNull(nav.backFrom("a"))
    assertEquals(Tab.Chat, nav.activeTab)
    nav.back()
    assertEquals(Tab.Overview, nav.activeTab)
  }

  @Test
  fun anyOtherWayIntoAChatEndsTheHistory() {
    for (other in listOf(chat("new"), chat("b", gateway = "other"), chat("b", agent = "work"), chat("b", agent = null))) {
      val nav = chatNavigation()
      nav.open("a", "b")
      nav.retainChatOrigins(other)
      assertNull(other.toString(), nav.chatOrigin)
    }
    val nav = chatNavigation()
    nav.open("a", "b")
    nav.selectTab(Tab.Overview)
    nav.selectTab(Tab.Chat)
    assertNull(nav.backFrom("b"))
  }

  @Test
  fun backAfterAnAgentOnlySwitchDropsTheOtherAgentsHistory() {
    for (agent in listOf("work", null)) {
      val nav = chatNavigation()
      nav.open("a", "b")
      // Back can land before the shell has noticed the switch, so it has to check for itself.
      assertNull("The same bare key is another agent's chat: $agent", nav.popChatOrigin(chat("b", agent = agent)))
      assertNull(nav.chatOrigin)
      assertNull("The history does not come back with the agent", nav.backFrom("b"))
    }
  }

  @Test
  fun backTakesNothingWhileTheOpenChatOrTheOriginIsUnknown() {
    val nav = chatNavigation()
    nav.open("a", "b")
    assertNull(nav.popChatOrigin(null))
    assertEquals("Not knowing yet costs no history", origin("a"), nav.chatOrigin)
    assertEquals(origin("a"), nav.backFrom("b"))

    for (target in listOf(chat("a", agent = null), chat("a", gateway = "other"))) {
      val unreachable = chatNavigation()
      unreachable.openLinkedChat(ChatOrigin(target, "Chat a"), chat("b"))
      assertNull(target.toString(), unreachable.backFrom("b"))
      assertNull(unreachable.chatOrigin)
    }
  }

  @Test
  fun theSameChatUnderItsFullKeyKeepsTheHistory() {
    val nav = chatNavigation()
    nav.open("a", "b")
    nav.retainChatOrigins(chat("agent:main:b", agent = null))
    assertEquals(origin("a"), nav.chatOrigin)
    nav.openLinkedChat(ChatOrigin(chat("agent:main:b"), "Chat b"), chat("c"))
    nav.backFrom("c")
    assertEquals("An alias of the open chat extends its own history", origin("a"), nav.chatOrigin)
  }

  @Test
  fun revisitingAChatOnThePathUnwindsToIt() {
    val nav = chatNavigation()
    nav.open("a", "b")
    nav.open("b", "c")
    nav.open("c", "b")
    assertEquals(origin("a"), nav.backFrom("b"))
    assertNull(nav.backFrom("a"))

    nav.open("a", "b")
    nav.open("b", "a")
    assertNull(nav.chatOrigin)
    nav.open("a", "a")
    assertNull(nav.chatOrigin)
  }

  @Test
  fun aDeepLinkedThreadReturnsToItsParentAndThenLeavesChat() {
    val nav = chatNavigation()
    nav.open("x", "y")
    nav.openDeepLinkedChat(chat("child"))
    assertNull("The chat left behind is not where the thread came from", nav.chatOrigin)
    nav.adoptChatParent(origin("other"), chat("sibling"))
    assertNull(nav.chatOrigin)

    val saved = with(ShellNavigation.Saver) { SaverScope { true }.save(nav) }!!
    val restored = ShellNavigation.Saver.restore(saved)!!
    restored.retainChatOrigins(chat("child"))
    restored.adoptChatParent(origin("parent"), chat("child"))
    assertEquals(origin("parent"), restored.backFrom("child"))
    assertNull(restored.backFrom("parent"))
  }

  @Test
  fun onlyTheDeepLinkedThreadItselfAdoptsAParent() {
    val switched = chatNavigation()
    switched.adoptChatParent(origin("parent"), chat("child"))
    assertNull("An ordinary switch adds no history", switched.chatOrigin)

    switched.openDeepLinkedChat(chat("child"))
    switched.retainChatOrigins(chat("elsewhere"))
    switched.adoptChatParent(origin("parent"), chat("child"))
    assertNull(switched.chatOrigin)

    val linked = chatNavigation()
    linked.open("a", "b")
    linked.openDeepLinkedChat(chat("b"))
    linked.adoptChatParent(origin("parent"), chat("b"))
    assertEquals("A notification for the open thread keeps its history", origin("a"), linked.chatOrigin)
  }

  @Test
  fun historyIsBounded() {
    val nav = chatNavigation()
    repeat(MAX_CHAT_ORIGINS + 5) { nav.open("t$it", "t${it + 1}") }
    var steps = 0
    var last = origin("t${MAX_CHAT_ORIGINS + 5}")
    while (true) last = nav.popChatOrigin(last.chat)?.also { steps++ } ?: break
    assertEquals(MAX_CHAT_ORIGINS, steps)
    assertEquals(origin("t5"), last)
  }

  @Test
  fun aDetailOpenedFromAThreadReturnsToTheThreadFirst() {
    val nav = chatNavigation()
    nav.open("a", "b")
    nav.openSettingsRoute(SettingsRoute.Gateway)
    assertNull("Back belongs to Settings here", nav.backFrom("b"))
    nav.back()
    assertEquals(Tab.Chat, nav.activeTab)
    assertEquals(origin("a"), nav.backFrom("b"))
  }

  @Test
  fun eachNestedOriginKeepsItsOwnReadingPlaceThroughRecreation() {
    val nav = chatNavigation()
    val first = origin("a").copy(reading = ChatReadingPosition("message:row-1", 37, "entry-1"))
    val second = origin("b").copy(reading = ChatReadingPosition("message:row-2", 0, null))
    nav.openLinkedChat(first, chat("b"))
    nav.openLinkedChat(second, chat("c"))
    val saved = with(ShellNavigation.Saver) { SaverScope { true }.save(nav) }!!
    val restored = ShellNavigation.Saver.restore(saved)!!
    assertEquals(second, restored.backFrom("c"))
    assertEquals(first, restored.backFrom("b"))
  }

  @Test
  fun historySurvivesRecreation() {
    val nav = chatNavigation()
    nav.open("a", "b")
    nav.open("b", "c")
    val saveAnything = SaverScope { true }
    val saved = with(ShellNavigation.Saver) { saveAnything.save(nav) }!!
    val restored = ShellNavigation.Saver.restore(saved)!!
    restored.retainChatOrigins(chat("c"))
    assertEquals(origin("b"), restored.backFrom("c"))
    assertEquals(origin("a"), restored.backFrom("b"))

    val damaged = ShellNavigation.Saver.restore((saved as List<*>).dropLast(1) + "not json")!!
    assertEquals(Tab.Chat, damaged.activeTab)
    assertNull(damaged.chatOrigin)
  }
}
