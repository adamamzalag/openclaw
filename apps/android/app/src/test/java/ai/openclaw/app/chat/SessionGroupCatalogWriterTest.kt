package ai.openclaw.app.chat

import ai.openclaw.app.gateway.GatewaySession
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SessionGroupCatalogWriterTest {
  private val owner = FolderOwner("gateway-test", 0L, "main")
  private val calls = mutableListOf<Pair<String, String?>>()
  private var catalog = """{"groups":[{"name":"B"},{"name":"A"}],"sectionOrder":["category:A","ungrouped","catalog:unknown","future:id","category:B"]}"""
  private val local = mutableListOf("Private")

  private fun lease(
    methods: List<String>,
    scope: String = "operator.write",
    respond: suspend (String) -> String = { catalog },
  ) = GatewaySession.RequestLease(
    endpointStableId = "gateway-test",
    operatorScopes = listOf(scope),
    advertisedMethods = (methods + "list").mapTo(mutableSetOf()) { "sessions.groups.$it" },
  ) { method, params, _, enqueue ->
    enqueue { calls += method to params }
    if (method == "sessions.list") """{"sessions":[]}""" else respond(method.substringAfterLast('.'))
  }

  private suspend fun ChatController.edit(action: FolderEdit) = editFolder(owner, action, { local }, { error("local write") })

  @Test
  fun createRenameDeleteUseOneMutationThenReadBackWithoutMemberPatches() =
    runTest {
      val lease =
        lease(listOf("put", "create", "rename", "delete")) { method ->
          when (method) {
            "create" -> catalog = """{"groups":[{"name":"Work"}]}"""
            "rename" -> catalog = """{"groups":[{"name":"Focus"}]}"""
            "delete" -> catalog = """{"groups":[]}"""
          }
          catalog
        }
      val controller = createChatController(captureRequestLease = { lease })
      controller.edit(FolderEdit.Create("Work"))
      controller.edit(FolderEdit.Rename("Work", "Focus"))
      assertEquals(listOf("Focus"), controller.sessionGroupCatalog.value.names)
      controller.edit(FolderEdit.Delete("Focus"))
      assertTrue(
        controller.sessionGroupCatalog.value.names
          .isEmpty(),
      )
      assertEquals(listOf("sessions.groups.create", "sessions.groups.list", "sessions.groups.rename", "sessions.groups.list", "sessions.list", "sessions.groups.delete", "sessions.groups.list", "sessions.list"), calls.map { it.first })
      assertEquals("""{"name":"Work","to":"Focus"}""", calls[2].second)
      assertEquals("""{"name":"Focus"}""", calls[5].second)
    }

  @Test
  fun queuedReorderUsesFreshCatalogAndKeepsUnknownSectionsInPlace() =
    runTest {
      val started = CompletableDeferred<Unit>()
      val resume = CompletableDeferred<Unit>()
      var puts = 0
      val lease =
        lease(listOf("put")) { method ->
          if (method == "put") {
            if (++puts == 1) {
              started.complete(Unit)
              resume.await()
              catalog = """{"groups":[{"name":"B"},{"name":"A"},{"name":"New"}],"sectionOrder":["category:A","ungrouped","catalog:unknown","future:id","category:B","category:New"]}"""
            } else {
              catalog = catalog.replace("category:B", "category:temp").replace("category:A", "category:B").replace("category:temp", "category:A")
            }
          }
          catalog
        }
      val controller = createChatController(captureRequestLease = { lease })
      val create = async { controller.edit(FolderEdit.Create("New")) }
      started.await()
      val move = async { controller.edit(FolderEdit.Move("B", up = true)) }
      resume.complete(Unit)
      create.await()
      move.await()
      val payloads = calls.filter { it.first.endsWith(".put") }.map { Json.parseToJsonElement(it.second!!) }
      assertEquals(Json.parseToJsonElement("""{"names":["B","A","New"],"sectionOrder":["category:A","ungrouped","catalog:unknown","future:id","category:B"]}"""), payloads[0])
      assertEquals(Json.parseToJsonElement("""{"names":["B","A","New"],"sectionOrder":["category:B","ungrouped","catalog:unknown","future:id","category:A","category:New"]}"""), payloads[1])
      assertEquals(listOf("B", "A", "New"), controller.sessionGroupCatalog.value.orderedNames)
    }

  @Test
  fun readOnlyUnsupportedAndMalformedCatalogCannotOverwriteFolders() =
    runTest {
      for (lease in listOf(lease(listOf("put"), "operator.read"), lease(emptyList()), lease(listOf("put")) { """{"groups":[{}]}""" })) {
        val controller = createChatController(captureRequestLease = { lease })
        assertTrue(runCatching { controller.edit(FolderEdit.Create("No")) }.isFailure)
        assertTrue(runCatching { controller.edit(FolderEdit.Delete("No")) }.isFailure)
      }
      assertEquals(listOf("sessions.groups.list"), calls.map { it.first })
    }

  @Test
  fun rejectedRenameReadsBackActualStateWithoutRetryOrLocalFallback() =
    runTest {
      val lease =
        lease(listOf("rename", "put")) {
          if (it == "rename") error("denied")
          catalog
        }
      val controller = createChatController(captureRequestLease = { lease })
      assertEquals("denied", runCatching { controller.edit(FolderEdit.Rename("A", "Other")) }.exceptionOrNull()?.message)
      assertEquals(listOf("A", "B"), controller.sessionGroupCatalog.value.orderedNames)
      assertEquals(listOf("sessions.groups.rename", "sessions.groups.list", "sessions.list"), calls.map { it.first })
    }

  @Test
  fun gatewayGenerationChangeBetweenListAndPutBlocksEnqueue() =
    runTest {
      var generation = 1L
      val lease =
        lease(listOf("put")) {
          generation++
          catalog
        }
      val controller = createChatController(cacheScope = { ChatCacheScope("gateway-test", generation) }, captureRequestLease = { lease })
      assertTrue(runCatching { controller.edit(FolderEdit.Create("No")) }.isFailure)
      assertEquals(listOf("sessions.groups.list"), calls.map { it.first })
      assertTrue(
        controller.sessionGroupCatalog.value.names
          .isEmpty(),
      )
    }

  @Test
  fun legacyCreateIsLocalButMemberRenameNeverFansOut() =
    runTest {
      val legacy =
        GatewaySession.RequestLease(
          endpointStableId = "gateway-test",
          operatorScopes = listOf("operator.write"),
          advertisedMethods = setOf("sessions.list", "sessions.patch"),
        ) { method, params, _, enqueue ->
          enqueue { calls += method to params }
          """{"sessions":[{"key":"agent:main:one","category":"Work"}]}"""
        }
      val controller = createChatController(captureRequestLease = { legacy })

      suspend fun apply(edit: FolderEdit) =
        controller.editFolder(owner, edit, { local }) { next ->
          local.clear()
          local.addAll(next)
        }
      apply(FolderEdit.Create("Work"))
      assertTrue(calls.isEmpty())
      assertTrue(runCatching { apply(FolderEdit.Rename("Work", "New")) }.isFailure)
      assertEquals(listOf("Private", "Work"), local)
      assertEquals(listOf("sessions.list", "sessions.list"), calls.map { it.first })
    }

  /** Files sessions on a Gateway whose roster lists the one chat as [sessionId] says. */
  private fun filingLease(
    sessionId: () -> String,
    onPatch: () -> Unit = {},
  ) = GatewaySession.RequestLease(
    endpointStableId = "gateway-test",
    operatorScopes = listOf("operator.write"),
    advertisedMethods = setOf("sessions.list", "sessions.patch", "sessions.groups.list", "sessions.groups.create"),
  ) { method, params, _, enqueue ->
    enqueue { calls += method to params }
    if (method == "sessions.patch") onPatch()
    if (method == "sessions.list") """{"sessions":[{"key":"agent:main:one","sessionId":"${sessionId()}"}]}""" else catalog
  }

  @Test
  fun assignNamesTheSessionItWasOpenedForAndRefusesItsReplacement() =
    runTest {
      var sessionId = "one-1"
      val lease = filingLease({ sessionId })
      val controller = createChatController(captureRequestLease = { lease })
      sessionId = "one-2"
      controller.edit(FolderEdit.Assign("agent:main:one", "A", expectedSessionId = "one-1"))
      assertEquals(
        Json.parseToJsonElement("""{"key":"agent:main:one","agentId":"main","expectedSessionId":"one-1","category":"A"}"""),
        Json.parseToJsonElement(calls.single { it.first == "sessions.patch" }.second!!),
      )
      // That move's readback shows another session under the key, so the same target is now stale.
      assertEquals(
        "one-2",
        controller.sessions.value
          .single()
          .sessionId,
      )
      calls.clear()
      for (edit in listOf(
        FolderEdit.Assign("agent:main:one", "A", expectedSessionId = "one-1"),
        FolderEdit.Assign("agent:main:one", null, expectedSessionId = "one-1"),
        FolderEdit.Assign("agent:main:one", "New", create = true, expectedSessionId = "one-1"),
      )) {
        assertTrue(runCatching { controller.edit(edit) }.isFailure)
      }
      assertTrue("A stale move sends nothing and creates no folder", calls.isEmpty())
      controller.edit(FolderEdit.Assign("agent:main:one", "A", expectedSessionId = "one-2"))
      assertEquals(1, calls.count { it.first == "sessions.patch" })
    }

  @Test
  fun aStaleMoveOnlyTheGatewayKnowsAboutIsReportedAndNotRetried() =
    runTest {
      val lease = filingLease({ "one-2" }) { error("changed before patch") }
      val controller = createChatController(captureRequestLease = { lease })
      val failure = runCatching { controller.edit(FolderEdit.Assign("agent:main:one", "A", expectedSessionId = "one-1")) }.exceptionOrNull()
      assertEquals("changed before patch", failure?.message)
      assertEquals(1, calls.count { it.first == "sessions.patch" })
    }

  @Test
  fun readbackMismatchOrDisconnectCannotReportSuccessOrRetry() =
    runTest {
      var current = true
      val gateway =
        GatewaySession.RequestLease(
          endpointStableId = "gateway-test",
          operatorScopes = listOf("operator.write"),
          advertisedMethods = setOf("sessions.groups.create", "sessions.groups.list"),
          isCurrentImpl = { current },
        ) { method, params, _, enqueue ->
          enqueue { calls += method to params }
          if (params?.contains("Disconnect") == true) current = false
          catalog
        }
      val controller = createChatController(captureRequestLease = { gateway })
      for (name in listOf("Missing", "Disconnect")) {
        assertTrue(runCatching { controller.edit(FolderEdit.Create(name)) }.isFailure)
      }
      assertEquals(listOf("sessions.groups.create", "sessions.groups.list", "sessions.groups.create"), calls.map { it.first })
    }
}
