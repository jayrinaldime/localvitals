package com.watchcompanion.app.ble

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiInfo
import com.watchcompanion.app.data.prefs.PreferencesRepository
import com.watchcompanion.app.data.remote.ReachabilityResult
import com.watchcompanion.app.data.remote.ServerEndpointResolver
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first

sealed interface BleHandoffState {
    data class AtHome(val matchedSsid: String? = null, val lanUrl: String? = null) : BleHandoffState

    data class AwayOnline(val remoteUrl: String) : BleHandoffState

    data object AwayOffline : BleHandoffState

    data object LocalOnly : BleHandoffState
}

/**
 * Abstraction for observing the current Wi-Fi SSID on Android 15+ (`minSdk = 35`) via
 * `ConnectivityManager.NetworkCallback(FLAG_INCLUDE_LOCATION_INFO)`.
 */
interface WifiSsidProvider {
    val currentSsid: StateFlow<String?>
    fun start()
    fun stop()
    fun refresh() {}
}

class AndroidWifiSsidProvider(context: Context) : WifiSsidProvider {
    private val connectivityManager =
        context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager

    private val _currentSsid = MutableStateFlow<String?>(null)
    override val currentSsid: StateFlow<String?> = _currentSsid.asStateFlow()

    @Volatile
    private var registered = false

    private val networkCallback =
        object : ConnectivityManager.NetworkCallback(FLAG_INCLUDE_LOCATION_INFO) {
            override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
                val wifiInfo = networkCapabilities.transportInfo as? WifiInfo
                _currentSsid.value = sanitizeSsid(wifiInfo?.ssid)
            }

            override fun onLost(network: Network) {
                _currentSsid.value = null
            }
        }

    @Synchronized
    override fun start() {
        val manager = connectivityManager ?: return
        if (registered) return
        val request = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .build()
        try {
            manager.registerNetworkCallback(request, networkCallback)
            registered = true
            val activeCapabilities = manager.getNetworkCapabilities(manager.activeNetwork)
            val wifiInfo = activeCapabilities?.transportInfo as? WifiInfo
            _currentSsid.value = sanitizeSsid(wifiInfo?.ssid)
        } catch (_: SecurityException) {
            _currentSsid.value = null
        }
    }

    @Synchronized
    override fun stop() {
        val manager = connectivityManager ?: return
        if (!registered) return
        runCatching { manager.unregisterNetworkCallback(networkCallback) }
        registered = false
    }

    @Synchronized
    override fun refresh() {
        val manager = connectivityManager ?: return
        val activeCapabilities = manager.getNetworkCapabilities(manager.activeNetwork)
        val wifiInfo = activeCapabilities?.transportInfo as? WifiInfo
        val directSsid = sanitizeSsid(wifiInfo?.ssid)
        if (directSsid != null) {
            _currentSsid.value = directSsid
            return
        }
        if (registered) {
            runCatching { manager.unregisterNetworkCallback(networkCallback) }
            registered = false
        }
        start()
    }

    companion object {
        private const val UNKNOWN_SSID = "<unknown ssid>"

        fun sanitizeSsid(rawSsid: String?): String? {
            val cleaned = rawSsid?.trim()?.removeSurrounding("\"")?.trim() ?: return null
            if (cleaned.isEmpty() || cleaned.equals(UNKNOWN_SSID, ignoreCase = true)) {
                return null
            }
            return cleaned
        }
    }
}

/**
 * Determines whether the phone is At Home (Home Wi-Fi SSID matched OR Local LAN server reachable)
 * or Away (Online via VPN, Offline, or Local-Only). Consumed by StatusPill, Settings, and Epic 5 BLE.
 */
class BleHandoffController(
    private val preferencesRepository: PreferencesRepository,
    private val endpointResolver: ServerEndpointResolver,
    private val wifiSsidProvider: WifiSsidProvider
) {
    private val _handoffState = MutableStateFlow<BleHandoffState>(BleHandoffState.LocalOnly)
    val handoffState: StateFlow<BleHandoffState> = _handoffState.asStateFlow()

    private val _activeWorkoutOverride = MutableStateFlow(false)
    val activeWorkoutOverride: StateFlow<Boolean> = _activeWorkoutOverride.asStateFlow()

    val currentWifiSsid: StateFlow<String?> = wifiSsidProvider.currentSsid

    fun setActiveWorkoutOverride(active: Boolean) {
        _activeWorkoutOverride.value = active
    }

    fun startMonitoring() {
        wifiSsidProvider.start()
    }

    fun stopMonitoring() {
        wifiSsidProvider.stop()
    }

    fun refreshWifiSsid() {
        wifiSsidProvider.refresh()
    }

    suspend fun evaluateHandoff(): BleHandoffState {
        val prefs = preferencesRepository.preferencesFlow.first()
        val hasServerConfigured = prefs.localServerUrl.isNotBlank() || prefs.remoteServerUrl.isNotBlank()
        val ssid = wifiSsidProvider.currentSsid.value
        val matchedSsid = ssid?.takeIf { current ->
            prefs.homeWifiSsids.any { configured -> configured.equals(current, ignoreCase = true) }
        }

        if (!hasServerConfigured) {
            val state = if (matchedSsid != null) {
                BleHandoffState.AtHome(matchedSsid = matchedSsid, lanUrl = null)
            } else {
                BleHandoffState.LocalOnly
            }
            _handoffState.value = state
            return state
        }

        val reachability = endpointResolver.resolveEndpoint()
        val state = when {
            reachability is ReachabilityResult.LocalLan -> BleHandoffState.AtHome(
                matchedSsid = matchedSsid,
                lanUrl = reachability.baseUrl
            )
            matchedSsid != null -> BleHandoffState.AtHome(
                matchedSsid = matchedSsid,
                lanUrl = prefs.localServerUrl.takeIf { it.isNotBlank() }
            )
            reachability is ReachabilityResult.RemoteVpn -> BleHandoffState.AwayOnline(
                remoteUrl = reachability.baseUrl
            )
            else -> BleHandoffState.AwayOffline
        }
        _handoffState.value = state
        return state
    }

    fun isPhoneBlePausedByHomeServer(): Boolean =
        !_activeWorkoutOverride.value && _handoffState.value is BleHandoffState.AtHome
}
