package com.ivor.openstream.data.remote

import com.ivor.openstream.data.remote.model.TvMazeEpisodeDto
import com.ivor.openstream.data.remote.model.TvMazeShowDto
import retrofit2.http.GET
import retrofit2.http.Query

/** TVmaze discovers series; all app-facing and playback IDs are resolved to TMDB IDs. */
interface TvMazeApi {
    @GET("shows")
    suspend fun getShows(@Query("page") page: Int = 0): List<TvMazeShowDto>

    @GET("schedule")
    suspend fun getSchedule(
        @Query("country") country: String,
        @Query("date") date: String
    ): List<TvMazeEpisodeDto>
}
