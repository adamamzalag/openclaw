package ai.openclaw.app.ui.ops

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GatewayUpdatesTest {
  private val available = """{"effectiveChannel":"beta","updateAvailable":{"currentVersion":"1.0","latestVersion":"2.0","channel":"beta"}}"""
  private val accepted = """{"ok":true,"runId":"00000000-0000-0000-0000-000000000000","result":{"status":"skipped"}}"""
  private val updates = GatewayUpdates()
  private val sent = mutableListOf<Pair<String, String?>>()
  private var status = available
  private var admission: String? = accepted
  private val sha = "a".repeat(40)

  private fun connect(
    version: String = "1.0",
    revision: Long = 1,
  ) {
    updates.bind(
      "gateway",
      opsConnection(version = version, revision = revision) { method, params ->
        sent += method to params
        if (method == "update.run") admission ?: throw java.util.concurrent.TimeoutException() else status
      },
    )
  }

  @Test
  fun onlyExplicitConfirmationCanSubmitAndOnlyOnce() =
    runTest {
      connect()
      updates.refresh()
      updates.confirm()
      updates.review()
      assertEquals("2.0", updates.confirmation?.target)
      updates.dismiss()
      updates.confirm()
      assertEquals(listOf("update.status" to "{}"), sent)
      updates.review()
      updates.confirm()
      updates.confirm()
      assertEquals(listOf("update.status" to "{}", "update.status" to """{"refreshCheckout":true}""", "update.run" to "{}"), sent)
      assertTrue(updates.running)
      assertFalse(updates.canUpdate)
      status = """{"updateAvailable":null,"activeRun":{"phase":"restarting"}}"""
      updates.refresh()
      assertTrue(updates.message.orEmpty().contains("Restarting"))
      updates.bind("gateway", null)
      assertFalse(updates.canUpdate)
      assertNull(updates.offer)
      status = """{"updateAvailable":null}"""
      connect(version = "2.0", revision = 2)
      updates.refresh()
      assertTrue(updates.message.orEmpty().contains("Verified"))
      assertNull(updates.attempt)
    }

  @Test
  fun availabilityWithoutAdminOrAdvertisedMethodsDoesNotProbePrivilegedRpcs() =
    runTest {
      val clients =
        listOf(
          opsConnection(scopes = listOf("operator.read")) { _, _ -> error("unexpected") },
          opsConnection(scopes = listOf("operator.write")) { _, _ -> error("unexpected") },
          opsConnection(roleAllowsAdmin = false) { _, _ -> error("unexpected") },
          opsConnection(methods = emptySet()) { _, _ -> error("unexpected") },
        )
      for (client in clients) {
        updates.bind("gateway", client)
        updates.refresh(manual = true)
        assertEquals("beta", updates.offer?.channel)
        assertEquals("2.0", updates.offer?.target)
        updates.review()
        assertNull(updates.confirmation)
        assertFalse(updates.canUpdate)
        assertFalse(updates.message.orEmpty().contains("stale"))
      }
    }

  @Test
  fun changedTargetOrRetiredSocketCannotUseAnOldConfirmation() =
    runTest {
      connect()
      updates.refresh()
      updates.review()
      status = available.replace("2.0", "3.0")
      updates.confirm()
      assertEquals("3.0", updates.offer?.target)
      var current = true
      updates.bind(
        "gateway",
        opsConnection(selected = { current }) { method, params ->
          sent += method to params
          available
        },
      )
      updates.refresh()
      updates.review()
      current = false
      updates.confirm()
      assertFalse(updates.canUpdate)
      assertTrue(sent.none { it.first == "update.run" })
    }

  @Test
  fun refusalAndTerminalFailureNeverLookLikeSuccess() =
    runTest {
      connect()
      updates.refresh()
      admission = """{"ok":false,"runId":null,"message":"Host managed"}"""
      updates.review()
      updates.confirm()
      assertEquals("Host managed", updates.message)
      assertFalse(updates.running)
      admission = accepted
      updates.refresh()
      updates.review()
      updates.confirm()
      status = """{"updateAvailable":null,"lastRun":{"runId":"00000000-0000-0000-0000-000000000000","status":"rolled-back","reason":"validation failed"}}"""
      updates.refresh()
      assertTrue(updates.message.orEmpty().contains("validation failed"))
      assertNull(updates.attempt)
      assertFalse(updates.running)
    }

  @Test
  fun gitUpdateWithUnchangedVersionRequiresNewCommitReadBackEvenAfterClosingTheScreen() =
    runTest {
      val watch = UpdateWatch()
      val screen = GatewayUpdates(watch)
      val git = """{"updateAvailable":{"currentVersion":"1.0","latestVersion":"1.0","upstreamRef":"origin/main","upstreamSha":"$sha","channel":"dev"}}"""
      val client = opsConnection { method, _ -> if (method == "update.status") git else accepted }
      screen.bind("gateway", client)
      screen.refresh()
      screen.review()
      assertEquals("origin/main", screen.confirmation?.branch)
      val targetLabel = screen.confirmation?.targetLabel.orEmpty()
      assertTrue(targetLabel.contains(sha.take(12)))
      screen.confirm()
      val reopened = GatewayUpdates(watch)
      reopened.bind(
        "gateway",
        opsConnection(revision = 2) { method, params ->
          assertEquals("update.status", method)
          assertEquals("""{"refreshCheckout":true}""", params)
          """{"updateAvailable":null,"schedule":{"install":{"kind":"git","git":{"currentSha":"$sha"}}}}"""
        },
      )
      reopened.refresh()
      assertTrue(reopened.message.orEmpty().contains("Verified"))
      assertNull(watch.pending.value)
    }

  private suspend fun submitGitUpdate(): UpdateAttempt {
    connect()
    status = """{"updateAvailable":{"latestVersion":"1.0","upstreamSha":"$sha"}}"""
    updates.refresh()
    updates.review()
    updates.confirm()
    return requireNotNull(updates.attempt)
  }

  private fun reconnectWithoutCheckout() {
    sent.clear()
    updates.bind(
      "gateway",
      opsConnection(revision = 2) { method, params ->
        sent += method to params
        assertEquals("update.status", method)
        if (params == """{"refreshCheckout":true}""") error("UNAVAILABLE")
        assertEquals("{}", params)
        status
      },
    )
  }

  @Test
  fun gitRollbackTakesPrecedenceOverMissingCheckoutAfterReconnect() =
    runTest {
      val pending = submitGitUpdate()
      connect(revision = 2)
      status = """{"updateAvailable":null}"""
      updates.refresh()
      assertTrue(updates.retryVerification)
      status = """{"updateAvailable":null,"lastRun":{"runId":"${pending.runId}","status":"rolled-back","reason":"validation failed"}}"""
      updates.refresh()
      assertTrue(updates.message.orEmpty().contains("validation failed"))
      assertNull(updates.attempt)
      assertFalse(updates.retryVerification)
    }

  @Test
  fun rejectedCheckoutFallsBackToRunHistoryAndOnlySettlesMatchingFailure() =
    runTest {
      val pending = submitGitUpdate()
      reconnectWithoutCheckout()
      status = """{"updateAvailable":null,"lastRun":{"runId":"other","status":"failed"}}"""
      updates.refresh()
      assertEquals(listOf("update.status" to """{"refreshCheckout":true}""", "update.status" to "{}"), sent)
      assertEquals(pending, updates.attempt)
      assertTrue(updates.retryVerification)
      assertTrue(updates.message.orEmpty().contains("Still verifying"))
      assertFalse(updates.canUpdate)
      status = """{"updateAvailable":null,"lastRun":{"runId":"${pending.runId}","status":"failed","reason":"install failed"}}"""
      updates.refresh()
      assertTrue(updates.message.orEmpty().contains("install failed"))
      assertNull(updates.attempt)
      assertFalse(updates.retryVerification)
    }

  @Test
  fun gitVerificationSurvivesMissingCheckoutAndTransientFailureUntilRetryMatches() =
    runTest {
      val pending = submitGitUpdate()
      var checks = 0
      updates.bind(
        "gateway",
        opsConnection(revision = 2) { method, params ->
          assertEquals("update.status", method)
          checks++
          assertEquals(if (checks == 3) "{}" else """{"refreshCheckout":true}""", params)
          when (checks) {
            1 -> """{"updateAvailable":null}"""
            2, 3 -> error("Temporary connection failure")
            else -> """{"updateAvailable":null,"schedule":{"install":{"git":{"currentSha":"$sha"}}}}"""
          }
        },
      )
      repeat(2) {
        updates.refresh()
        assertEquals(pending, updates.attempt)
        assertTrue(updates.retryVerification)
        assertTrue(updates.message.orEmpty().contains("Still verifying"))
        assertFalse(updates.loading)
        assertFalse(updates.canUpdate)
      }
      updates.refresh()
      assertNull(updates.attempt)
      assertFalse(updates.retryVerification)
      assertTrue(updates.message.orEmpty().contains("Verified"))
    }

  @Test
  fun gitVerificationEndsOnDefiniteMismatchEvenWhenVersionMatches() =
    runTest {
      submitGitUpdate()
      connect(revision = 2)
      status = """{"updateAvailable":null,"schedule":{"install":{"git":{"currentSha":"${"b".repeat(40)}"}}}}"""
      updates.refresh()
      assertNull(updates.attempt)
      assertFalse(updates.retryVerification)
      assertTrue(updates.message.orEmpty().contains("Could not verify"))
    }

  @Test
  fun plainStatusCanVerifyGitCommitOrResolveMismatchEvenWhenVersionMatches() =
    runTest {
      for (matches in listOf(true, false)) {
        submitGitUpdate()
        reconnectWithoutCheckout()
        val installed = if (matches) sha else "b".repeat(40)
        status = """{"updateAvailable":null,"schedule":{"install":{"git":{"currentSha":"$installed"}}}}"""
        updates.refresh()
        assertNull(updates.attempt)
        assertFalse(updates.retryVerification)
        assertTrue(updates.message.orEmpty().contains(if (matches) "Verified" else "Could not verify"))
      }
    }

  @Test
  fun timedOutGitUpdateWithoutDisconnectCanBeReviewedAgainAfterIdleStatus() =
    runTest {
      admission = null
      val pending = submitGitUpdate()
      assertNull(pending.runId)
      assertTrue(updates.message.orEmpty().contains("interrupted"))
      updates.refresh()
      assertNull(updates.attempt)
      assertFalse(updates.retryVerification)
      assertTrue(updates.message.orEmpty().contains("No matching update is running"))
      updates.review()
      assertEquals(sha, updates.confirmation?.sha)
      assertEquals(1, sent.count { it.first == "update.run" })
    }

  @Test
  fun matchingGitSuccessStillWaitsForReconnect() =
    runTest {
      val pending = submitGitUpdate()
      status = """{"updateAvailable":null,"lastRun":{"runId":"${pending.runId}","status":"succeeded"}}"""
      updates.refresh()
      assertEquals(pending, updates.attempt)
      assertTrue(updates.message.orEmpty().contains("Waiting for restart"))
    }

  @Test
  fun scheduledOrHostManagedUpdatesAndFailedPreflightCannotBeSubmitted() =
    runTest {
      connect()
      for (schedule in listOf("""{"campaign":{"state":"applying"}}""", """{"install":{"kind":"host"}}""", """{"install":{"kind":"immutable"}}""")) {
        status = available.dropLast(1) + ""","schedule":$schedule}"""
        updates.refresh()
        assertFalse(updates.canUpdate)
      }
      status = available
      updates.refresh()
      updates.review()
      status = "{}"
      updates.confirm()
      assertFalse(updates.canUpdate)
      assertTrue(sent.none { it.first == "update.run" })
    }

  @Test
  fun reconnectOnWrongVersionIsNotSuccessAndGatewaySwitchDropsPendingVerification() =
    runTest {
      connect()
      updates.refresh()
      updates.review()
      updates.confirm()
      connect(revision = 2)
      updates.refresh()
      assertTrue(updates.message.orEmpty().contains("Could not verify"))
      updates.review()
      updates.confirm()
      assertTrue(updates.attempt != null)
      updates.bind("other", null)
      assertNull(updates.attempt)
      assertNull(updates.offer)
      assertNull(updates.message)
    }
}
