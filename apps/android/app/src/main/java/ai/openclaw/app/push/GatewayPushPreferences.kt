package ai.openclaw.app.push

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.unifiedpush.android.connector.UnifiedPush

@Serializable
internal data class PushRegistration(
  val enabled: Boolean = true,
  val endpoint: String? = null,
  val subscription: String? = null,
  val viewer: String? = null,
  val retired: List<String> = emptyList(),
)

@Serializable
internal data class GatewayPushPreferences(
  val distributor: String? = null,
  val gateways: Map<String, PushRegistration> = emptyMap(),
)

internal interface PushStore {
  fun read(): GatewayPushPreferences

  fun write(value: GatewayPushPreferences)
}

internal class EncryptedPushStore(
  private val encrypted: () -> SharedPreferences,
) : PushStore {
  private val prefs get() = encrypted()
  private val key = "gateway.push.v1"

  override fun read(): GatewayPushPreferences = prefs.getString(key, null)?.let { Json.decodeFromString<GatewayPushPreferences>(it) } ?: GatewayPushPreferences()

  override fun write(value: GatewayPushPreferences) {
    prefs.edit { putString(key, Json.encodeToString(value)) }
  }
}

internal interface PushDistributor {
  val builtin: String

  fun available(): List<String>

  fun register(
    gateway: String,
    distributor: String,
    vapid: String,
  )

  fun unregister(gateway: String)
}

internal class AndroidPushDistributor(
  private val context: Context,
) : PushDistributor {
  override val builtin = context.packageName

  override fun available(): List<String> = UnifiedPush.getDistributors(context).distinct()

  override fun register(
    gateway: String,
    distributor: String,
    vapid: String,
  ) {
    if (UnifiedPush.getSavedDistributor(context) != distributor) UnifiedPush.saveDistributor(context, distributor)
    UnifiedPush.register(context, instance = gateway, vapid = vapid)
  }

  override fun unregister(gateway: String) = UnifiedPush.unregister(context, instance = gateway)
}

internal fun selectDistributor(
  available: List<String>,
  builtin: String,
  selected: String?,
): String? =
  when {
    selected != null -> selected.takeIf { it in available }
    builtin in available -> builtin
    else -> null // Never silently hand a registration to another installed app.
  }

internal enum class PushStatus { Off, Unavailable, Idle, Registering, Connected, Failed }

internal data class PushSettings(
  val enabled: Boolean = true,
  val services: List<String> = emptyList(),
  val selected: String? = null,
  val status: PushStatus = PushStatus.Idle,
  val canTest: Boolean = false,
)
