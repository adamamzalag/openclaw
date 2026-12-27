package ai.openclaw.app.ui.chat

import ai.openclaw.app.GatewayModelSummary
import ai.openclaw.app.GatewayModelUnavailableReason
import ai.openclaw.app.chat.ChatComposerOwner
import ai.openclaw.app.parseGatewayModels
import ai.openclaw.app.providerDisplayName
import ai.openclaw.app.providerQualifiedRef
import ai.openclaw.app.selectedChatModelSendBlockingReason
import ai.openclaw.app.selectedChatModelUnavailableReason
import ai.openclaw.app.ui.design.providerBrandTintArgb
import ai.openclaw.app.ui.design.providerFallbackLabel
import ai.openclaw.app.ui.design.providerIconSlug
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatModelPickerTest {
  @Test
  fun modelLabelsPreferCatalogNamesAndHumanizeRawVersionedReferencesOnlyForDisplay() {
    val item = model(id = "atlas-pro-5-6", provider = "synthetic")
    val ref = item.providerQualifiedRef()
    assertEquals("Atlas Pro 5.6", chatModelDisplayName(ref, null))
    assertEquals("Atlas Pro 5.6", chatModelDisplayName(ref, item.id))
    assertEquals("Atlas Pro 5.6", chatModelDisplayName(ref, ref))
    assertEquals("Branded XL", chatModelDisplayName(ref, " Branded XL "))
    assertEquals("synthetic/atlas-pro-5-6", ChatModelSearch(listOf(item)).search(ref).single().providerQualifiedRef())
  }

  @Test
  fun modelLabelsDistinguishMinorVersionsFromParameterCounts() {
    assertEquals("Gemma 3 27b It", chatModelDisplayName("gemma-3-27b-it", null))
    assertEquals("Llama 3 70b Instruct", chatModelDisplayName("llama-3-70b-instruct", null))
    assertEquals("Claude Opus 5.6", chatModelDisplayName("claude-opus-5-6", null))
    assertEquals("GPT 6.3", chatModelDisplayName("gpt-6-3", null))
  }

  @Test
  fun brandCasingIsDisplayOnly() {
    mapOf(
      "acp" to "ACP",
      "acp-antigravity" to "ACP Antigravity",
      "Acp Runtime" to "ACP Runtime",
      "deepseek" to "DeepSeek",
      "xai" to "xAI",
      "openclaw" to "OpenClaw",
      "anthropic" to "Anthropic",
      "openai" to "OpenAI",
      "github-copilot" to "GitHub Copilot",
      "google" to "Google",
      "zai" to "Z.AI",
      "minimax" to "MiniMax",
      "ollama" to "Ollama",
      "ollama-local" to "Ollama Local",
      "custom-ai" to "Custom AI",
    ).forEach { (key, label) -> assertEquals(key, label, providerDisplayName(key)) }
    val item = model(id = "deepseek-r1", provider = "acp-antigravity")
    assertEquals("DeepSeek R1", chatModelDisplayName(item.id, null))
    assertEquals("Vendor R1", chatModelDisplayName(item.id, "Vendor R1"))
    assertEquals("acp-antigravity/deepseek-r1", ChatModelSearch(listOf(item)).search("acp-antigravity").single().providerQualifiedRef())
  }

  @Test
  fun modelChipKeepsTheLastNameWhileLoadingAndNamesNoModelOnlyOnceThatIsKnown() {
    val labels = ChatModelLabels()
    val first = ChatComposerOwner("gateway", "main", "agent:main:first")
    val second = first.copy(sessionKey = "agent:main:second")

    fun label(
      owner: ChatComposerOwner,
      ref: String?,
      name: String? = null,
      settled: Boolean = false,
    ) = labels.resolve(owner, ref, name, settled, unknown = "Model")
    assertEquals("A chat never seen before says nothing rather than something wrong", "", label(first, null))
    assertEquals("Branded XL", label(first, "synthetic/atlas-pro", "Branded XL", settled = true))
    assertEquals("The catalog is empty again after a switch", "Branded XL", label(first, "synthetic/atlas-pro"))
    assertEquals("Branded XL", label(first, null))
    assertEquals("Another chat on the same model already has its name", "Branded XL", label(second, "synthetic/atlas-pro"))
    assertEquals("The same reference on another Gateway is another model", "Atlas Pro", label(first.copy(gatewayStableId = "other"), "synthetic/atlas-pro"))
    assertEquals("Model", label(first, null, settled = true))
    assertEquals("A settled answer replaces the remembered name", "", label(first, null))
  }

  @Test
  fun modelChipNeverBorrowsAnotherAgentsAliasForTheSameModel() {
    val labels = ChatModelLabels()
    val ref = "synthetic/atlas-pro"
    val main = ChatComposerOwner("gateway", "main", "agent:main:chat")
    val research = ChatComposerOwner("gateway", "research", "agent:research:chat")

    fun label(
      owner: ChatComposerOwner,
      name: String? = null,
    ) = labels.resolve(owner, ref, name, settled = false, unknown = "Model")
    assertEquals("Main alias", label(main, "Main alias"))
    assertEquals("Another agent's catalog has not arrived", "Atlas Pro", label(research))
    assertEquals("Research alias", label(research, "Research alias"))
    assertEquals("Each agent keeps its own alias", "Main alias", label(main))
    assertEquals("Research alias", label(research))
  }

  @Test
  fun searchRanksExactNamesThenLiteralTermsThenTyposDeterministically() {
    val catalog =
      listOf(
        model(id = "atlas-plus", provider = "synthetic").copy(name = "Atlas Chat Plus"),
        model(id = "atals", provider = "synthetic").copy(name = "Atals Chat"),
        model(id = "atlas", provider = "synthetic").copy(name = "Atlas Chat"),
        model(id = "atlas", provider = "other").copy(name = "Atlas Chat"),
      )
    val cases =
      mapOf(
        "Atlas Chat" to listOf("other/atlas", "synthetic/atlas", "synthetic/atlas-plus", "synthetic/atals"),
        "synthetic/atlas" to listOf("synthetic/atlas", "synthetic/atlas-plus", "synthetic/atals"),
        "atals" to listOf("synthetic/atals", "other/atlas", "synthetic/atlas", "synthetic/atlas-plus"),
        "  SYNTHETIC   chat  " to listOf("synthetic/atals", "synthetic/atlas", "synthetic/atlas-plus"),
      )
    for ((query, expected) in cases) {
      assertEquals(query, expected, ChatModelSearch(catalog).search(query).map { it.providerQualifiedRef() })
      assertEquals(query, expected, ChatModelSearch(catalog.reversed()).search(query).map { it.providerQualifiedRef() })
    }
    assertSame(catalog, ChatModelSearch(catalog).search("  "))
  }

  @Test
  fun searchToleratesOneWordEditButRequiresEveryTermAndLiteralVersions() {
    val atlas = model(id = "atlas-chat-4.5", provider = "synthetic").copy(name = "Atlas Chat")
    val search = ChatModelSearch(listOf(atlas))
    for (query in listOf("atals", "atls", "atllas", "atlos", "synthtic atlas", "chat atlas", "atlas chta", "synthetic atlas 4.5")) {
      assertEquals(query, listOf(atlas), search.search(query))
    }
    for (query in listOf("unrelated", "atlas unrelated", "atlas 4.6", "atlas 4.55", "atlas cht", "xxlas", "///")) {
      assertTrue(query, search.search(query).isEmpty())
    }
    val local = atlas.copy(provider = "ollama")
    assertEquals(listOf(local), ChatModelSearch(listOf(local)).search("local atlas"))
  }

  @Test
  fun searchProjectsExistingChoicesWithoutChangingAvailability() {
    val ready = model(id = "atlas-ready", provider = "synthetic")
    val unavailable = model(id = "atlas-cooling", provider = "synthetic", available = false, reason = GatewayModelUnavailableReason.Cooldown)
    val restricted = model(id = "atlas-restricted", provider = "synthetic").copy(manualSelectionAllowed = false)
    val choices = chatModelPickerChoices(listOf(ready, unavailable, restricted), emptyList(), emptyList())
    val matches = ChatModelSearch(choices).search("atals")
    assertEquals(listOf(unavailable, ready), matches)
    assertSame(unavailable, matches.first())
    assertSame(ready, matches.last())
  }

  @Test
  fun fastModeUsesPublishedModelCapabilityInsteadOfProviderName() {
    val catalog =
      parseGatewayModels(
        Json
          .parseToJsonElement(
            """[
      {"id":"standard","name":"Standard","provider":"openai","manualSelectionAllowed":false,"supportsFastMode":false,"input":["audio","document"],"supportsTools":false,"agentRuntime":{"id":"openclaw","source":"model"}},
      {"id":"priority","name":"Priority","provider":"openai","manualSelectionAllowed":false,"supportsFastMode":true},
      {"id":"quick","name":"Quick","provider":"fixture","manualSelectionAllowed":true,"supportsFastMode":true},
      {"id":"legacy","name":"Legacy","provider":"fixture"}
    ]""",
          ).jsonArray,
      )

    assertEquals(false, fastModeCapabilityForSelection("openai/standard", "openai", catalog))
    assertEquals(true, fastModeCapabilityForSelection("openai/priority", "openai", catalog))
    assertEquals(true, fastModeCapabilityForSelection("fixture/quick", "fixture", catalog))
    assertEquals(null, fastModeCapabilityForSelection("openai/unknown", "openai", catalog))
    assertEquals(null, fastModeCapabilityForSelection("fixture/legacy", "fixture", catalog))
    assertEquals(null, fastModeCapabilityForSelection("fixture/quick", "fixture", catalog + catalog[2].copy(supportsFastMode = false)))
    assertTrue(catalog.first().supportsAudio)
    assertTrue(catalog.first().supportsDocuments)
    assertFalse(catalog.first().supportsVision)
    assertEquals(false, catalog.first().supportsTools)
    assertEquals("OpenClaw", catalog.first().runtimeName)
    assertEquals(ChatModelPickerAction.Disabled, chatModelPickerAction(catalog[0]))
    assertEquals(ChatModelPickerAction.Disabled, chatModelPickerAction(catalog[1]))
    assertEquals(ChatModelPickerAction.Select, chatModelPickerAction(catalog[2]))
    assertEquals(ChatModelPickerAction.Select, chatModelPickerAction(catalog[3]))
    val choices = chatModelPickerChoices(catalog, listOf("openai/standard"), listOf("openai/priority"))
    assertEquals(listOf("fixture/quick", "fixture/legacy"), choices.map { it.providerQualifiedRef() })
    assertEquals(null, selectedChatModelSendBlockingReason(true, "openai/standard", catalog))
  }

  @Test
  fun providerQualifiedRefAddsProviderOnlyWhenNeeded() {
    assertEquals("anthropic/claude-opus-4", model(id = "claude-opus-4", provider = "anthropic").providerQualifiedRef())
    assertEquals("anthropic/claude-opus-4", model(id = "anthropic/claude-opus-4", provider = "anthropic").providerQualifiedRef())
  }

  @Test
  fun choicesPreservePinAndRecentOrderAndKeepRemainingCatalogOrder() {
    val catalog =
      listOf(
        model(id = "a", provider = "one"),
        model(id = "b", provider = "two"),
        model(id = "c", provider = "one"),
        model(id = "d", provider = "three"),
      )

    val choices =
      chatModelPickerChoices(
        catalog = catalog,
        favorites = listOf("one/c", "missing/model", "one/a"),
        recents = listOf("one/a", "three/d", "missing/recent"),
      )

    assertEquals(listOf("one/c", "one/a", "three/d", "two/b"), choices.map { it.providerQualifiedRef() })
  }

  @Test
  fun thinkingUsesPublishedChoicesAndUnknownModelsOfferNone() {
    val catalog =
      parseGatewayModels(
        Json
          .parseToJsonElement(
            """[
      {"id":"reasoning","name":"Reasoning","provider":"fixture","thinkingLevels":[{"id":"off","label":"Off"},{"id":"deep","label":"Deep"}]},
      {"id":"plain","name":"Plain","provider":"fixture","reasoning":true,"thinkingLevels":[]}
    ]""",
          ).jsonArray,
      )
    assertFalse(thinkingSupportedForSelection(null, catalog))
    assertFalse(thinkingSupportedForSelection("fixture/unknown", catalog))
    assertTrue(thinkingSupportedForSelection("fixture/reasoning", catalog))
    assertFalse(thinkingSupportedForSelection("fixture/plain", catalog))
  }

  @Test
  fun providerIconsFollowCanonicalWebAliasesAndSafeFallbacks() {
    mapOf(
      "amazon-bedrock" to "bedrock",
      "anthropic" to "claude",
      "aws-bedrock" to "bedrock",
      "claude-cli" to "claude",
      "cloudflare-ai-gateway" to "cloudflare",
      "copilot-proxy" to "copilot",
      "github-copilot" to "copilot",
      "google" to "gemini",
      "google-gemini-cli" to "gemini",
      "kilocode" to "kilo",
      "kimi-coding" to "kimi",
      "microsoft-foundry" to "microsoft",
      "minimax-portal" to "minimax",
      "moonshot" to "kimi",
      "ollama-cloud" to "ollama",
      "open-router" to "openrouter",
      "openai" to "codex",
      "qwen" to "alibaba",
      "qwen-token-plan" to "alibaba",
      "stepfun-plan" to "stepfun",
      "tencent-tokenhub" to "tencent",
      "tencent-tokenplan" to "tencent",
      "vercel-ai-gateway" to "vercel",
      "vertex-ai" to "vertexai",
      "xAI" to "grok",
      "xiaomi" to "mimo",
      "xiaomi-token-plan" to "mimo",
    ).forEach { (provider, slug) ->
      assertEquals(provider, slug, providerIconSlug(provider))
    }
    assertEquals("O", providerFallbackLabel(" openai"))
    assertEquals("", providerFallbackLabel(" -- "))
    assertEquals(0xFF10A37FL, providerBrandTintArgb("codex"))
    assertEquals(0xFFD97757L, providerBrandTintArgb("claude"))
    assertEquals(0xFF4285F4L, providerBrandTintArgb("gemini"))
    assertEquals(null, providerBrandTintArgb("openrouter"))
  }

  @Test
  fun unavailableReasonRequiresEveryMatchingRouteToBePermanentlyUnavailable() {
    val missing = model(id = "chat", provider = "synthetic", available = false, reason = GatewayModelUnavailableReason.MissingAuth)
    val failed = missing.copy(unavailableReason = GatewayModelUnavailableReason.AuthFailed)
    val cooling = missing.copy(unavailableReason = GatewayModelUnavailableReason.Cooldown)

    assertEquals(GatewayModelUnavailableReason.MissingAuth, selectedChatModelSendBlockingReason(true, "synthetic/chat", listOf(missing)))
    assertEquals(GatewayModelUnavailableReason.AuthFailed, selectedChatModelSendBlockingReason(true, "SYNTHETIC/CHAT", listOf(missing, failed)))
    assertEquals(GatewayModelUnavailableReason.Cooldown, selectedChatModelUnavailableReason("synthetic/chat", listOf(failed, cooling)))
    assertEquals(null, selectedChatModelSendBlockingReason(true, "synthetic/chat", listOf(failed, cooling)))
    assertEquals(null, selectedChatModelUnavailableReason("synthetic/chat", listOf(missing, missing.copy(available = true))))
    assertEquals(null, selectedChatModelUnavailableReason("synthetic/chat", listOf(missing, missing.copy(unavailableReason = null))))
    assertEquals(null, selectedChatModelUnavailableReason("synthetic/unknown", listOf(missing)))
  }

  @Test
  fun pickerRoutesAuthFailuresToProvidersAndDisablesOtherUnavailableRows() {
    assertEquals(ChatModelPickerAction.Select, chatModelPickerAction(model(id = "ready", provider = "synthetic")))
    assertEquals(
      ChatModelPickerAction.OpenProviders,
      chatModelPickerAction(model(id = "missing", provider = "synthetic", available = false, reason = GatewayModelUnavailableReason.MissingAuth)),
    )
    assertEquals(
      ChatModelPickerAction.Disabled,
      chatModelPickerAction(model(id = "cooling", provider = "synthetic", available = false, reason = GatewayModelUnavailableReason.Cooldown)),
    )
    assertEquals(ChatModelPickerAction.Disabled, chatModelPickerAction(model(id = "unknown", provider = "synthetic", available = false)))
  }

  @Test
  fun permanentAuthGateFailsOpenWhenGatewayIsNotReady() {
    val missing = model(id = "chat", provider = "synthetic", available = false, reason = GatewayModelUnavailableReason.MissingAuth)

    assertEquals(
      GatewayModelUnavailableReason.MissingAuth,
      selectedChatModelSendBlockingReason(gatewayReady = true, selectedModelRef = "synthetic/chat", catalog = listOf(missing)),
    )
    assertEquals(
      null,
      selectedChatModelSendBlockingReason(gatewayReady = false, selectedModelRef = "synthetic/chat", catalog = listOf(missing)),
    )
    assertEquals(
      null,
      chatModelUnavailableText(
        selectedChatModelSendBlockingReason(gatewayReady = false, selectedModelRef = "synthetic/chat", catalog = listOf(missing)),
      ),
    )
  }

  private fun model(
    id: String,
    provider: String,
    supportsReasoning: Boolean = false,
    available: Boolean? = true,
    reason: GatewayModelUnavailableReason? = null,
  ): GatewayModelSummary =
    GatewayModelSummary(
      id = id,
      name = id.substringAfterLast('/'),
      provider = provider,
      available = available,
      unavailableReason = reason,
      supportsVision = false,
      supportsAudio = false,
      supportsVideo = false,
      supportsDocuments = false,
      supportsReasoning = supportsReasoning,
      contextTokens = null,
    )
}
