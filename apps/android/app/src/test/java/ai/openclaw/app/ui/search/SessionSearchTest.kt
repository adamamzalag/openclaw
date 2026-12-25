package ai.openclaw.app.ui.search

import ai.openclaw.app.AppearanceThemeFamily
import ai.openclaw.app.ui.design.clawColorsForTheme
import ai.openclaw.app.ui.design.contrastRatio
import ai.openclaw.app.ui.design.fill
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.text.font.FontWeight
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionSearchTest {
  private val payload = """{"results":[{"sessionKey":"s","sessionId":"one","messageId":"m","role":"user","timestamp":13,"snippet":"a match","score":1}],"sessions":[{"key":"s","sessionId":"one","agentId":"a","label":"Project","archived":true,"updatedAt":42}]}"""

  @Test
  fun projectedHitsUseOwnerAndArchiveMetadataFromSessions() =
    runBlocking {
      val calls = mutableListOf<String>()

      suspend fun search(
        term: String,
        supported: Boolean,
      ) = searchGatewaySessions(term, supported, { true }) { method, params ->
        calls += method
        val fields = Json.parseToJsonElement(params).jsonObject
        assertEquals("ab", fields.getValue("query").jsonPrimitive.content)
        assertEquals(
          Json.parseToJsonElement("""{"archived":"all","configuredAgentsOnly":true,"excludeSubagents":true,"excludeCron":true,"excludeSystem":true,"excludeDock":true}"""),
          fields.getValue("scope"),
        )
        payload
      }
      assertTrue(search(" a ", true).hits.isEmpty())
      assertTrue(search("abc", false).unavailable)
      val hit = search("  ab ", true).hits.single()
      assertEquals(listOf("sessions.search"), calls)
      assertEquals("a match", hit.snippet)
      assertEquals("a", hit.session.ownerAgentId)
      assertEquals("Project", hit.session.displayName)
      assertEquals(true, hit.session.archived)
      assertEquals(42L, hit.session.updatedAtMs)
    }

  @Test
  fun expiredLeasesDropHitsAndFailuresDifferFromEmptyResults() =
    runBlocking {
      assertEquals(SessionSearchResult(), searchGatewaySessions("ab", true, { true }) { _, _ -> """{"results":[]}""" })
      var current = true
      assertTrue(
        searchGatewaySessions("ab", true, { current }) { _, _ ->
          current = false
          payload
        }.hits.isEmpty(),
      )
      assertTrue(searchGatewaySessions("ab", true, { false }) { _, _ -> throw AssertionError() }.hits.isEmpty())
      assertTrue(searchGatewaySessions("ab", true, { true }) { _, _ -> error("unavailable") }.unavailable)
      assertTrue(searchGatewaySessions("ab", true, { true }) { _, _ -> "broken" }.unavailable)
    }

  @Test
  fun alternateEnvelopesIgnoreMalformedHits() {
    for ((list, field) in listOf("matches" to "preview", "sessions" to "text", "messages" to "snippet")) {
      val hit = parseSessionSearch("""{"$list":[null,{},{"key":"k","ownerAgentId":"agent","title":"Label","$field":"match"}]}""").single()
      assertEquals("k", hit.session.key)
      assertEquals("agent", hit.session.ownerAgentId)
      assertEquals("Label", hit.session.displayName)
      assertEquals("match", hit.snippet)
    }
  }

  @Test
  fun neutralCaseInsensitiveMatchesStayReadableAcrossAllPalettes() {
    assertEquals(22, AppearanceThemeFamily.entries.size * 2)
    for (family in AppearanceThemeFamily.entries) {
      for (dark in listOf(true, false)) {
        val colors = clawColorsForTheme(dark, family, null)
        val terms = highlighted("Alpha beta ALPHA", "pha  ALP\tbEta", colors).spanStyles
        assertEquals(listOf(0 to 5, 6 to 10, 11 to 16), terms.map { it.start to it.end })
        val spans = highlighted("Test a TEST", "test", colors).spanStyles
        assertEquals(listOf(0, 7), spans.map { it.start })
        for (span in spans) {
          assertEquals(FontWeight.SemiBold, span.item.fontWeight)
          assertEquals(colors.fill, span.item.background)
          assertTrue(contrastRatio(span.item.color, span.item.background.compositeOver(colors.canvas)) >= 4.5f)
        }
        assertTrue(highlighted("Test", "", colors).spanStyles.isEmpty())
      }
    }
  }
}
