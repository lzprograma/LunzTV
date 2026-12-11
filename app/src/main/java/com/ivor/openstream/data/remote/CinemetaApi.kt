package com.ivor.openstream.data.remote

import com.ivor.openstream.data.remote.model.CinemetaCatalogResponse
import com.ivor.openstream.data.remote.model.CinemetaMetaResponse
import retrofit2.http.GET
import retrofit2.http.Path
import retrofit2.http.Url

/** Public Stremio Cinemeta metadata service. No API key or account is required. */
interface CinemetaApi {
    @GET
    suspend fun catalog(@Url url: String): CinemetaCatalogResponse

    @GET("meta/{type}/{id}.json")
    suspend fun meta(
        @Path("type") type: String,
        @Path("id") imdbId: String
    ): CinemetaMetaResponse
}
