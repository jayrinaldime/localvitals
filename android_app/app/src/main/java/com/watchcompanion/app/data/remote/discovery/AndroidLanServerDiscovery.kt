package com.watchcompanion.app.data.remote.discovery

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.util.Log
import com.watchcompanion.app.core.CoroutineDispatchers
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

private const val TAG = "LanServerDiscovery"
private const val UDP_LISTEN_WINDOW_MS = 1_500L
private const val UDP_SOCKET_TIMEOUT_MS = 500
private const val UDP_BUFFER_SIZE = 1024
private const val SEARCH_INDICATOR_WINDOW_MS = 5_000L

/**
 * Android LAN server discovery combining native [NsdManager] (`_localvitals._tcp.`)
 * using the API 34+ `registerServiceInfoCallback` API with a short UDP broadcast probe.
 */
class AndroidLanServerDiscovery(context: Context, private val dispatchers: CoroutineDispatchers) : LanServerDiscovery {
    private val appContext = context.applicationContext
    private val nsdManager: NsdManager? =
        appContext.getSystemService(Context.NSD_SERVICE) as? NsdManager
    private val callbackExecutor = Executors.newSingleThreadExecutor()
    private val scope = CoroutineScope(SupervisorJob() + dispatchers.io)

    private val _servers = MutableStateFlow<List<DiscoveredServer>>(emptyList())
    override val servers: StateFlow<List<DiscoveredServer>> = _servers.asStateFlow()

    private val _isSearching = MutableStateFlow(false)
    override val isSearching: StateFlow<Boolean> = _isSearching.asStateFlow()

    private val activeInfoCallbacks = ConcurrentHashMap<String, NsdManager.ServiceInfoCallback>()
    private var discoveryListener: NsdManager.DiscoveryListener? = null
    private var udpJob: Job? = null
    private var searchTimerJob: Job? = null

    @Synchronized
    override fun start() {
        stop()
        _servers.value = emptyList()
        _isSearching.value = true

        startMdnsDiscovery()
        startUdpBroadcastProbe()

        searchTimerJob = scope.launch {
            delay(SEARCH_INDICATOR_WINDOW_MS)
            _isSearching.value = false
        }
    }

    @Synchronized
    override fun stop() {
        searchTimerJob?.cancel()
        searchTimerJob = null
        udpJob?.cancel()
        udpJob = null

        val manager = nsdManager
        if (manager != null) {
            activeInfoCallbacks.values.forEach { callback ->
                runCatching { manager.unregisterServiceInfoCallback(callback) }
            }
            activeInfoCallbacks.clear()

            discoveryListener?.let { listener ->
                runCatching { manager.stopServiceDiscovery(listener) }
            }
            discoveryListener = null
        }

        _isSearching.value = false
    }

