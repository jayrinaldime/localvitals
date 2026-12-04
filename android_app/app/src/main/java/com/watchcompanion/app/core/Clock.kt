package com.watchcompanion.app.core

/**
 * Injectable time source so sync conflict resolution, retention pruning, and
 * BLE timeouts remain 100% deterministic in JVM unit tests.
 */
interface Clock {
    fun nowEpochSeconds(): Long
    fun nowEpochMillis(): Long
}

class SystemClock : Clock {
    override fun nowEpochSeconds(): Long = System.currentTimeMillis() / MILLIS_PER_SECOND

    override fun nowEpochMillis(): Long = System.currentTimeMillis()

    private companion object {
        const val MILLIS_PER_SECOND = 1_000L
    }
}
