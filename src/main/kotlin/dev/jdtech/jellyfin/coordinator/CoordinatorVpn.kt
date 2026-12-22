package dev.jdtech.jellyfin.coordinator

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * TubeArchivist's VPN as the coordinator sees it through gluetun (v0.16, `GET /api/vpn`): its
 * state, the address it leaves from, and the last new server.
 */
@Serializable
data class CoordinatorVpn(
    /** Gluetun's word for the VPN, such as `running`; null while switching or unreachable */
    val status: String? = null,
    /** Where TubeArchivist leaves to the internet from; null while switching or unreachable */
    val address: CoordinatorVpnAddress? = null,
    /** A new server is being picked now */
    val switching: Boolean = false,
    /** Why gluetun couldn't be asked or the last switch went wrong, in the coordinator's words */
    val error: String? = null,
    /** How many new servers the coordinator picks by itself for one spell of blocks, 0 for never */
    val attempts: Int? = null,
    /** The latest new server, whoever asked for it */
    val last: CoordinatorVpnSwitch? = null,
)

/** An address the VPN leaves from, and where gluetun's lookup places it. */
@Serializable
data class CoordinatorVpnAddress(
    @SerialName("public_ip") val publicIp: String? = null,
    val country: String? = null,
    val region: String? = null,
    val city: String? = null,
    val organization: String? = null,
    val hostname: String? = null,
)

/** A new VPN server: the `last` of [CoordinatorVpn], and a `vpn_server_changed` event's data. */
@Serializable
data class CoordinatorVpnSwitch(
    /** When it was done */
    val at: String? = null,
    /** `bot detection`, `HTTP 403` or `asked` ([CoordinatorVpnWhy]) */
    val why: String? = null,
    /** `automatic, 1 of 2`, a device's name, or `the web page` */
    val by: String? = null,
    val from: CoordinatorVpnAddress? = null,
    val to: CoordinatorVpnAddress? = null,
    /** How many restarts it took to land on another address */
    val tries: Int? = null,
    val seconds: Double? = null,
    /** It came back on the address it left, after every try */
    @SerialName("same_address") val sameAddress: Boolean = false,
)

/** The values of [CoordinatorVpnSwitch.why]. */
object CoordinatorVpnWhy {
    const val BOT_DETECTION = "bot detection"
    const val HTTP_403 = "HTTP 403"
    const val ASKED = "asked"
}
