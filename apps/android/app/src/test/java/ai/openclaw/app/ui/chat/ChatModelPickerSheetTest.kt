package ai.openclaw.app.ui.chat

import ai.openclaw.app.GatewayModelSummary
import ai.openclaw.app.GatewayModelUnavailableReason
import ai.openclaw.app.providerQualifiedRef
import ai.openclaw.app.ui.design.ClawDesignTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "en-rUS-w390dp-h844dp-mdpi")
class ChatModelPickerSheetTest {
  @get:Rule val ui = createComposeRule()

  private val alpha = model("alpha", "openai")
  private val beta = model("beta", "openai")
  private val gamma = model("gamma", "anthropic")
  private val delta = model("delta", "openai")
  private val epsilon = model("epsilon", "anthropic")
  private val catalog = listOf(alpha, beta, gamma)

  private val models = mutableStateOf(catalog)
  private val favorites = mutableStateOf(setOf("anthropic/gamma", "openai/alpha", "openai/beta"))
  private val selected = mutableStateOf<String?>("openai/alpha")
  private val default = mutableStateOf<String?>(null)
  private val locked = mutableStateOf(false)
  private var admitted = true
  private val events = mutableListOf<String>()

  @Test
  fun quickPicksKeepPinnedOrderAndNeverRepeatAModel() {
    val picks = chatModelQuickPicks(catalog + alpha, listOf("anthropic/gamma", "openai/beta", "anthropic/gamma", "openai/alpha", "gone/model"), "openai/alpha")
    assertEquals(alpha, picks.current)
    assertEquals(listOf("anthropic/gamma", "openai/beta"), picks.favorites.map { it.providerQualifiedRef() })
  }

  @Test
  fun quickPicksWithoutAListedSelectionKeepEveryFavorite() {
    for (ref in listOf(null, "gone/model")) {
      val picks = chatModelQuickPicks(catalog, listOf("openai/beta"), ref)
      assertNull(picks.current)
      assertEquals(listOf(beta), picks.favorites)
    }
    assertEquals(ChatModelQuickPicks(null, emptyList()), chatModelQuickPicks(emptyList(), listOf("openai/beta"), "openai/alpha"))
  }

