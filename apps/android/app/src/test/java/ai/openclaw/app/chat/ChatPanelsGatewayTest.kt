package ai.openclaw.app.chat

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ChatPanelsGatewayTest {
  private data class Call(
    val gateway: String,
    val method: String,
    val params: JsonObject,
    val connectionRevision: Long?,
  ) {
    fun text(key: String): String? = params[key]?.jsonPrimitive?.content

    fun sessionKeys(): List<String> {
      val keys = params.getValue("sessionKeys").jsonArray
      return keys.map { it.jsonPrimitive.content }
    }
  }

  private val target = ChatPanelTarget("gateway-a", "agent:coder:main", "coder")
  private val calls = mutableListOf<Call>()
  private val replies = mutableMapOf<String, String>()
  private val events = MutableSharedFlow<String>()
  private val gateway =
    ChatPanelGateway(
      requester = { gatewayStableId, connectionRevision, method, paramsJson, _ ->
        calls += Call(gatewayStableId, method, Json.parseToJsonElement(paramsJson).jsonObject, connectionRevision)
        replies[method] ?: "{}"
      },
      pullRequestEvents = events,
    )

  private fun obj(text: String) = Json.parseToJsonElement(text).jsonObject

  @Test
  fun everyCallNamesItsOwnGatewayChatAndAgent() =
    runTest {
      gateway.details(target)
      gateway.files(target, 7L, folder = "src")
      gateway.outputs(target)
      gateway.processes(target)
      gateway.sideChat(target)
      gateway.research(target)
      gateway.askSideChat(target, "ask-1", "Why?") { true }
      gateway.resetSideChat(target, "ask-1") { true }
      calls.forEach { call ->
        assertEquals("gateway-a", call.gateway)
        assertEquals(call.method, "agent:coder:main", call.text("sessionKey") ?: call.text("key"))
        assertEquals("coder", call.text("agentId"))
      }
      assertEquals("src", calls.single { it.method == "sessions.files.list" }.text("path"))
      assertEquals("Why?", calls.single { it.method == "sessions.companion.ask" }.text("question"))
      assertEquals("ask-1", calls.single { it.method == "sessions.companion.reset" }.text("cancelAskId"))
      gateway.resetSideChat(target) { true }
      assertFalse("Without an id the whole side chat is cleared", calls.last().params.containsKey("cancelAskId"))
    }

  @Test
  fun workspaceReadsNameTheConnectionThatOpenedTheWorkspace() =
    runTest {
      gateway.files(target, 7L, search = "App")
      gateway.file(target, 7L, "src/App.kt")
      gateway.outputs(target)
      assertEquals(listOf("sessions.files.list" to 7L, "sessions.files.get" to 7L, "artifacts.list" to null), calls.map { it.method to it.connectionRevision })
    }

  @Test
  fun aFileReadAndWrittenIsListedOnce() =
    runTest {
      replies["sessions.files.list"] =
        """{"root":"/work","files":[
          {"path":"/work/a.kt","workspacePath":"a.kt","name":"a.kt","kind":"read","missing":false},
          {"path":"/work/a.kt","workspacePath":"a.kt","name":"a.kt","kind":"modified","missing":false,"size":12},
          {"path":"b.kt","name":"b.kt","kind":"read","missing":true}],
          "browser":{"path":"","entries":[{"path":"src","name":"src","kind":"directory"}],"truncated":true}}"""
      val files = gateway.files(target, 7L)
      assertEquals(listOf("a.kt", "b.kt"), files.touched.map { it.displayPath })
      assertEquals(ChatFileActivity.ReadAndWritten, files.touched.first().activity)
      assertEquals("The Gateway gets back the path it gave", "/work/a.kt", files.touched.first().path)
      assertFalse(files.touched.last().openable)
      assertTrue(files.entries.single().directory)
      assertTrue(files.truncated)
    }

  @Test
  fun filePreviewRefusesWhatItCannotShow() {
    val text = parseChatPanelFileContent(obj("""{"file":{"path":"a.kt","name":"a.kt","content":"hi","size":2}}"""))
    assertEquals("hi", text?.content)
    assertNull(parseChatPanelFileContent(obj("""{"file":{"path":"a.bin","name":"a.bin","previewKind":"unsupported"}}""")))
    assertNull(parseChatPanelFileContent(obj("""{"file":{"path":"a.kt","name":"a.kt","missing":true,"content":""}}""")))
    assertNull(parseChatPanelFileContent(obj("""{"file":{"path":"a.pdf","contentEncoding":"base64","mimeType":"application/pdf","content":"AA=="}}""")))
  }

  @Test
  fun detailsReadOwnerPeopleAndWorkspace() =
    runTest {
      replies["sessions.describe"] =
        """{"session":{"owner":{"actor":{"label":"Adam"}},"participants":[{"label":"Adam"},{"label":"Or"}],"participantCount":3,
          "visibility":"shared","sharingRole":"owner","worktree":{"branch":"feat/x","repoRoot":"/code/openclaw/"},"spawnedCwd":"/code/wt",
          "workspaceReadDisabledReason":"sandboxed"}}"""
      val details = gateway.details(target)
      assertEquals("Adam", details.owner)
      assertEquals(listOf("Adam", "Or"), details.participants)
      assertEquals(3, details.participantCount)
      assertEquals("feat/x", details.branch)
      assertEquals("openclaw", details.repository)
      assertEquals("/code/wt", details.folder)
      assertTrue(details.worktree)
      assertEquals(ChatWorkspaceAccess.Denied, details.workspaceAccess)
      replies["sessions.describe"] = """{"session":null}"""
      assertEquals(ChatSessionDetails(), gateway.details(target))
    }

  @Test
  fun onlyAnExplicitNullOpensTheWorkspace() {
    fun access(session: String) = parseChatSessionDetails(obj(session)).workspaceAccess
    assertEquals(ChatWorkspaceAccess.Allowed, access("""{"workspaceReadDisabledReason":null}"""))
    assertEquals(ChatWorkspaceAccess.Denied, access("""{"workspaceReadDisabledReason":"sandboxed"}"""))
    for (unclear in listOf("{}", """{"workspaceReadDisabledReason":""}""", """{"workspaceReadDisabledReason":{}}""")) {
      assertEquals(unclear, ChatWorkspaceAccess.Unknown, access(unclear))
    }
    assertEquals(ChatWorkspaceAccess.Unknown, ChatSessionDetails().workspaceAccess)
  }

  @Test
  fun onlyTheRepositoryHostMayLeaveTheApp() {
    for (trusted in listOf("https://github.com/openclaw/openclaw/pull/7", "https://GitHub.com:443/o/r/pull/1", "https://github.com/o/r/pull/new/feat/x%20y")) {
      assertEquals(trusted, trustedRepositoryUrl(trusted))
    }
    val refused =
      listOf(
        "https://evil.example/openclaw/openclaw/pull/7",
        "https://github.com.evil.example/o/r/pull/7",
        "https://evil.example/https://github.com/o/r/pull/7",
        "https://notgithub.com/o/r/pull/7",
        "https://github.com@evil.example/o/r/pull/7",
        "https://user:secret@github.com/o/r/pull/7",
        "https://github.com:8443/o/r/pull/7",
        "https://github.com\\@evil.example/o/r/pull/7",
        "http://github.com/o/r/pull/7",
        "javascript:alert(1)//github.com",
        "https:github.com/o/r",
        "https://github.com/o/r/pull/7 https://evil.example",
        "",
        null,
      )
    for (url in refused) assertNull("$url", trustedRepositoryUrl(url))
  }

  @Test
  fun anUntrustedPullRequestIsListedWithoutALink() {
    val pulls =
      parseChatPullRequests(
        obj(
          """{"sessions":{"main":{"branch":{"branch":"feat/x","createUrl":"https://evil.example/new"},
            "pullRequests":[{"number":7,"title":"Panels","owner":"o","repo":"r","url":"https://evil.example/o/r/pull/7","state":"open"}]}}}""",
        ),
        "main",
      )
    assertEquals(7, pulls?.pullRequests?.single()?.number)
    assertNull(pulls?.pullRequests?.single()?.url)
    assertNull(pulls?.createUrl)
  }

  @Test
  fun portalsNameNoChatAndShowNoToken() =
    runTest {
      replies["portal.list"] =
        """{"portals":[{"id":"p1","title":"Preview","publicUrl":"https://gw.example:9000/?t=secret","url":"https://gw.example:9000/?t=secret","tokenQuery":"t=secret"},{"id":"p2"}]}"""
      val portal = gateway.portals(target).single()
      assertEquals(ChatPanelPortal("p1", "Preview", "https://gw.example:9000/", null), portal)
      assertTrue(calls.single().params.isEmpty())
    }

  @Test
  fun researchListsThisChatsJobs() =
    runTest {
      replies["deep-research.view.v1.list"] = """{"version":1,"jobs":[{"jobId":"j1","title":"Batteries","state":"running","summary":"Gathering"},{"jobId":"j2"}]}"""
      assertEquals(listOf(ChatPanelResearch("j1", "Batteries", "running", "Gathering")), gateway.research(target))
    }

  @Test
  fun aStaleSideChatWriteIsRefusedBeforeItIsSent() =
    runTest {
      assertTrue(runCatching { gateway.askSideChat(target, "ask-1", "Why?") { false } }.exceptionOrNull() is CancellationException)
      assertTrue(runCatching { gateway.resetSideChat(target) { false } }.exceptionOrNull() is CancellationException)
      assertTrue(calls.isEmpty())
    }

  @Test
  fun processesPutRunningFirstAndSkipUnknownStates() {
    val processes =
      parseChatPanelProcesses(
        obj(
          """{"processes":[{"instanceId":"1","name":"build","status":"failed","startedAt":50,"endedAt":60,"exitCode":2},
            {"instanceId":"2","name":"serve","status":"running","startedAt":10,"tail":"ready"},
            {"instanceId":"3","name":"x","status":"mystery","startedAt":99}]}""",
        ),
      )
    assertEquals(listOf("2", "1"), processes.map { it.instanceId })
    assertEquals(2L, processes.last().exitCode)
  }

  @Test
  fun pullRequestsFollowOneChatAndHandTheSubscriptionBack() =
    runTest {
      val updates = mutableListOf<ChatPullRequests>()
      val watching = launch { gateway.watchPullRequests(target) { updates += it } }
      runCurrent()
      assertEquals(listOf("agent:coder:main"), calls.single().sessionKeys())
      events.emit("""{"sessions":{"agent:other:main":{"pullRequests":[]}}}""")
      events.emit("not json")
      events.emit(
        """{"sessions":{"agent:coder:main":{"status":"ready","branch":{"branch":"feat/x","createUrl":"http://plain.example/new"},
          "pullRequests":[{"number":7,"title":"Panels","owner":"openclaw","repo":"openclaw","url":"https://github.com/openclaw/openclaw/pull/7",
          "state":"open","checks":{"state":"failing","failed":2}}]}}}""",
      )
      runCurrent()
      val pull = updates.single().pullRequests.single()
      assertEquals("openclaw/openclaw", pull.repository)
      assertEquals(2, pull.checks?.failed)
      assertNull("Only https links may leave the app", updates.single().createUrl)
      watching.cancel()
      runCurrent()
      assertEquals(2, calls.size)
      assertTrue(calls.last().sessionKeys().isEmpty())
      assertTrue(calls.all { it.gateway == "gateway-a" })
    }

  @Test
  fun aRefusedGatewayReachesTheCaller() =
    runTest {
      val moved = ChatPanelGateway({ _, _, _, _, _ -> throw CancellationException("The conversation's gateway changed.") }, events)
      val failure = runCatching { moved.files(target, 7L) }.exceptionOrNull()
      assertTrue(failure is CancellationException)
    }
}
