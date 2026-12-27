package ai.openclaw.app

import ai.openclaw.app.i18n.nativeString
import java.util.Locale

private val providerSeparators = Regex("[-_ ]+")

internal fun brandDisplayName(token: String): String? =
  when (token.lowercase(Locale.ROOT)) {
    "acp" -> nativeString("ACP")
    "ai" -> nativeString("AI")
    "anthropic" -> nativeString("Anthropic")
    "antigravity" -> nativeString("Antigravity")
    "cli" -> nativeString("CLI")
    "codex" -> nativeString("Codex")
    "deepseek" -> nativeString("DeepSeek")
    "github" -> nativeString("GitHub")
    "google" -> nativeString("Google")
    "gpt" -> nativeString("GPT")
    "minimax" -> nativeString("MiniMax")
    "ollama" -> nativeString("Ollama")
    "openai" -> nativeString("OpenAI")
    "openclaw" -> nativeString("OpenClaw")
    "openrouter" -> nativeString("OpenRouter")
    "xai" -> nativeString("xAI")
    "zai" -> nativeString("Z.AI")
    else -> null
  }

internal fun gatewayProviderDisplayName(label: String): String = if (brandDisplayName(label.trim().split(providerSeparators, limit = 2).first()) != null) providerDisplayName(label) else label

/** Only for labels. Never rebuild a reference from the result. */
fun providerDisplayName(provider: String): String =
  provider
    .trim()
    .split(providerSeparators)
    .filter(String::isNotBlank)
    .joinToString(" ") { brandDisplayName(it) ?: it.replaceFirstChar { ch -> ch.titlecase(Locale.ROOT) } }
    .ifBlank { nativeString("Provider") }
