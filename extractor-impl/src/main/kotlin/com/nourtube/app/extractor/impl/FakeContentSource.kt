package com.nourtube.app.extractor.impl

import com.nourtube.app.core.common.AppResult
import com.nourtube.app.core.model.Video
import com.nourtube.app.extractor.api.ContentSource
import javax.inject.Inject

class FakeContentSource @Inject constructor() : ContentSource {

    override suspend fun fetchHome(): AppResult<List<Video>> = AppResult.Success(SAMPLE_VIDEOS)

    override suspend fun search(query: String): AppResult<List<Video>> = AppResult.Success(
        SAMPLE_VIDEOS.filter { it.title.contains(query, ignoreCase = true) },
    )

    companion object {
        val SAMPLE_VIDEOS = listOf(
            Video(
                id = "big-buck-bunny",
                title = "Big Buck Bunny",
                channelName = "Blender Foundation",
                thumbnailUrl = "",
                durationSeconds = 596,
            ),
            Video(
                id = "elephants-dream",
                title = "Elephants Dream",
                channelName = "Blender Foundation",
                thumbnailUrl = "",
                durationSeconds = 653,
            ),
            Video(
                id = "sintel",
                title = "Sintel",
                channelName = "Blender Foundation",
                thumbnailUrl = "",
                durationSeconds = 888,
            ),
        )
    }
}
