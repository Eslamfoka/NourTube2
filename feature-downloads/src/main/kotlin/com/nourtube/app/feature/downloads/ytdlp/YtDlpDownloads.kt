package com.nourtube.app.feature.downloads.ytdlp

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.nourtube.app.feature.downloads.DownloadKind
import com.nourtube.app.feature.downloads.DownloadRegistry
import com.nourtube.app.ytdlp.AnalyzedMedia
import com.nourtube.app.ytdlp.QualityOption
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import java.util.UUID
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/** Starts a link download. An interface so the Analyze screen's ViewModel is testable without WorkManager. */
interface LinkDownloadQueue {
    fun enqueue(media: AnalyzedMedia, option: QualityOption): UUID
}

/** Starts yt-dlp downloads and records them in the unified Download Manager. */
@Singleton
class YtDlpDownloads @Inject constructor(
    @ApplicationContext private val context: Context,
    private val registry: DownloadRegistry,
) : LinkDownloadQueue {
    override fun enqueue(media: AnalyzedMedia, option: QualityOption): UUID {
        val audioOnly = option.kind == QualityOption.Kind.AUDIO
        val request = OneTimeWorkRequestBuilder<YtDlpDownloadWorker>()
            .setInputData(
                workDataOf(
                    YtDlpDownloadWorker.KEY_SOURCE_URL to media.sourceUrl,
                    YtDlpDownloadWorker.KEY_TITLE to media.title,
                    YtDlpDownloadWorker.KEY_FORMAT to option.formatSelector,
                    YtDlpDownloadWorker.KEY_AUDIO_ONLY to audioOnly,
                    YtDlpDownloadWorker.KEY_INFO_JSON to media.infoJsonPath,
                    YtDlpDownloadWorker.KEY_ESTIMATED_BYTES to (option.estimatedBytes ?: -1L),
                ),
            )
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .addTag(TAG)
            .build()
        WorkManager.getInstance(context).enqueue(request)
        val label = if (audioOnly) media.title else "${media.title} (${option.label})"
        registry.record(request.id, label, if (audioOnly) DownloadKind.AUDIO else DownloadKind.VIDEO)
        return request.id
    }

    companion object {
        const val TAG = "ytdlp-download"
    }
}

@Module
@InstallIn(SingletonComponent::class)
abstract class LinkDownloadModule {
    @Binds
    @Singleton
    abstract fun bindLinkDownloadQueue(impl: YtDlpDownloads): LinkDownloadQueue
}
