package ai.openclaw.app.chat

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class ChatDraftStoreTest {
  @get:Rule
  val folder = TemporaryFolder()

  private val file by lazy { File(folder.root, "chat-drafts.json") }
  private val main = ChatComposerOwner("gateway-a", "main", "agent:main:main")

  /** A second store over the same file is a new process: nothing but the disk is shared. */
  private fun relaunch(scope: CoroutineScope) = ChatDraftStore(file, scope)

  @Test
  fun everyGatewayAndSessionDraftSurvivesAColdRestart() =
    runTest {
      val drafts =
        listOf(
          StoredChatDraft(main, "half-typed \uD83D\uDCDD\nsecond line"),
          StoredChatDraft(main.copy(sessionKey = "agent:main:other"), "other chat"),
          StoredChatDraft(main.copy(gatewayStableId = "gateway-b"), "other gateway"),
          StoredChatDraft(main.copy(gatewayStableId = null, routingVerified = false), "unpaired"),
        )
      val store = relaunch(this)
      assertNull("No file is not the same as no drafts", store.openSession().also { it.publish(drafts) }.restored)
      store.flush()

      assertEquals(drafts, relaunch(this).openSession().restored)
    }

  @Test
  fun clearedTextLeavesTheDiskWithoutWaitingForTheEditDelay() =
    runTest {
      val session = relaunch(this).openSession()
      session.publish(listOf(StoredChatDraft(main, "secret plan")))
      testScheduler.runCurrent()
      awaitDisk { "secret plan" in it }

      session.publish(emptyList())
      testScheduler.runCurrent()
      awaitDisk { "secret plan" !in it }

      assertEquals("A cleared store must not fall back to older saved state", emptyList<StoredChatDraft>(), relaunch(this).openSession().restored)
    }

  @Test
  fun editsToOneDraftShareADelayedWriteThatKeepsTheLatestText() =
    runTest {
      val session = relaunch(this).openSession()
      session.publish(listOf(StoredChatDraft(main, "a")))
      testScheduler.runCurrent()
      awaitDisk { "\"a\"" in it }

      session.publish(listOf(StoredChatDraft(main, "ab")))
      session.publish(listOf(StoredChatDraft(main, "abc")))
      testScheduler.runCurrent()
      assertFalse("abc" in file.readText())
      advanceTimeBy(1_000)
      awaitDisk { "abc" in it }
    }

  @Test
  fun anUnconfirmedSendKeepsItsCommandAcrossRestart() =
    runTest {
      val pending = StoredChatDraft(main, "sending", pendingCommandId = "command-1")
      val edited = StoredChatDraft(main, "next message")
      val store = relaunch(this)
      store.openSession().publish(listOf(pending, edited))
      store.flush()

      assertEquals(listOf(pending, edited), relaunch(this).openSession().restored)
    }

  @Test
  fun storageKeepsTheNewestDraftsAndNeverSplitsASurrogatePair() =
    runTest {
      val tooLong = "x".repeat(CHAT_DRAFT_STORE_MAX_TEXT_CHARS - 1) + "\uD83D\uDCDD"
      val store = relaunch(this)
      store.openSession().publish(
        List(CHAT_DRAFT_STORE_MAX_DRAFTS + 2) { StoredChatDraft(main.copy(sessionKey = "session-$it"), if (it == CHAT_DRAFT_STORE_MAX_DRAFTS) tooLong else "draft $it") },
      )
      store.flush()

      val restored = checkNotNull(relaunch(this).openSession().restored)
      assertEquals((2 until CHAT_DRAFT_STORE_MAX_DRAFTS + 2).map { "session-$it" }, restored.map { it.owner.sessionKey })
      assertEquals("x".repeat(CHAT_DRAFT_STORE_MAX_TEXT_CHARS - 1), restored[restored.lastIndex - 1].text)
    }

  @Test
  fun unreadableFilesAreDiscardedAndTheNextDraftStillSaves() =
    runTest {
      for (broken in listOf("", "{", "[]", """{"version":99,"drafts":[]}""", """{"version":1,"drafts":[{"text":"no owner"}]}""")) {
        file.writeText(broken)
        val store = relaunch(this)
        val session = store.openSession()
        assertNull("$broken must offer no drafts", session.restored)
        assertFalse(file.exists())

        session.publish(listOf(StoredChatDraft(main, "fresh")))
        store.flush()
        assertEquals(
          "fresh",
          relaunch(this)
            .openSession()
            .restored
            ?.single()
            ?.text,
        )
        file.delete()
      }
    }

  @Test
  fun forgettingAGatewayErasesOnlyItsText() =
    runTest {
      val kept = StoredChatDraft(main.copy(gatewayStableId = "gateway-b"), "keep")
      val store = relaunch(this)
      store.openSession().publish(listOf(StoredChatDraft(main, "forget me"), kept))
      store.flush()

      // The retired text may still be waiting on disk with no open composer.
      relaunch(this).removeGateway("gateway-a")

      assertFalse("forget me" in file.readText())
      assertEquals(listOf(kept), relaunch(this).openSession().restored)
    }

  @Test
  fun twoOpenComposersDoNotEraseEachOther() =
    runTest {
      val store = relaunch(this)
      val first = store.openSession()
      first.publish(listOf(StoredChatDraft(main, "first window")))
      val second = store.openSession()
      assertEquals("A draft in use stays with its composer", emptyList<StoredChatDraft>(), second.restored)
      val other = StoredChatDraft(main.copy(sessionKey = "agent:main:other"), "second window")
      second.publish(listOf(other))
      first.publish(emptyList())
      second.close()
      store.flush()

      assertEquals(listOf(other), store.openSession().restored)
      assertEquals(listOf(other), relaunch(this).openSession().restored)
    }

  /** The write itself runs on the IO dispatcher, outside virtual time. */
  private fun awaitDisk(matches: (String) -> Boolean) {
    val deadline = System.nanoTime() + 5_000_000_000
    while (System.nanoTime() < deadline) {
      if (file.exists() && matches(file.readText())) return
      Thread.sleep(5)
    }
    assertTrue("Unexpected draft file: ${if (file.exists()) file.readText() else "missing"}", false)
  }
}
