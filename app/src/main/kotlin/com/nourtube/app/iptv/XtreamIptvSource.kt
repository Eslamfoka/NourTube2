package com.nourtube.app.iptv

import javax.inject.Inject
import javax.inject.Singleton

/** [IptvSource] over an Xtream Codes portal, wrapping [XtreamApi] and the pure helpers in IptvModels. */
class XtreamIptvSource(
    private val credentials: IptvCredentials,
    private val api: XtreamApi,
) : IptvSource {
    override suspend fun login(): Boolean = api.login(credentials)
    override suspend fun liveCategories(): List<IptvCategory> = api.getLiveCategories(credentials)
    override suspend fun liveStreams(categoryId: String?): List<IptvChannel> =
        api.getLiveStreams(credentials, categoryId)
    override fun liveStreamUrl(channel: IptvChannel): String =
        xtreamLiveStreamUrl(credentials, channel.streamId)
}

@Singleton
class XtreamIptvSourceFactory @Inject constructor(
    private val api: XtreamApi,
) : IptvSourceFactory {
    override fun create(credentials: IptvCredentials): IptvSource = XtreamIptvSource(credentials, api)
}
