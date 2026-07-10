package com.nourtube.app.extractor.api

import com.nourtube.app.core.common.AppResult
import com.nourtube.app.core.model.ChannelContent
import com.nourtube.app.core.model.Video

interface ContentSource {
    suspend fun fetchHome(): AppResult<List<Video>>
    suspend fun fetchMusic(): AppResult<List<Video>>
    suspend fun search(query: String): AppResult<List<Video>>
    suspend fun fetchChannel(channelId: String): AppResult<ChannelContent>

    /**
     * Live "did you mean"-style query suggestions for [query], as shown while the user is still
     * typing (not yet a full search). A blank or very short (< 2 char) [query] returns
     * [AppResult.Success] with an empty list without making a network call -- there's nothing
     * useful to suggest from one character, and this avoids firing a request on every keystroke.
     */
    suspend fun searchSuggestions(query: String): AppResult<List<String>>
}
