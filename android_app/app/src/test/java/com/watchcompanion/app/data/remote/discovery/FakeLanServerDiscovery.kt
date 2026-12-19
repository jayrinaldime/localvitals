package com.watchcompanion.app.data.remote.discovery

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class FakeLanServerDiscovery(initialServers: List<DiscoveredServer> = emptyList()) : LanServerDiscovery {
    private val _servers = MutableStateFlow(initialServers)
    override val servers: StateFlow<List<DiscoveredServer>> = _servers.asStateFlow()

    private val _isSearching = MutableStateFlow(false)
    override val isSearching: StateFlow<Boolean> = _isSearching.asStateFlow()

    var startCount: Int = 0
        private set
    var stopCount: Int = 0
        private set

    override fun start() {
        startCount += 1
        _isSearching.value = true
    }

    override fun stop() {
        stopCount += 1
        _isSearching.value = false
    }

    fun emitServers(list: List<DiscoveredServer>) {
        _servers.value = list
    }

    fun setSearching(searching: Boolean) {
        _isSearching.value = searching
    }
}
