package com.nourtube.app.iptv.sample

import android.content.Context
import com.nourtube.app.iptv.IptvAccountInfo
import com.nourtube.app.iptv.IptvCategory
import com.nourtube.app.iptv.IptvChannel
import com.nourtube.app.iptv.IptvContentDetails
import com.nourtube.app.iptv.IptvEpisode
import com.nourtube.app.iptv.IptvEpgProgram
import com.nourtube.app.iptv.IptvMovie
import com.nourtube.app.iptv.IptvSeason
import com.nourtube.app.iptv.IptvSeries
import com.nourtube.app.iptv.IptvSeriesInfo
import com.nourtube.app.iptv.IptvSource
import java.io.File

/**
 * The bundled sample catalogue (debug builds only). Pretends to be an IPTV portal so the Live TV /
 * Movies / Series / Downloads sections can be explored and emulator-tested without an account:
 *
 * - Every name is prefixed "SAMPLE ·" so nobody mistakes it for real content.
 * - Channel logos and movie/series posters are bundled PNGs loaded via `file:///android_asset/`
 *   (Coil resolves those), so the grids render offline.
 * - Every stream URL resolves to the same bundled sample video, copied to internal storage on
 *   first use; playback and downloads therefore exercise the REAL player and download engine.
 */
class SampleIptvSource(private val context: Context) : IptvSource {

    override suspend fun login(): Boolean = true

    override suspend fun accountInfo(): IptvAccountInfo =
        IptvAccountInfo(username = "sample", expDateUnixSeconds = null, maxConnections = 10, activeConnections = 0)

    override suspend fun vodInfo(vodId: String): IptvContentDetails = IptvContentDetails(
        plot = "Sample movie used to test the Movies section without a portal account.",
        cast = "Sample Cast",
        director = "Sample Director",
        genre = "Action",
        releaseDate = "2024",
        rating5 = 4.2f,
    )

    override suspend fun shortEpg(streamId: String): List<IptvEpgProgram> {
        val now = System.currentTimeMillis() / 1000
        return listOf(
            IptvEpgProgram("sample-epg-1", "SAMPLE · Morning Show", "Sample programme for layout testing.", now - 1800, now + 1800),
            IptvEpgProgram("sample-epg-2", "SAMPLE · Evening News", "Sample programme for layout testing.", now + 1800, now + 5400),
        )
    }

    override suspend fun liveCategories(): List<IptvCategory> = LIVE_CATEGORIES

    override suspend fun liveStreams(categoryId: String?): List<IptvChannel> =
        CHANNELS.filter { categoryId == null || it.categoryId == categoryId }

    override fun liveStreamUrl(channel: IptvChannel): String = sampleVideoFile().absolutePath

    // The player's nav-arg path: sample credentials are synthetic, so the Xtream URL builders
    // would point at a portal that does not exist ("Couldn't play ..." on every sample item,
    // emulator report Dec 3 2026). Answer with the bundled sample video for every kind.
    override fun playUrl(kind: String, id: String, ext: String): String = sampleVideoFile().absolutePath

    override suspend fun vodCategories(): List<IptvCategory> = MOVIE_CATEGORIES

    override suspend fun vodStreams(categoryId: String?): List<IptvMovie> =
        MOVIES.filter { categoryId == null || it.categoryId == categoryId }

    override suspend fun seriesCategories(): List<IptvCategory> = SERIES_CATEGORIES

    override suspend fun seriesList(categoryId: String?): List<IptvSeries> =
        SERIES.filter { categoryId == null || it.categoryId == categoryId }

    override suspend fun seriesInfo(seriesId: String): IptvSeriesInfo = IptvSeriesInfo(
        seasons = listOf(IptvSeason(seasonNumber = "1", name = "Season 1", episodeCount = 3)),
        episodesBySeason = mapOf(
            "1" to (1..3).map { n ->
                IptvEpisode(
                    id = "sample-ep-$seriesId-$n",
                    episodeNum = n,
                    title = "SAMPLE · Episode $n",
                    seasonNumber = "1",
                    containerExtension = "mp4",
                    durationSecs = 600,
                )
            },
        ),
        details = IptvContentDetails(
            plot = "Sample series used to test the Series section without a portal account.",
            genre = "Drama",
            releaseDate = "2024",
            rating5 = 4.0f,
        ),
    )

    override fun movieUrl(movie: IptvMovie): String = sampleVideoFile().absolutePath

