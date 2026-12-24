package ai.openclaw.app.chat

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
        )
      val store = relaunch(this)
      store.openSession().publish { drafts }
      store.flush()

      assertEquals(drafts, relaunch(this).openSession().restored)
    }

  @Test
  fun clearedTextLeavesTheDiskWithoutWaitingForTheEditDelay() =
    runTest {
      val session = relaunch(this).openSession()
      session.publish { listOf(StoredChatDraft(main, "secret plan")) }
      testScheduler.runCurrent()
      awaitDisk { "secret plan" in it }

      session.publish { emptyList() }
      testScheduler.runCurrent()
      awaitDisk { "secret plan" !in it }

      val olderSavedState = SavedChatDrafts(listOf(StoredChatDraft(main, "secret plan")), revision = 1)
      assertEquals("A cleared store must not fall back to older saved state", emptyList<StoredChatDraft>(), relaunch(this).openSession(olderSavedState).restored)
    }

  @Test
  fun editsToOneDraftShareADelayedWriteThatKeepsTheLatestText() =
    runTest {
      val session = relaunch(this).openSession()
      session.publish { listOf(StoredChatDraft(main, "a")) }
      testScheduler.runCurrent()
      awaitDisk { "\"a\"" in it }

      session.publish { listOf(StoredChatDraft(main, "ab")) }
      session.publish { listOf(StoredChatDraft(main, "abc")) }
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
      store.openSession().publish { listOf(pending, edited) }
      store.flush()

      assertEquals(listOf(pending, edited), relaunch(this).openSession().restored)
    }

  @Test
  fun storageKeepsTheNewestDraftsAndNeverSplitsASurrogatePair() =
    runTest {
      val tooLong = "x".repeat(CHAT_DRAFT_STORE_MAX_TEXT_CHARS - 1) + "\uD83D\uDCDD"
      val store = relaunch(this)
      store.openSession().publish {
        List(CHAT_DRAFT_STORE_MAX_DRAFTS + 2) { StoredChatDraft(main.copy(sessionKey = "session-$it"), if (it == CHAT_DRAFT_STORE_MAX_DRAFTS) tooLong else "draft $it") }
      }
      store.flush()

      val restored = relaunch(this).openSession().restored
      assertEquals((2 until CHAT_DRAFT_STORE_MAX_DRAFTS + 2).map { "session-$it" }, restored.map { it.owner.sessionKey })
      assertEquals("x".repeat(CHAT_DRAFT_STORE_MAX_TEXT_CHARS - 1), restored[restored.lastIndex - 1].text)
    }

  @Test
  fun unreadableFilesAreDiscardedAndTheNextDraftStillSaves() =
    runTest {
      for (broken in listOf("", "{", "[]", """{"version":99,"drafts":[]}""", """{"version":1,"drafts":[{"text":"no owner"}]}""")) {
        file.writeText(broken)
        val store = relaunch(this)
        val saved = listOf(StoredChatDraft(main, "saved state"))
        val session = store.openSession(SavedChatDrafts(saved))
        assertEquals("$broken must leave saved state as the only copy", saved, session.restored)
        assertFalse(file.exists())

        session.publish { listOf(StoredChatDraft(main, "fresh")) }
        store.flush()
        assertEquals(
          "fresh",
          relaunch(this)
            .openSession()
            .restored
            .single()
            .text,
        )
        file.delete()
      }
    }

  @Test
  fun forgettingAGatewayErasesOnlyItsText() =
    runTest {
      val kept = StoredChatDraft(main.copy(gatewayStableId = "gateway-b"), "keep")
      val store = relaunch(this)
      store.openSession().publish { listOf(StoredChatDraft(main, "forget me"), kept) }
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
      first.publish { listOf(StoredChatDraft(main, "first window")) }
      val second = store.openSession()
      assertEquals("A draft in use stays with its composer", emptyList<StoredChatDraft>(), second.restored)
      val other = StoredChatDraft(main.copy(sessionKey = "agent:main:other"), "second window")
      second.publish { listOf(other) }
      first.publish { emptyList() }
      second.close()
      store.flush()

      assertEquals(listOf(other), store.openSession().restored)
      assertEquals(listOf(other), relaunch(this).openSession().restored)
    }

  @Test
  fun unboundPrivateAndPlaceholderChatsNeverReachTheDisk() =
    runTest {
      val memoryOnly =
        listOf(
          main.copy(gatewayStableId = null),
          main.copy(routingVerified = false),
          main.copy(sessionKey = "agent:main:dashboard:incognito-7f3a"),
          main.copy(sessionKey = "agent:main:subagent:Incognito-7f3a"),
          main.copy(sessionKey = "agent:main:catalog:codex:thread"),
          main.copy(sessionKey = "unknown"),
        ).map { StoredChatDraft(it, "private text") }
      val kept = StoredChatDraft(main, "ordinary text")
      val store = relaunch(this)
      val revision = store.openSession().publish { memoryOnly + kept }
      store.flush()

      assertFalse("private text" in file.readText())
      assertEquals(listOf(kept), relaunch(this).openSession().restored)
      // Ordinary process recreation still has them in the Activity's own saved state.
      assertEquals(listOf(kept) + memoryOnly, relaunch(this).openSession(SavedChatDrafts(memoryOnly + kept, revision)).restored)
    }

  @Test
  fun aComposerThatStillHoldsRetiredTextCannotPublishItAgain() =
    runTest {
      val retired = StoredChatDraft(main, "old account")
      val other = StoredChatDraft(main.copy(gatewayStableId = "gateway-b"), "keep")
      val store = relaunch(this)
      var purge: ((ChatComposerOwner) -> Boolean)? = null
      val stale = store.openSession(onRetired = { purge = it })
      stale.publish { listOf(retired, other) }

      store.removeGateway("gateway-a")
      // The other window has not run its purge yet and edits an unrelated chat.
      stale.publish { listOf(retired, other.copy(text = "keep this")) }
      store.flush()
      assertFalse("old account" in file.readText())

      stale.publish { listOf(other) }
      stale.acknowledgeRetirement(checkNotNull(purge))
      val signedInAgain = StoredChatDraft(main, "new account")
      stale.publish { listOf(other, signedInAgain) }
      store.flush()
      assertEquals(listOf(other, signedInAgain), relaunch(this).openSession().restored)
    }

  @Test
  fun deletingAChatErasesItsDraftWhenNoComposerIsOpen() =
    runTest {
      val kept = StoredChatDraft(main.copy(sessionKey = "agent:main:other"), "other chat")
      val writer = relaunch(this)
      writer.openSession().publish { listOf(StoredChatDraft(main, "deleted chat"), kept) }
      writer.flush()

      val store = relaunch(this)
      store.retire { it.matchesSession("gateway-a", "main", "main", mainSessionKey = "agent:main:main") }
      store.flush()

      assertFalse("deleted chat" in file.readText())
      assertEquals(listOf(kept), store.openSession().restored)
    }

  @Test
  fun savedStateFromBeforeARetirementCannotRestoreItsText() =
    runTest {
      val unverified = StoredChatDraft(main.copy(routingVerified = false), "old account")
      val unbound = StoredChatDraft(main.copy(gatewayStableId = null), "not paired yet")
      val first = relaunch(this)
      val savedAt = first.openSession().publish { listOf(StoredChatDraft(main, "old account"), unverified, unbound) }
      first.removeGateway("gateway-a")

      val saved = SavedChatDrafts(listOf(StoredChatDraft(main, "old account"), unverified, unbound), savedAt)
      assertEquals(listOf(unbound), relaunch(this).openSession(saved).restored)
    }

  @Test
  fun savedStateWinsOnlyWhenItOutranTheLastDiskWrite() =
    runTest {
      val background = StoredChatDraft(main.copy(sessionKey = "agent:main:other"), "other window")
      val store = relaunch(this)
      val session = store.openSession()
      session.publish { listOf(background, StoredChatDraft(main, "half")) }
      store.flush()
      // The process dies before this edit's delayed write.
      val edited = StoredChatDraft(main, "half a sentence")
      val newer = session.publish { listOf(background, edited) }
      val bytes = file.readBytes()

      assertEquals(listOf(background, edited), relaunch(this).openSession(SavedChatDrafts(listOf(edited), newer)).restored)
      // The recovered edit is on disk now and outlives a second kill that has no saved state.
      testScheduler.runCurrent()
      awaitDisk { "half a sentence" in it }

      file.writeBytes(bytes)
      val older = SavedChatDrafts(listOf(StoredChatDraft(main, "h")), revision = newer - 2)
      assertEquals(listOf(background, StoredChatDraft(main, "half")), relaunch(this).openSession(older).restored)
    }

  @Test
  fun textEditedAfterTheLastWriteAndThenSentHidesItsOlderCopyOnDisk() =
    runTest {
      val store = relaunch(this)
      val session = store.openSession()
      session.publish { listOf(StoredChatDraft(main, "first wording")) }
      store.flush()
      val onDisk = file.readBytes()
      session.publish { listOf(StoredChatDraft(main, "second wording")) }
      val pending = StoredChatDraft(main, "second wording", pendingCommandId = "command-1")
      val saved = SavedChatDrafts(listOf(pending), session.publish { listOf(pending) }, session.droppedKeys())
      // The process dies before the file learns about the edit or the send.
      store.flush()
      file.writeBytes(onDisk)

      assertEquals(listOf(pending), relaunch(this).openSession(saved).restored)
    }

  @Test
  fun aSendReturnedToTheComposerAndEditedLeavesNoPendingCopyBehind() =
    runTest {
      val store = relaunch(this)
      val session = store.openSession()
      session.publish { listOf(StoredChatDraft(main, "refused", pendingCommandId = "command-1")) }
      store.flush()
      val onDisk = file.readBytes()
      val edited = StoredChatDraft(main, "refused, then reworded")
      val saved = SavedChatDrafts(listOf(edited), session.publish { listOf(edited) }, session.droppedKeys())
      store.flush()
      file.writeBytes(onDisk)

      assertEquals(listOf(edited), relaunch(this).openSession(saved).restored)
    }

  @Test
  fun clearedTextStaysClearedWhenTheProcessDiesBeforeTheWrite() =
    runTest {
      val other = StoredChatDraft(main.copy(sessionKey = "agent:main:other"), "other window")
      val store = relaunch(this)
      val background = store.openSession()
      background.publish { listOf(other) }
      val session = store.openSession()
      session.publish { listOf(StoredChatDraft(main, "secret plan")) }
      store.flush()
      val onDisk = file.readBytes()
      val saved = SavedChatDrafts(emptyList(), session.publish { emptyList() }, session.droppedKeys())
      assertEquals(setOf(ChatDraftKey(main)), saved.dropped)
      store.flush()
      assertEquals("Nothing is left to remember once the file agrees", emptySet<ChatDraftKey>(), session.droppedKeys())
      file.writeBytes(onDisk)

      assertEquals("Only the other window's draft may return", listOf(other), relaunch(this).openSession(saved).restored)
    }

  @Test
  fun aCheckpointThatDidNotReachTheDiskReportsFailure() =
    runTest {
      val draft = StoredChatDraft(main, "keep me")
      val cannotOpen = File(file.parentFile, "${file.name}.new")
      assertTrue(cannotOpen.mkdirs())
      val store = relaunch(this)
      store.openSession().publish { listOf(draft) }
      assertFalse(store.checkpoint())
      assertTrue(cannotOpen.delete())

      // AtomicFile itself only logs this one: the new copy is written but cannot replace the old.
      val blocked = File(file, "blocker")
      assertTrue(blocked.mkdirs())
      assertFalse(store.checkpoint())

      assertTrue(file.deleteRecursively())
      assertTrue(store.checkpoint())
      assertEquals(listOf(draft), relaunch(this).openSession().restored)
    }

  @Test
  fun savedStateWrittenBetweenARetirementAndItsPurgeCannotOutrankIt() =
    runTest {
      val retired = StoredChatDraft(main, "old account")
      val other = StoredChatDraft(main.copy(gatewayStableId = "gateway-b"), "keep")
      val store = relaunch(this)
      var purge: ((ChatComposerOwner) -> Boolean)? = null
      val session = store.openSession(onRetired = { purge = it })
      session.publish { listOf(retired, other) }
      store.removeGateway("gateway-a")
      val onDisk = file.readBytes()
      assertTrue(session.isRetired(main))

      val stale = listOf(retired, other.copy(text = "keep this"))
      val saved = SavedChatDrafts(stale, session.publish { stale }, session.droppedKeys())
      store.flush()
      file.writeBytes(onDisk)
      assertEquals(listOf(other), relaunch(this).openSession(saved).restored)

      session.acknowledgeRetirement(checkNotNull(purge))
      assertFalse("Signing in again starts clean", session.isRetired(main))
    }

  @Test
  fun openingAfterLoadNeedsNoFileAccess() =
    runTest {
      val draft = StoredChatDraft(main, "typed before relaunch")
      relaunch(this).apply { openSession().publish { listOf(draft) } }.flush()

      val store = relaunch(this)
      store.load()
      // Startup opens the session on the main thread; with the file gone, only memory can answer.
      assertTrue(file.delete())
      assertEquals(listOf(draft), store.openSession().restored)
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
