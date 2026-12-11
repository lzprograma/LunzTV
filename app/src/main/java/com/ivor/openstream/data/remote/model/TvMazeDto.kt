package com.ivor.openstream.data.remote.model

import kotlinx.serialization.Serializable

@Serializable
data class TvMazeShowDto(
    val id: Int,
    val name: String,
    val summary: String? = null,
    val premiered: String? = null,
    val genres: List<String> = emptyList(),
    val rating: TvMazeRatingDto? = null,
    val image: TvMazeImageDto? = null
)

@Serializable
data class TvMazeRatingDto(val average: Double? = null)

@Serializable
data class TvMazeImageDto(val medium: String? = null, val original: String? = null)

@Serializable
data class TvMazeEpisodeDto(
    val id: Int,
    val name: String? = null,
    val airdate: String? = null,
    val show: TvMazeShowDto
)