  @Test
  fun currentModelAndFavoritesShowWhileProvidersStayCollapsed() {
    models.value = catalog + delta + epsilon
    render()
    ui.onNodeWithText("Current").assertIsDisplayed()
    ui
      .onNodeWithText("Alpha")
      .assertIsDisplayed()
      .assertIsSelected()
      .assert(hasClickAction().not())
    ui.onNodeWithText("Favorites").assertIsDisplayed()
    val rows =
      listOf("Alpha", "Gamma", "Beta").map {
        ui
          .onNodeWithText(it)
          .fetchSemanticsNode()
          .boundsInRoot.top
      }
    assertEquals("Current comes first, then favorites as pinned", rows.sorted(), rows)
    for (provider in listOf("OpenAI", "Anthropic")) {
      val group = ui.onNode(hasText(provider) and SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Collapsed"))
      assertTrue("$provider sits below the favorites", group.fetchSemanticsNode().boundsInRoot.top > rows.last())
    }
    for (label in listOf("Delta", "Epsilon")) ui.onNodeWithText(label).assertDoesNotExist()
    ui.onNodeWithText("Beta").performClick()
    assertEquals(listOf("select openai/beta"), events)
    ui.onNodeWithText("Default model").performClick()
    assertEquals("select null", events.last())
  }

  @Test
  fun anExpandedProviderListsOnlyModelsNotAlreadyAbove() {
    models.value = catalog + delta
    default.value = "openai/beta"
    render()
    provider("Anthropic").assertDoesNotExist()
    provider("OpenAI").assert(hasText("1")).performClick()
    ui.onNodeWithText("Delta").assertIsDisplayed()
    for (label in listOf("Alpha", "Beta", "Gamma", "Delta")) ui.onAllNodesWithText(label).assertCountEquals(1)

    ui.runOnIdle { favorites.value = setOf("openai/delta") }
    provider("Anthropic").assert(hasText("1")).performClick()
    provider("OpenAI").assert(hasText("1"))
    for (label in listOf("Alpha", "Beta", "Gamma", "Delta")) ui.onAllNodesWithText(label).assertCountEquals(1)

    ui.onNodeWithContentDescription("Search models").performTextReplacement("openai")
    provider("OpenAI").assert(hasText("3"))
    for (label in listOf("Alpha", "Beta", "Delta")) ui.onAllNodesWithText(label).assertCountEquals(1)
  }

  @Test
  fun theCurrentDefaultCanStillBePinnedByName() {
    default.value = "openai/alpha"
    render()
    ui.onNodeWithText("Alpha").assertIsSelected().performClick()
    assertEquals("Its row pins the model; only Default model clears the override", listOf("select openai/alpha"), events)
    admitted = false
    ui.onNodeWithText("Alpha").performClick()
    assertEquals(1, events.size)
  }

  private fun provider(name: String) = ui.onNode(hasText(name) and SemanticsMatcher.keyIsDefined(SemanticsProperties.StateDescription))

  @Test
  fun aRetiredSheetIgnoresFavoriteTaps() {
    render()
    admitted = false
    ui.onNodeWithText("Beta").performClick()
    ui.onAllNodesWithContentDescription("Unpin model")[0].performClick()
    assertTrue("$events", events.isEmpty())
  }

  @Test
  fun searchReplacesTheQuickPicksWithOneRowPerMatch() {
    render()
    ui.onNodeWithContentDescription("Search models").performTextReplacement("alpha")
    ui.onNodeWithText("Current").assertDoesNotExist()
    ui.onNodeWithText("Favorites").assertDoesNotExist()
    ui.onNodeWithText("Alpha").assertIsDisplayed().assertIsSelected()
    ui.onAllNodesWithContentDescription("Unpin model").assertCountEquals(1)
    ui.onNodeWithContentDescription("Search models").performTextReplacement("")
    ui.onNodeWithText("Current").assertIsDisplayed()
  }

  @Test
  fun aLockedSessionOffersNothingToChoose() {
    locked.value = true
    render()
    ui.onNodeWithText("Selected label").assertIsDisplayed()
    ui.onNodeWithText("Model selection is locked for this session.").assertIsDisplayed()
    for (label in listOf("Current", "Favorites", "Gamma", "Default model")) ui.onNodeWithText(label).assertDoesNotExist()
  }

  @Test
  fun unavailableFavoritesKeepTheirSignInOrDisabledState() {
    models.value =
      listOf(
        alpha,
        beta.copy(available = false, unavailableReason = GatewayModelUnavailableReason.Cooldown),
        gamma.copy(available = false, unavailableReason = GatewayModelUnavailableReason.MissingAuth),
      )
    render()
    ui.onNodeWithText("Beta").assertIsNotEnabled()
    ui.onNodeWithText("Gamma").assertIsEnabled().performClick()
    assertEquals(listOf("sign in anthropic/gamma"), events)
    ui.runOnIdle { selected.value = "anthropic/gamma" }
    ui.onNodeWithText("Gamma").assertIsSelected().performClick()
    assertEquals("A current model that lost its sign-in still offers it", 2, events.count { it == "sign in anthropic/gamma" })
  }

  @Test
  fun aSelectionTheCatalogNoLongerListsIsStillNamed() {
    render()
    ui.runOnIdle { models.value = emptyList() }
    ui.onNodeWithText("Current").assertIsDisplayed()
    ui.onNodeWithText("Selected label").assertIsDisplayed()
    ui.onNodeWithText("Favorites").assertDoesNotExist()
    ui.runOnIdle { selected.value = null }
    ui.onNodeWithText("Current").assertDoesNotExist()
  }

  @Test
  fun quickFiltersComposeWithRawAndCanonicalSearchAndKeepOneRowPerRef() {
    val named = delta.copy(provider = "openai-codex")
    models.value = catalog + named + named
    render()
    for (label in listOf("All", "Starred", "OpenAI Codex")) {
      ui
        .onNode(hasText(label) and hasClickAction() and SemanticsMatcher.keyIsDefined(SemanticsProperties.Selected))
        .assertHeightIsAtLeast(48.dp)
        .assertWidthIsAtLeast(48.dp)
    }
    ui.onNode(hasText("OpenAI Codex") and hasClickAction() and SemanticsMatcher.keyIsDefined(SemanticsProperties.Selected)).performClick()
    ui.onNodeWithText("Alpha").assertDoesNotExist()
    ui.onAllNodesWithText("Delta").assertCountEquals(1)
    val search = ui.onNode(hasContentDescription("Search models"))
    for (query in listOf("OpenAI Codex", "openai-codex/delta")) {
      search.performTextReplacement(query)
      ui.onAllNodesWithText("Delta").assertCountEquals(1)
    }
    ui.onNodeWithText("Starred").performClick().assertIsSelected()
    ui.onNodeWithText("No matching models").assertIsDisplayed()
    search.performTextReplacement("")
    ui.onNodeWithText("All").performClick()
    ui.onNodeWithText("Starred").performClick()
    ui.onAllNodesWithText("Alpha").assertCountEquals(1)
    ui.onNodeWithText("Delta").assertDoesNotExist()
  }

  @Test
  fun unavailableAndRestrictedRowsExplainDifferentActions() {
    models.value =
      listOf(
        alpha.copy(manualSelectionAllowed = false),
        beta.copy(available = false, unavailableReason = GatewayModelUnavailableReason.Cooldown),
        gamma.copy(available = false, unavailableReason = GatewayModelUnavailableReason.AuthFailed),
      )
    render()
    ui.onNodeWithText("Manual selection is disabled", substring = true).assertIsNotEnabled()
    ui.onNodeWithText("Temporarily unavailable", substring = true).assertIsNotEnabled()
    ui.onNodeWithText("Tap to set up", substring = true).assertIsEnabled().performClick()
    assertEquals(listOf("sign in anthropic/gamma"), events)
  }

  private fun render() {
    ui.setContent {
      ClawDesignTheme {
        ChatModelPickerContent(
          models = models.value,
          favorites = favorites.value,
          selectedModelLabel = "Selected label",
          selectedModelRef = selected.value,
          defaultModelRef = default.value,
          modelSelectionLocked = locked.value,
          admit = { admitted },
          onSelect = { events += "select $it" },
          onOpenProviders = { events += "sign in $it" },
          onToggleFavorite = { events += "pin $it" },
        )
      }
    }
  }

  private fun model(
    id: String,
    provider: String,
  ) = GatewayModelSummary(
    id = id,
    name = id.replaceFirstChar(Char::uppercase),
    provider = provider,
    available = true,
    supportsVision = false,
    supportsAudio = false,
    supportsVideo = false,
    supportsDocuments = false,
    supportsReasoning = false,
    contextTokens = null,
  )
}
