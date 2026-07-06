package com.nourtube.app.extractor.api

import com.nourtube.app.core.common.AppResult
import com.nourtube.app.core.model.Stream

interface StreamResolver {
    suspend fun resolveStream(videoId: String): AppResult<Stream>
}
