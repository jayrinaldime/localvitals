package com.watchcompanion.app.data.remote.discovery

import kotlinx.coroutines.flow.StateFlow

/**
 * Discovers LocalVitals home servers on the current LAN via mDNS / DNS-SD
 * (and optional UDP broadcast fallback).
 */
interface LanServerDiscovery {
    val servers: StateFlow<List<DiscoveredServer>>
    val isSearching: StateFlow<Boolean>

    fun start()

    fun stop()
}
