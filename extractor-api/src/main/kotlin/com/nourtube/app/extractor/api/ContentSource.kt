package com.nourtube.app.extractor.api

import com.nourtube.app.core.common.AppResult
import com.nourtube.app.core.model.Video

interface ContentSource {
    suspend fun fetchHome(): AppResult<List<Video>>
    suspend fun search(query: String): AppResult<List<Video>>
}
