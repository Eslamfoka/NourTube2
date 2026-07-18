package com.nourtube.app.iptv

/**
 * The IPTV portal seam. Phase 1 has one implementation ([XtreamIptvSource]); Phase 4 adds M3U and
 * Stalker implementations behind this same interface without touching the ViewModel or UI.
 */
interface IptvSource {
    suspend fun login(): Boolean

    /**
     * The portal's account info (username + expiry) from its login endpoint, or null when the
     * protocol has no such concept (M3U) or the fetch/parse fails. Default implementation returns
     * null so protocol impls and test fakes only opt in when they genuinely have the data.
     */
    suspend fun accountInfo(): IptvAccountInfo? = null

    /**
     * Movie-detail metadata (Xtream `get_vod_info`), or null when the protocol has no such endpoint
     * (M3U) or the fetch fails. Default so fakes/impls opt in only when they have real data.
     */
    suspend fun vodInfo(vodId: String): IptvContentDetails? = null

    /**
     * Short EPG for one live channel (Xtream `get_short_epg`), or empty when the protocol has no
     * EPG (M3U) or the fetch fails. Default so fakes/impls opt in only when they have real data.
     */
    suspend fun shortEpg(streamId: String): List<IptvEpgProgram> = emptyList()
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
