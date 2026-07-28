package com.nourtube.app.dashboard

import javax.inject.Inject
import javax.inject.Singleton

/**
 * Reads the owner dashboard: fetches the three collections and aggregates them client-side into a
 * [DashboardSnapshot]. There is no server doing the aggregation — [buildDashboardSnapshot] (pure,
 * tested) does it here from the raw documents.
 *
 * Used by both the dashboard screen (on open) and the background poll ([DashboardWorker]).
 */
@Singleton
class DashboardRepository @Inject constructor(
    private val client: FirestoreClient,
) {
    suspend fun loadSnapshot(nowMs: Long = System.currentTimeMillis()): DashboardSnapshot {
        val installs = client.listCollection(DashboardCollections.INSTALLS)
        val channels = client.listCollection(DashboardCollections.CHANNEL_COUNTS)
        val topics = client.listCollection(DashboardCollections.TOPIC_COUNTS)
        return buildDashboardSnapshot(installs, channels, topics, nowMs)
    }
}
