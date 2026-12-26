package ai.openclaw.app.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatWorkersTest {
  private val now = 1_800_000_000_000L
  private val parent = ChatSessionEntry(key = "agent:main:main", updatedAtMs = now, ownerAgentId = "main")

  private fun worker(
    name: String,
    status: String? = null,
    active: Boolean? = null,
    runIds: List<String>? = null,
    parentKey: String? = parent.key,
    endedAt: Long? = null,
  ) = ChatSessionEntry(
    key = "agent:main:subagent:$name",
    updatedAtMs = now,
    parentSessionKey = parentKey,
    status = status,
    hasActiveRun = active,
    activeRunIds = runIds,
    endedAt = endedAt,
  )

  private fun project(
    live: List<ChatSessionEntry>,
    roster: List<ChatSessionEntry> = emptyList(),
    parent: ChatSessionEntry? = this.parent,
    swarms: Set<String> = emptySet(),
  ) = projectChatWorkers(parent, chatSessionKeyAliases("main", "main"), live, roster, swarms, now)

  @Test
  fun statesFollowLiveActivityBeforeTheLastResult() {
    val expected =
      listOf(
        worker("a", status = "running", active = true) to ChatWorkerState.Running,
        worker("b", status = "queued") to ChatWorkerState.Queued,
        worker("c").copy(subagentRunState = "active") to ChatWorkerState.Queued,
        worker("d", status = "done").copy(subagentRunState = "active") to ChatWorkerState.Running,
        worker("e", status = "running", active = true).copy(subagentRunState = "paused") to ChatWorkerState.Paused,
        worker("f", status = "done").copy(hasActiveSubagentRun = true) to ChatWorkerState.WaitingOnWorkers,
        worker("g", status = "done", active = true) to ChatWorkerState.Done,
        worker("h", status = "failed") to ChatWorkerState.Failed,
        worker("i", status = "killed") to ChatWorkerState.Stopped,
        worker("j", status = "timeout") to ChatWorkerState.TimedOut,
        worker("k").copy(subagentRunState = "interrupted") to ChatWorkerState.Interrupted,
        worker("l", endedAt = now) to ChatWorkerState.Done,
        worker("m") to ChatWorkerState.Idle,
      )
    for ((session, state) in expected) assertEquals(session.key, state, chatWorkerState(session))
  }

  @Test
  fun projectionKeepsFinishedWorkersAndLeavesOutOtherChats() {
    val workers =
      project(
        live =
          listOf(
            parent,
            worker("done", status = "done", endedAt = now - 60_000),
            worker("running", status = "running", active = true),
            worker("other", status = "running", active = true, parentKey = "agent:main:elsewhere"),
            worker("archived", status = "running", active = true).copy(archived = true),
            // A chat the user forked on purpose is not a worker.
            ChatSessionEntry("agent:main:fork", now, parentSessionKey = parent.key, createdVia = "operator"),
            worker("root", status = "done").copy(sidebarRoot = true),
          ),
      )
    assertEquals(listOf("agent:main:subagent:running", "agent:main:subagent:done"), workers.all.map { it.key })
    assertEquals(1, workers.working)
    assertEquals(1, workers.recentlyFinished)
    assertEquals(listOf("agent:main:subagent:done"), workers.finished.map { it.key })
    assertTrue(workers.active)
    assertTrue(workers.pillVisible)
  }

  @Test
  fun liveRowsReplaceRosterRowsAndOtherAgentsWorkersStayListed() {
    val stale = worker("one", status = "running", active = true, runIds = listOf("run-1"))
    val foreign = ChatSessionEntry("agent:coder:subagent:two", now, spawnedBy = parent.key, hasActiveRun = true, activeRunIds = listOf("run-2"))
    val workers = project(live = listOf(worker("one", status = "done", endedAt = now)), roster = listOf(stale, foreign))
    assertEquals(listOf("agent:coder:subagent:two", "agent:main:subagent:one"), workers.all.map { it.key })
    assertEquals("coder", workers.all.first().agentId)
    assertEquals(ChatWorkerState.Done, workers.all.last().state)
    assertEquals(1, workers.working)
  }

  @Test
  fun aNewerLiveRowThatNamesAnotherParentEvictsTheRosterRow() {
    val listed = worker("one", status = "running", active = true, runIds = listOf("run-1"))
    val moved = listed.copy(parentSessionKey = "agent:main:elsewhere")
    assertTrue(project(live = listOf(moved), roster = listOf(listed)).all.isEmpty())
    assertTrue(project(live = listOf(moved.copy(updatedAtMs = now + 1)), roster = listOf(listed)).all.isEmpty())
    // The roster was read after the move back, so the older live row says nothing about it.
    assertEquals(listOf(listed.key), project(live = listOf(moved.copy(updatedAtMs = now - 1)), roster = listOf(listed)).all.map { it.key })
  }

  @Test
  fun aWorkerArchivedLiveDisappearsEvenWhenTheRosterStillListsIt() {
    val row = worker("one", status = "done", endedAt = now)
    assertTrue(project(live = listOf(row.copy(archived = true)), roster = listOf(row)).all.isEmpty())
  }

  @Test
  fun swarmMembersAreListedButNotCountedTwice() {
    val member = worker("member", status = "running", active = true).copy(swarmGroupId = "research")
    val workers = project(live = listOf(member, worker("solo", status = "running", active = true)), swarms = setOf("research"))
    assertEquals(2, workers.all.size)
    assertEquals(1, workers.working)
    val onlySwarm = project(live = listOf(member), swarms = setOf("research"))
    assertFalse(onlySwarm.pillVisible)
    assertTrue("Stop still reflects a running swarm", onlySwarm.active)
  }

  @Test
  fun oldResultsAndIdleRowsDoNotKeepThePill() {
    val old = worker("old", status = "done", endedAt = now - RECENT_WORKER_WINDOW_MS)
    val workers = project(live = listOf(old, worker("idle")))
    assertEquals(2, workers.finished.size)
    assertFalse(workers.pillVisible)
    assertFalse(workers.active)
  }

  @Test
  fun unexplainedParentActivityShowsWorkWithoutInventingACount() {
    val reporting = parent.copy(hasActiveSubagentRun = true)
    val unlisted = project(live = emptyList(), parent = reporting)
    assertTrue(unlisted.unlistedActivity)
    assertTrue(unlisted.active)
    assertEquals(0, unlisted.working)
    assertFalse(project(live = listOf(worker("one", active = true)), parent = reporting).unlistedActivity)
    assertFalse(project(live = emptyList(), parent = reporting.copy(subagentRunState = "active")).unlistedActivity)
  }

  @Test
  fun pausedWorkersAreUnfinishedButNeverStoppable() {
    val paused = worker("paused", status = "running", active = true, runIds = listOf("run-1")).copy(subagentRunState = "paused")
    val workers = project(live = listOf(paused))
    assertEquals(1, workers.paused)
    assertFalse(workers.active)
    assertNull(workers.unfinished.single().stopRunId)
  }

  @Test
  fun stopNeedsExactlyOneRun() {
    assertEquals("run-1", chatWorkerStopRunId(worker("a", active = true, runIds = listOf("run-1", " run-1 "))))
    assertEquals("run-q", chatWorkerStopRunId(worker("q", status = "queued", runIds = listOf("run-q"))))
    assertNull(chatWorkerStopRunId(worker("b", active = true, runIds = listOf("run-1", "run-2"))))
    assertNull(chatWorkerStopRunId(worker("c", active = true)))
    assertNull(chatWorkerStopRunId(worker("d", status = "done", runIds = listOf("run-1"))))
  }

  @Test
  fun composerStopTargetsOnlyWhatItMayEnd() {
    fun action(
      parent: Boolean,
      workers: Boolean,
      canStopParent: Boolean = true,
      canStopWorkers: Boolean = true,
    ) = resolveChatStopAction(parent, workers, canStopParent, canStopWorkers)

    assertEquals("parent only", ChatStopAction.AbortRun, action(parent = true, workers = false))
    assertEquals("the Gateway may end the workers too", ChatStopAction.ConfirmRun, action(parent = true, workers = true))
    assertEquals("workers only", ChatStopAction.InspectWorkers, action(parent = false, workers = true))
    assertEquals("no single parent run", ChatStopAction.InspectWorkers, action(parent = true, workers = true, canStopParent = false))
    assertEquals("no single parent run, no workers", ChatStopAction.ReadOnly, action(parent = true, workers = false, canStopParent = false))
    for ((parent, workers) in listOf(true to true, true to false, false to true)) {
      assertEquals("read-only $parent $workers", ChatStopAction.ReadOnly, action(parent, workers, canStopParent = false, canStopWorkers = false))
    }
    assertEquals("idle", ChatStopAction.None, action(parent = false, workers = false))
  }

  @Test
  fun parentResolutionPrefersTheExplicitParentAndRejectsImpostors() {
    val child = worker("one").copy(spawnedBy = "agent:main:spawner")
    assertEquals(parent.key, chatParentSessionKey(child))
    assertEquals("agent:main:spawner", chatParentSessionKey(child.copy(parentSessionKey = null)))
    assertNull(chatParentSessionKey(child.copy(sidebarRoot = true)))
    assertNull(chatParentSessionKey(child.copy(parentSessionKey = child.key, spawnedBy = null)))
    assertNull(chatParentSessionKey(null))

    assertEquals("main", validatedChatParent(parent.key, "main", parent)?.ownerAgentId)
    // The same bare key names a different chat for every agent.
    assertEquals("work", validatedChatParent("thread", "work", ChatSessionEntry("thread", now, ownerAgentId = "work"))?.ownerAgentId)
    assertNull(validatedChatParent("thread", "work", ChatSessionEntry("thread", now, ownerAgentId = "main")))
    assertNull(validatedChatParent("thread", "work", ChatSessionEntry("thread", now)))
    assertNull(validatedChatParent(parent.key, "main", parent.copy(key = "agent:main:other")))
    assertNull(validatedChatParent(parent.key, "main", parent.copy(archived = true)))
    // A worker can belong to another agent than its parent.
    assertEquals(parent.key, validatedChatParent(parent.key, "coder", parent)?.key)
  }

  @Test
  fun workerOutputComesOnlyFromTheRequestedWorker() {
    fun parse(json: String) = parseChatWorkerOutput(chatControllerTestJson.parseToJsonElement(json), "agent:main:subagent:one")
    assertEquals(
      ChatWorkerOutput.Loaded(listOf(ChatWorkerMessage("assistant", "Found it"))),
      parse(
        """{"previews":[{"key":"agent:main:other","status":"ok","items":[{"role":"user","text":"No"}]},""" +
          """{"key":"agent:main:subagent:one","status":"ok","items":[{"role":"assistant","text":" Found it "},{"role":"tool","text":" "}]}]}""",
      ),
    )
    assertEquals(ChatWorkerOutput.Loaded(emptyList()), parse("""{"previews":[{"key":"agent:main:subagent:one","status":"empty","items":[]}]}"""))
    assertEquals(ChatWorkerOutput.Unavailable, parse("""{"previews":[{"key":"agent:main:subagent:one","status":"missing","items":[]}]}"""))
    assertEquals(ChatWorkerOutput.Unavailable, parse("""{"previews":[]}"""))
  }
}
