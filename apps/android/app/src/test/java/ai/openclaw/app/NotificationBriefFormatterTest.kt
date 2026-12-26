package ai.openclaw.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NotificationBriefFormatterTest {
  private val longResult =
    "The release build finished and every unit test passed on the first run. " +
      "I also refreshed the changelog, tidied the screenshots, and checked the store listing against the last version. " +
      "Nothing else in the project changed."

  @Test
  fun markdownBecomesPlainText() {
    assertEquals(
      "Fixed the login bug in LoginScreen.kt. Added a test. See the notes.",
      brief(
        """
        ## Summary

        **Fixed** the _login_ bug in `LoginScreen.kt`.

        - Added a test
        1. See the [notes](https://example.com/notes).
        """.trimIndent(),
      ),
    )
  }

  @Test
  fun identifiersAndMathKeepTheirSymbols() {
    assertEquals("Set max_retry_count to 2 * 3 when a < b.", brief("Set max_retry_count to 2 * 3 when a < b."))
  }

  @Test
  fun codeIsDroppedBesideProseAndNamedWhenAlone() {
    val fence = "```kotlin\nval secret = 1\n```"
    assertEquals("Use this helper.", brief("Use this helper.\n\n$fence"))
    assertEquals("[code]", brief(fence))
  }

  @Test
  fun rawUrlsAndDeepPathsAreShortened() {
    assertEquals(
      "Opened github.com. Edited Policy.kt and src/main.kt.",
      brief("Opened https://user:token@www.github.com/openclaw/openclaw/pull/12?tab=files. Edited /Users/adam/Projects/app/Policy.kt and src/main.kt."),
    )
  }

  @Test
  fun shortRepliesKeepTheirOrder() {
    assertEquals("The build is ready. Should I ship it?", brief("Sure!\n\nThe build is ready. Should I ship it?"))
  }

  @Test
  fun longRepliesLeadWithTheQuestionForTheReader() {
    val brief = brief("Great question!\n\n$longResult\n\nShould I publish it now?")
    assertTrue(brief, brief.startsWith("Should I publish it now? The release build finished"))
    assertTrue(brief, brief.length <= 200)
  }

  @Test
  fun answeredQuotedAndClosingQuestionsDoNotLead() {
    val opening = "The release build finished"
    listOf(
      "$longResult\n\nWhy did it fail before? Because the token had expired.",
      "> Should I deploy?\n\n$longResult",
      "$longResult\n\nAnything else?",
    ).forEach { reply -> assertTrue(brief(reply), brief(reply).startsWith(opening)) }
  }

  @Test
  fun longRepliesLeadWithApprovalsThenProblems() {
    assertTrue(brief("$longResult\n\nThe deploy is waiting for your approval. It takes a minute.").startsWith("The deploy is waiting for your approval."))
    assertTrue(brief("$longResult\n\nThe upload failed with a timeout. Logs are attached.").startsWith("The upload failed with a timeout."))
    assertTrue(brief("$longResult\n\nThe failing upload is fixed. Logs are attached.").startsWith("The release build finished"))
  }

  @Test
  fun longTextEndsOnAWordWithinTheLimit() {
    val brief = brief("word ".repeat(100))
    assertTrue(brief, brief.endsWith("word…") && brief.length <= 200)
    val emoji = brief("😀".repeat(300))
    assertTrue(emoji.length <= 200)
    assertFalse(emoji.dropLast(1).last().isHighSurrogate())
  }

  @Test
  fun contentNeverBecomesBlank() {
    listOf("---", "OK", "![](https://example.com/a.png)", "<br>", "# Done", "> Quoted", "| A | B |\n|---|---|\n| 1 | 2 |", "**Done**", "Here you go:", "👍").forEach { reply ->
      assertTrue(reply, brief(reply).isNotBlank())
    }
    assertEquals("A, B. 1, 2", brief("| A | B |\n|---|---|\n| 1 | 2 |"))
    assertEquals("", brief(" \n "))
  }

  @Test
  fun hiddenLinksNeverReachThePreview() {
    val url = "https://cdn.example.com/a.png?sig=secret"
    listOf("![]($url)", "![]($url)\n\n![]($url)", "[![]($url)]($url)", "<img src=\"$url\">").forEach { assertEquals(it, "Image", brief(it)) }
    listOf("[]($url)", "[ref]: $url").forEach { assertEquals(it, "Attachment", brief(it)) }
    assertEquals("Sales chart", brief("![Sales chart]($url)"))
    assertEquals("Here is the chart.", brief("Here is the chart.\n\n![]($url)"))
  }

  @Test
  fun boldRequestsAndProblemsStayBesideProse() {
    assertEquals("Approval needed. The build is ready.", brief("**Approval needed**\n\nThe build is ready."))
    assertEquals("The build is ready. Deploy failed", brief("The build is ready.\n\n**Deploy failed**"))
    assertTrue(brief("$longResult\n\n**The deploy needs your approval.**").startsWith("The deploy needs your approval. The release build finished"))
    listOf("**Summary**", "**What failed**", "**Failed checks:**").forEach { label ->
      assertEquals(label, "The build is ready.", brief("$label\n\nThe build is ready."))
    }
  }

  @Test
  fun serverSummaryLeadsUnlessItOnlyRepeatsTheOpening() {
    assertEquals("Release ready; approve the rollout.", NotificationBriefFormatter.format(longResult, " **Release ready**; approve the rollout. "))
    val ask = "$longResult\n\nShould I publish it now?"
    assertTrue(NotificationBriefFormatter.format(ask, longResult.take(120)).startsWith("Should I publish it now?"))
    assertEquals(brief(ask), NotificationBriefFormatter.format(ask, "  "))
  }

  @Test
  fun activityRecapIsBoundedPlainText() {
    assertEquals("Report ready", NotificationBriefFormatter.activityBrief("**Report**\u0000\t\u202Eready"))
    assertEquals(null, NotificationBriefFormatter.activityBrief(" \r\n\u200F\u0000 "))
    assertEquals(null, NotificationBriefFormatter.activityBrief("x".repeat(901)))
    val brief = requireNotNull(NotificationBriefFormatter.activityBrief("x".repeat(198) + "😀" + "x".repeat(70)))
    assertTrue(brief.length <= 200)
    assertTrue(brief.endsWith("…"))
    assertFalse(brief.any { it.isSurrogate() })
  }

  private fun brief(text: String) = NotificationBriefFormatter.format(text)
}
