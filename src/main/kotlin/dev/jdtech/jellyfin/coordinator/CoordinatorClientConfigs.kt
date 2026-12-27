package dev.jdtech.jellyfin.coordinator

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

/**
 * An app's configuration as the coordinator keeps it, a file in its data folder (contract v0.23).
 */
@Serializable
data class CoordinatorClientConfig(
    val id: String,
    /** The name of the device it's from, as the coordinator's Devices page had it. */
    val device: String? = null,
    @SerialName("device_id") val deviceId: Long? = null,
    /** From this device, by its token: a new token for the same phone is another device. */
    @SerialName("this_device") val thisDevice: Boolean = false,
    /** The app's own name, such as `tubedroid`. */
    val app: String = "",
    @SerialName("app_version") val appVersion: String? = null,
    /** Which version of the app's own layout [config] has. */
    val format: Int? = null,
    /** When the app made it. */
    val made: String? = null,
    /** When it was saved: the configuration was that from then on. */
    val saved: String? = null,
    /** When the app last sent the same. */
    val checked: String? = null,
    val bytes: Long? = null,
    /** What's in it; null in the list of them. */
    val config: JsonObject? = null,
)

@Serializable
internal data class CoordinatorClientConfigList(
    val configs: List<CoordinatorClientConfig> = emptyList()
)

/** What sending a configuration came to. */
@Serializable
data class CoordinatorClientConfigSaved(
    val id: String = "",
    /** False when it's the same as the last one, which is then kept as it is. */
    val saved: Boolean = false,
)
