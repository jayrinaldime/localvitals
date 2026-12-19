package com.watchcompanion.app.data.remote.discovery

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

enum class DiscoverySource {
    MDNS,
    UDP
}

data class DiscoveredServer(
    val name: String,
    val host: String,
    val port: Int,
    val apiPath: String = "/api/v1",
    val authRequired: Boolean = false,
    val source: DiscoverySource
) {
    val baseUrl: String
        get() = "http://$host:$port"
}

const val MDNS_SERVICE_TYPE = "_localvitals._tcp."
const val UDP_DISCOVERY_PORT = 8766
const val UDP_DISCOVER_MAGIC = "LOCALVITALS_DISCOVER"

private const val MIN_PORT = 1
private const val MAX_PORT = 65535
private const val DEFAULT_SERVER_NAME = "LocalVitals"

private val discoveryJson = Json { ignoreUnknownKeys = true }

/**
 * Parses a compact JSON reply from the server's optional UDP discovery responder.
 * Returns null for malformed JSON, missing fields, or invalid ports.
 */
fun parseUdpDiscoveryResponse(jsonBytes: ByteArray, senderIp: String): DiscoveredServer? {
    val host = senderIp.trim()
    if (host.isEmpty()) return null

    return runCatching {
        val obj = discoveryJson.parseToJsonElement(jsonBytes.decodeToString()).jsonObject
        val port = obj["port"]?.jsonPrimitive?.intOrNull ?: return null
        if (port !in MIN_PORT..MAX_PORT) return null

        val name = obj["name"]?.jsonPrimitive?.content?.trim().orEmpty()
            .ifEmpty { DEFAULT_SERVER_NAME }
        val apiPath = obj["api_path"]?.jsonPrimitive?.content?.trim().orEmpty()
            .ifEmpty { "/api/v1" }
        val authRequired = obj["auth_required"]?.jsonPrimitive?.booleanOrNull ?: false

        DiscoveredServer(
            name = name,
            host = host,
            port = port,
            apiPath = apiPath,
            authRequired = authRequired,
            source = DiscoverySource.UDP
        )
    }.getOrNull()
}

/**
 * Deduplicates discovered servers by `(host, port)`, preferring [DiscoverySource.MDNS]
 * metadata over [DiscoverySource.UDP] when both discover the same endpoint.
 */
fun mergeDiscoveredServers(existing: List<DiscoveredServer>, incoming: DiscoveredServer): List<DiscoveredServer> {
    val key = incoming.host to incoming.port
    val idx = existing.indexOfFirst { (it.host to it.port) == key }
    if (idx < 0) {
        return (existing + incoming).sortedWith(compareBy({ it.name.lowercase() }, { it.host }, { it.port }))
    }

    val current = existing[idx]
    val winner = if (current.source == DiscoverySource.MDNS && incoming.source == DiscoverySource.UDP) {
        current
    } else {
        incoming
    }
    return existing.toMutableList().apply { set(idx, winner) }
}
