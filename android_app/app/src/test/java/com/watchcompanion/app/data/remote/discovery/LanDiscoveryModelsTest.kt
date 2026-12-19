package com.watchcompanion.app.data.remote.discovery

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class LanDiscoveryModelsTest {

    @Test
    fun `parseUdpDiscoveryResponse parses valid payload and formats baseUrl`() {
        val raw = """{"version":1,"name":"HomeVitals","port":8765,"api_path":"/api/v1","auth_required":true}"""
            .toByteArray()

        val parsed = parseUdpDiscoveryResponse(raw, "192.168.1.50")!!
        assertEquals("HomeVitals", parsed.name)
        assertEquals("192.168.1.50", parsed.host)
        assertEquals(8765, parsed.port)
        assertEquals("/api/v1", parsed.apiPath)
        assertTrue(parsed.authRequired)
        assertEquals(DiscoverySource.UDP, parsed.source)
        assertEquals("http://192.168.1.50:8765", parsed.baseUrl)
    }

    @Test
    fun `parseUdpDiscoveryResponse applies defaults for optional fields`() {
        val raw = """{"port":8765}""".toByteArray()
        val parsed = parseUdpDiscoveryResponse(raw, "192.168.1.51")!!
        assertEquals("LocalVitals", parsed.name)
        assertEquals("/api/v1", parsed.apiPath)
        assertFalse(parsed.authRequired)
    }

    @Test
    fun `parseUdpDiscoveryResponse rejects malformed json and invalid ports`() {
        assertNull(parseUdpDiscoveryResponse("not-json".toByteArray(), "192.168.1.50"))
        assertNull(parseUdpDiscoveryResponse("""{"port":0}""".toByteArray(), "192.168.1.50"))
        assertNull(parseUdpDiscoveryResponse("""{"port":70000}""".toByteArray(), "192.168.1.50"))
        assertNull(parseUdpDiscoveryResponse("""{"port":8765}""".toByteArray(), "   "))
    }

    @Test
    fun `mergeDiscoveredServers deduplicates by host and port preferring mdns`() {
        val udp = DiscoveredServer(
            name = "UDP Name",
            host = "192.168.1.50",
            port = 8765,
            authRequired = false,
            source = DiscoverySource.UDP
        )
        val mdns = DiscoveredServer(
            name = "LocalVitals",
            host = "192.168.1.50",
            port = 8765,
            authRequired = true,
            source = DiscoverySource.MDNS
        )
        val other = DiscoveredServer(
            name = "Alpha",
            host = "192.168.1.60",
            port = 8765,
            source = DiscoverySource.UDP
        )

        var list = mergeDiscoveredServers(emptyList(), udp)
        list = mergeDiscoveredServers(list, mdns)
        assertEquals(1, list.size)
        assertEquals(DiscoverySource.MDNS, list.first().source)
        assertTrue(list.first().authRequired)

        // Subsequent UDP packet must not downgrade existing mDNS metadata
        list = mergeDiscoveredServers(list, udp)
        assertEquals(1, list.size)
        assertEquals(DiscoverySource.MDNS, list.first().source)

        // Distinct server is added and sorted by name
        list = mergeDiscoveredServers(list, other)
        assertEquals(listOf("Alpha", "LocalVitals"), list.map { it.name })
    }
}
