package com.nourtube.app.iptv

/**
 * The IPTV portal seam. Phase 1 has one implementation ([XtreamIptvSource]); Phase 4 adds M3U and
 * Stalker implementations behind this same interface without touching the ViewModel or UI.
 */
interface IptvSource {
    suspend fun login(): Boolean
    suspend fun liveCategories(): List<IptvCategory>
    suspend fun liveStreams(categoryId: String?): List<IptvChannel>
    fun liveStreamUrl(channel: IptvChannel): String
    suspend fun vodCategories(): List<IptvCategory>
    suspend fun vodStreams(categoryId: String?): List<IptvMovie>
    suspend fun seriesCategories(): List<IptvCategory>
    suspend fun seriesList(categoryId: String?): List<IptvSeries>
    suspend fun seriesInfo(seriesId: String): IptvSeriesInfo
    fun movieUrl(movie: IptvMovie): String
    fun episodeUrl(episode: IptvEpisode): String
}

/** Builds an [IptvSource] for a set of credentials. Injected into the ViewModel so tests can fake it. */
interface IptvSourceFactory {
    fun create(credentials: IptvCredentials): IptvSource
}