    override fun episodeUrl(episode: IptvEpisode): String = sampleVideoFile().absolutePath

    /** Copies the bundled sample video into internal storage once, then reuses it. */
    private fun sampleVideoFile(): File {
        val dir = File(context.filesDir, "sample").apply { mkdirs() }
        val out = File(dir, "sample.mp4")
        if (!out.exists() || out.length() == 0L) {
            context.assets.open("sample/sample.mp4").use { input ->
                out.outputStream().use { input.copyTo(it) }
            }
        }
        return out
    }

    private companion object {
        const val ASSET = "file:///android_asset/sample"

        val LIVE_CATEGORIES = listOf(
            IptvCategory("sample-live-1", "SAMPLE · رياضة Sports"),
            IptvCategory("sample-live-2", "SAMPLE · أخبار News"),
            IptvCategory("sample-live-3", "SAMPLE · أطفال Kids"),
        )

        val CHANNELS = listOf(
            IptvChannel("sample-ch-1", "SAMPLE · سبورت 1", "$ASSET/logo1.png", "sample-live-1", num = 1),
            IptvChannel("sample-ch-2", "SAMPLE · سبورت 2", "$ASSET/logo2.png", "sample-live-1", num = 2),
            IptvChannel("sample-ch-3", "SAMPLE · نيوز", "$ASSET/logo3.png", "sample-live-2", num = 3),
            IptvChannel("sample-ch-4", "SAMPLE · وثائقي", "$ASSET/logo4.png", "sample-live-2", num = 4),
            IptvChannel("sample-ch-5", "SAMPLE · كيدز", "$ASSET/logo5.png", "sample-live-3", num = 5),
            IptvChannel("sample-ch-6", "SAMPLE · ميوزك", "$ASSET/logo6.png", "sample-live-3", num = 6),
        )

        val MOVIE_CATEGORIES = listOf(
            IptvCategory("sample-mov-1", "SAMPLE · أكشن Action"),
            IptvCategory("sample-mov-2", "SAMPLE · كوميدي Comedy"),
        )

        val MOVIES: List<IptvMovie> = run {
            val now = System.currentTimeMillis() / 1000
            listOf(
                IptvMovie("sample-movie-1", "SAMPLE · فيلم المغامرة", "$ASSET/poster1.png", "sample-mov-1", "mp4", addedUnixSeconds = now - 2 * 86_400),
                IptvMovie("sample-movie-2", "SAMPLE · السباق الكبير", "$ASSET/poster2.png", "sample-mov-1", "mp4", addedUnixSeconds = now - 5 * 86_400),
                IptvMovie("sample-movie-3", "SAMPLE · الليلة الأخيرة", "$ASSET/poster3.png", "sample-mov-1", "mp4", addedUnixSeconds = now - 9 * 86_400),
                IptvMovie("sample-movie-4", "SAMPLE · ضحك ولعب", "$ASSET/poster4.png", "sample-mov-2", "mp4", addedUnixSeconds = now - 1 * 86_400),
                IptvMovie("sample-movie-5", "SAMPLE · العائلة", "$ASSET/poster5.png", "sample-mov-2", "mp4", addedUnixSeconds = now - 12 * 86_400),
                IptvMovie("sample-movie-6", "SAMPLE · الصديقان", "$ASSET/poster6.png", "sample-mov-2", "mp4", addedUnixSeconds = now - 20 * 86_400),
            )
        }

        val SERIES_CATEGORIES = listOf(
            IptvCategory("sample-ser-1", "SAMPLE · دراما Drama"),
        )

        val SERIES = listOf(
            IptvSeries("sample-series-1", "SAMPLE · مسلسل المدينة", "$ASSET/cover1.png", "Sample series plot.", "sample-ser-1", releaseDate = "2024"),
            IptvSeries("sample-series-2", "SAMPLE · مسلسل البحر", "$ASSET/cover2.png", "Sample series plot.", "sample-ser-1", releaseDate = "2023"),
            IptvSeries("sample-series-3", "SAMPLE · مسلسل الجبل", "$ASSET/cover3.png", "Sample series plot.", "sample-ser-1", releaseDate = "2024"),
            IptvSeries("sample-series-4", "SAMPLE · مسلسل الصحراء", "$ASSET/cover4.png", "Sample series plot.", "sample-ser-1", releaseDate = "2022"),
        )
    }
}
