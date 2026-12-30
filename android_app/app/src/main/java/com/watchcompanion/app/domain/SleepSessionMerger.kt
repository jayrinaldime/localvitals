package com.watchcompanion.app.domain

import com.watchcompanion.app.data.local.dao.SleepSessionWithSegments

/**
 * Deduplicates overlapping sleep sessions across devices or duplicate sync keys, mirroring
 * `core.queries.merge.merge_sleep_sessions` (default `"max"` strategy: highest `totalMin` per
 * overlapping cluster, separately for main sleep and naps).
 */
object SleepSessionMerger {
    fun merge(sessions: List<SleepSessionWithSegments>): List<SleepSessionWithSegments> {
        if (sessions.size <= 1) return sessions
        val (naps, main) = sessions.partition { it.session.isNap }
        return (mergeGroup(main) + mergeGroup(naps)).sortedWith(
            compareBy({ it.session.localDate }, { it.session.isNap }, { it.session.startTsUtc })
        )
    }

    private fun mergeGroup(group: List<SleepSessionWithSegments>): List<SleepSessionWithSegments> {
        if (group.size <= 1) return group
        val sorted = group.sortedWith(compareBy({ it.session.startTsUtc }, { it.session.endTsUtc }))
        val winners = mutableListOf<SleepSessionWithSegments>()
        val cluster = mutableListOf(sorted.first())
        var currEnd = sorted.first().session.endTsUtc

        for (item in sorted.drop(1)) {
            if (item.session.startTsUtc < currEnd) {
                cluster.add(item)
                currEnd = maxOf(currEnd, item.session.endTsUtc)
            } else {
                winners.add(pickWinner(cluster))
                cluster.clear()
                cluster.add(item)
                currEnd = item.session.endTsUtc
            }
        }
        winners.add(pickWinner(cluster))
        return winners
    }

    private fun pickWinner(cluster: List<SleepSessionWithSegments>): SleepSessionWithSegments = cluster.maxWith(
        compareBy<SleepSessionWithSegments> { it.session.totalMin }
            .thenByDescending { it.session.sourceDeviceMac }
    )
}