    private fun startMdnsDiscovery() {
        val manager = nsdManager ?: return
        val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(serviceType: String) {
                Log.d(TAG, "mDNS discovery started for $serviceType")
            }

            override fun onServiceFound(serviceInfo: NsdServiceInfo) {
                if (!serviceInfo.serviceType.contains("_localvitals._tcp")) return
                registerInfoCallback(manager, serviceInfo)
            }

            override fun onServiceLost(serviceInfo: NsdServiceInfo) {
                val callback = activeInfoCallbacks.remove(serviceInfo.serviceName)
                if (callback != null) {
                    runCatching { manager.unregisterServiceInfoCallback(callback) }
                }
            }

            override fun onDiscoveryStopped(serviceType: String) {
                Log.d(TAG, "mDNS discovery stopped for $serviceType")
            }

            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                Log.w(TAG, "mDNS startDiscoveryFailed errorCode=$errorCode")
                stop()
            }

            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {
                Log.w(TAG, "mDNS stopDiscoveryFailed errorCode=$errorCode")
            }
        }

        discoveryListener = listener
        try {
            manager.discoverServices(MDNS_SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, listener)
        } catch (se: SecurityException) {
            Log.w(TAG, "Local network permission denied for mDNS discovery", se)
            discoveryListener = null
        } catch (e: IllegalArgumentException) {
            Log.w(TAG, "Invalid mDNS discovery parameters", e)
            discoveryListener = null
        }
    }

    private fun registerInfoCallback(manager: NsdManager, serviceInfo: NsdServiceInfo) {
        val serviceName = serviceInfo.serviceName ?: return
        if (activeInfoCallbacks.containsKey(serviceName)) return

        val infoCallback = object : NsdManager.ServiceInfoCallback {
            override fun onServiceInfoCallbackRegistrationFailed(errorCode: Int) {
                activeInfoCallbacks.remove(serviceName)
            }

            override fun onServiceUpdated(updated: NsdServiceInfo) {
                val host = pickBestHostAddress(updated) ?: return
                val port = updated.port
                if (port <= 0) return

                val attrs = updated.attributes
                val serverName = attrs["server_name"]?.decodeToString()?.trim()
                    .orEmpty()
                    .ifEmpty { updated.serviceName ?: "LocalVitals" }
                val apiPath = attrs["api_path"]?.decodeToString()?.trim()
                    .orEmpty()
                    .ifEmpty { "/api/v1" }
                val authRequired = attrs["auth_required"]?.decodeToString()?.trim()
                    .equals("true", ignoreCase = true)

                val found = DiscoveredServer(
                    name = serverName,
                    host = host,
                    port = port,
                    apiPath = apiPath,
                    authRequired = authRequired,
                    source = DiscoverySource.MDNS
                )
                _servers.update { current -> mergeDiscoveredServers(current, found) }
            }

            override fun onServiceLost() {
                activeInfoCallbacks.remove(serviceName)
            }

            override fun onServiceInfoCallbackUnregistered() {
                activeInfoCallbacks.remove(serviceName)
            }
        }

        activeInfoCallbacks[serviceName] = infoCallback
        try {
            manager.registerServiceInfoCallback(serviceInfo, callbackExecutor, infoCallback)
        } catch (se: SecurityException) {
            activeInfoCallbacks.remove(serviceName)
            Log.w(TAG, "Local network permission denied while resolving mDNS service", se)
        } catch (e: IllegalArgumentException) {
            activeInfoCallbacks.remove(serviceName)
            Log.w(TAG, "Failed to register ServiceInfoCallback for $serviceName", e)
        }
    }

    private fun pickBestHostAddress(info: NsdServiceInfo): String? {
        val addresses = info.hostAddresses
        val ipv4 = addresses.firstOrNull { it is Inet4Address && !it.isLoopbackAddress && !it.isLinkLocalAddress }
        if (ipv4 != null) return ipv4.hostAddress
        return addresses.firstOrNull { !it.isLoopbackAddress && !it.isLinkLocalAddress }?.hostAddress
    }

    private fun startUdpBroadcastProbe() {
        udpJob = scope.launch {
            var socket: DatagramSocket? = null
            try {
                socket = DatagramSocket().apply {
                    broadcast = true
                    soTimeout = UDP_SOCKET_TIMEOUT_MS
                }
                val payload = UDP_DISCOVER_MAGIC.toByteArray(Charsets.US_ASCII)
                val target = InetAddress.getByName("255.255.255.255")
                socket.send(DatagramPacket(payload, payload.size, target, UDP_DISCOVERY_PORT))

                val deadlineMs = System.currentTimeMillis() + UDP_LISTEN_WINDOW_MS
                val buffer = ByteArray(UDP_BUFFER_SIZE)
                while (System.currentTimeMillis() < deadlineMs) {
                    val parsed = receiveUdpReply(socket, buffer) ?: continue
                    _servers.update { current -> mergeDiscoveredServers(current, parsed) }
                }
            } catch (se: SecurityException) {
                Log.w(TAG, "Local network permission denied for UDP discovery", se)
            } catch (io: IOException) {
                Log.d(TAG, "UDP discovery probe failed: ${io.message}")
            } finally {
                socket?.close()
            }
        }
    }

    private fun receiveUdpReply(socket: DatagramSocket, buffer: ByteArray): DiscoveredServer? {
        val packet = DatagramPacket(buffer, buffer.size)
        return try {
            socket.receive(packet)
            val senderIp = packet.address?.hostAddress ?: return null
            val data = packet.data.copyOfRange(packet.offset, packet.offset + packet.length)
            parseUdpDiscoveryResponse(data, senderIp)
        } catch (_: SocketTimeoutException) {
            null
        }
    }
}
