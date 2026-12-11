package com.ivor.openstream.data.remote.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class CinemetaCatalogResponse(@SerialName("metas") val metas: List<CinemetaMetaDto> = emptyList())

@Serializable
data class CinemetaMetaResponse(@SerialName("meta") val meta: CinemetaMetaDto? = null)

@Serializable
data class CinemetaMetaDto(
    val id: String = "",
    @SerialName("imdb_id") val imdbId: String? = null,
    @SerialName("moviedb_id") val movieDbId: Int? = null,
    val type: String = "",
    val name: String = "",
    val description: String? = null,
    val overview: String? = null,
    val poster: String? = null,
    val background: String? = null,
    val imdbRating: String? = null,
    val released: String? = null,
    val releaseInfo: String? = null,
    val year: String? = null,
    val runtime: String? = null,
    val genres: List<String> = emptyList(),
    val genre: List<String> = emptyList(),
    val cast: List<String> = emptyList(),
    val director: List<String> = emptyList(),
    val videos: List<CinemetaVideoDto> = emptyList(),
    val trailers: List<CinemetaTrailerDto> = emptyList(),
    val trailerStreams: List<CinemetaTrailerStreamDto> = emptyList(),
    val popularity: Double? = null,
    val popularities: Map<String, Double> = emptyMap()
)

@Serializable
data class CinemetaVideoDto(
    val id: String = "",
    val title: String? = null,
    val name: String? = null,
    val season: Int? = null,
    val episode: Int? = null,
    val released: String? = null,
    val firstAired: String? = null,
    val overview: String? = null,
    val description: String? = null,
    val thumbnail: String? = null,
    val runtime: String? = null,
    val rating: String? = null
)

@Serializable
data class CinemetaTrailerDto(val source: String? = null, val type: String? = null)

@Serializable
data class CinemetaTrailerStreamDto(val title: String? = null, val ytId: String? = null)
