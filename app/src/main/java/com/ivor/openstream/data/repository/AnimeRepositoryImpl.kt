package com.ivor.openstream.data.repository

import android.content.SharedPreferences
import android.net.Uri
import com.ivor.openstream.data.remote.CinemetaApi
import com.ivor.openstream.data.remote.model.*
import com.ivor.openstream.data.settings.AppSettingsStore
import com.ivor.openstream.data.streaming.IdMappingService
import com.ivor.openstream.domain.repository.AnimeRepository
import com.ivor.openstream.domain.model.AnimeCatalog
import com.ivor.openstream.domain.model.BrowseGenre
import com.ivor.openstream.domain.model.StreamingService
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.time.LocalDate
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Named
import com.ivor.openstream.di.NetworkModule

/**
 * IMDb-backed Cinemeta adapter. Cinemeta supplies catalog and metadata without credentials.
 * Where Cinemeta provides a Movie Database ID we retain it for local progress/list compatibility;
 * otherwise we use the numeric IMDb suffix and persist the IMDb lookup.
 */
class AnimeRepositoryImpl @Inject constructor(
    private val api: CinemetaApi,
    @Named(NetworkModule.FRESH_CINEMETA) private val freshApi: CinemetaApi,
    private val sharedPreferences: SharedPreferences,
    private val json: Json,
    private val kids: KidsContentFilter,
    private val appSettings: AppSettingsStore,
    private val idMappingService: IdMappingService
) : AnimeRepository {

    private val historyKey = "watch_history_list"
    private val catalogCache = ConcurrentHashMap<String, CachedCatalog>()

    override suspend fun getPopularAnime(page: Int): Result<List<AnimeDto>> =
        runCatching { loadCatalog("series", "top", page).map { it.toAnimeDto("tv") } }

    override suspend fun getTrendingAnime(timeWindow: String, page: Int): Result<List<AnimeDto>> =
        runCatching {
            val movies = loadCatalog("movie", "top", page).map { it.toAnimeDto("movie") }
            val series = loadCatalog("series", "top", page).map { it.toAnimeDto("tv") }
            (movies + series).sortedByDescending { it.popularity ?: 0.0 }
        }

    override suspend fun getTopRatedAnime(page: Int): Result<List<AnimeDto>> =
        runCatching { loadCatalog("series", "imdbRating", page).map { it.toAnimeDto("tv") } }

    override suspend fun getAiringTodayAnime(page: Int): Result<List<AnimeDto>> =
        runCatching {
            loadCatalog("series", "year", page, genre = LocalDate.now().year.toString())
                .map { it.toAnimeDto("tv") }
                .sortedByDescending { it.date }
        }

    override suspend fun getCatalog(catalog: AnimeCatalog, forceRefresh: Boolean): Result<List<AnimeDto>> {
        val key = (if (kids.isActive) "kids_" else "") + catalog.name
        val cached = catalogCache[key]
        val age = cached?.let { System.currentTimeMillis() - it.savedAt }
        if (!forceRefresh && age != null && age in 0L until CATALOG_TTL_MS) return Result.success(cached.items)

        return runCatching {
            val items = when (catalog) {
                AnimeCatalog.TRENDING -> (
                    loadCatalog("movie", "top", fresh = forceRefresh).map { it.toAnimeDto("movie") } +
                        loadCatalog("series", "top", fresh = forceRefresh).map { it.toAnimeDto("tv") }
                    ).sortedByDescending { it.popularity ?: 0.0 }
                AnimeCatalog.NEW_EPISODES -> loadCatalog(
                    "series", "year", genre = LocalDate.now().year.toString(), fresh = forceRefresh
                ).map { it.toAnimeDto("tv") }.sortedByDescending { it.date }
                AnimeCatalog.POPULAR_MOVIES -> loadCatalog("movie", "top", fresh = forceRefresh).map { it.toAnimeDto("movie") }
                AnimeCatalog.POPULAR_SERIES -> loadCatalog("series", "top", fresh = forceRefresh).map { it.toAnimeDto("tv") }
                AnimeCatalog.TOP_RATED_MOVIES -> loadCatalog("movie", "imdbRating", fresh = forceRefresh).map { it.toAnimeDto("movie") }
                AnimeCatalog.TRENDING_ANIME,
                AnimeCatalog.RECENT_ANIME_EPISODES -> loadCatalog("series", "top", genre = "Animation", fresh = forceRefresh)
                    .map { it.toAnimeDto("tv") }
                AnimeCatalog.ANIME_MOVIES -> loadCatalog("movie", "top", genre = "Animation", fresh = forceRefresh)
                    .map { it.toAnimeDto("movie") }
            }
            kids.filter(items.filter { it.posterPath != null }.distinctBy { it.id to it.mediaType })
        }.onSuccess { items ->
            catalogCache[key] = CachedCatalog(System.currentTimeMillis(), items)
            if (sharedPreferences.contains("catalog_cache_$key")) {
                sharedPreferences.edit().remove("catalog_cache_$key").apply()
            }
        }.recoverCatching { error ->
            (cached ?: readLegacyCatalog("catalog_cache_$key"))?.items ?: throw error
        }
    }

    /**
     * Cinemeta has no streaming-provider availability endpoint. Return no results rather than
     * pretending that a title is included with a subscription when that cannot be verified.
     */
    override suspend fun getServiceCatalog(
        service: StreamingService,
        forceRefresh: Boolean
    ): Result<List<AnimeDto>> = Result.success(emptyList())

    override fun clearCachedCatalogs() {
        catalogCache.clear()
    }

    override suspend fun discoverByGenre(genre: BrowseGenre, page: Int): Result<List<AnimeDto>> =
        runCatching {
            val genreName = when (genre) {
                BrowseGenre.SCI_FI -> "Sci-Fi"
                BrowseGenre.ANIME, BrowseGenre.ANIMATION -> "Animation"
                else -> genre.label
            }
            val movieItems = loadCatalog("movie", "top", page, genre = genreName)
                .map { it.toAnimeDto("movie") }
            val seriesItems = loadCatalog("series", "top", page, genre = genreName)
                .map { it.toAnimeDto("tv") }
            kids.filter((movieItems + seriesItems).sortedByDescending { it.popularity ?: 0.0 })
        }

    override suspend fun searchAnime(
        query: String,
        page: Int,
        mediaType: String,
        sortBy: String
    ): Result<List<AnimeDto>> = runCatching {
        require(query.isNotBlank()) { "Search query cannot be blank" }
        val types = when (mediaType) {
            "tv", "series" -> listOf("series")
            "movie" -> listOf("movie")
            else -> listOf("movie", "series")
        }
        val results = types.flatMap { type ->
            loadCatalog(type, "top", page, search = query.trim()).map {
                it.toAnimeDto(if (type == "movie") "movie" else "tv")
            }
        }
        val sorted = when (sortBy) {
            "vote_average.desc", "rating.desc" -> results.sortedByDescending { it.voteAverage ?: 0.0 }
            "release_date.desc", "first_air_date.desc" -> results.sortedByDescending { it.date }
            else -> results.sortedByDescending { it.popularity ?: 0.0 }
        }
        kids.filter(sorted)
    }

    override suspend fun getAnimeDetails(id: Int): Result<AnimeDetailsDto> =
        getMediaDetails(id, "tv")

    override suspend fun getMovieDetails(id: Int): Result<AnimeDetailsDto> =
        getMediaDetails(id, "movie")

    override suspend fun getMediaDetails(
        id: Int,
        mediaType: String,
        fresh: Boolean
    ): Result<AnimeDetailsDto> = runCatching {
        val type = if (mediaType == "movie") "movie" else "series"
        val imdbId = idMappingService.resolveImdbId(id, type) ?: imdbIdFromLocalId(id)
        val client = if (fresh) freshApi else api
        val meta = client.meta(type, imdbId).meta
            ?: error("Cinemeta não encontrou os detalhes de $imdbId")
        idMappingService.remember(type, id, meta.imdbId?.takeIf { it.startsWith("tt") } ?: meta.id)
        meta.toDetails(type, id)
    }

    override suspend fun getSeasonDetails(
        animeId: Int,
        seasonNumber: Int,
        fresh: Boolean
    ): Result<SeasonDetailsDto> = runCatching {
        val imdbId = idMappingService.resolveImdbId(animeId, "series") ?: imdbIdFromLocalId(animeId)
        val client = if (fresh) freshApi else api
        val meta = client.meta("series", imdbId).meta
            ?: error("Série não encontrada no Cinemeta")
        idMappingService.remember("series", animeId, meta.imdbId?.takeIf { it.startsWith("tt") } ?: meta.id)
        val episodes = meta.videos.filter { (it.season ?: 1) == seasonNumber }
            .sortedBy { it.episode ?: Int.MAX_VALUE }
            .mapIndexed { index, video -> video.toEpisode(animeId, seasonNumber, index + 1) }
        SeasonDetailsDto(
            _id = "$imdbId:$seasonNumber",
            airDate = episodes.firstOrNull()?.airDate,
            episodes = episodes,
            name = "Season $seasonNumber",
            overview = "",
            id = animeId,
            posterPath = meta.poster,
            seasonNumber = seasonNumber
        )
    }

    override suspend fun addToWatchHistory(anime: AnimeDto) {
        if (appSettings.current.pauseWatchHistory) return
        val history = getWatchHistory().toMutableList()
        history.removeIf { it.id == anime.id }
        history.add(0, anime)
        if (history.size > 50) history.removeAt(history.lastIndex)
        sharedPreferences.edit().putString(historyKey, json.encodeToString(history)).apply()
    }

    override suspend fun getWatchHistory(): List<AnimeDto> {
        val value = sharedPreferences.getString(historyKey, null) ?: return emptyList()
        return runCatching { json.decodeFromString<List<AnimeDto>>(value) }.getOrDefault(emptyList())
    }

    override suspend fun clearWatchHistory() {
        sharedPreferences.edit().remove(historyKey).apply()
    }

    private suspend fun loadCatalog(
        type: String,
        catalog: String,
        page: Int = 1,
        search: String? = null,
        genre: String? = null,
        fresh: Boolean = false
    ): List<CinemetaMetaDto> {
        val extras = buildList {
            search?.takeIf { it.isNotBlank() }?.let { add("search=${Uri.encode(it)}") }
            genre?.takeIf { it.isNotBlank() }?.let { add("genre=${Uri.encode(it)}") }
            if (page > 1) add("skip=${(page - 1) * PAGE_SIZE}")
        }
        val suffix = if (extras.isEmpty()) "" else "/" + extras.joinToString("/")
        val client = if (fresh) freshApi else api
        val metas = client.catalog("$BASE_URL/catalog/$type/$catalog$suffix.json").metas
        metas.forEach { item ->
            val imdbId = item.imdbId?.takeIf { it.startsWith("tt") } ?: item.id
            val localId = item.movieDbId ?: localIdFromImdbId(imdbId)
            idMappingService.remember(type, localId, imdbId)
        }
        return metas
    }

    private fun readLegacyCatalog(key: String): CachedCatalog? = runCatching {
        sharedPreferences.getString(key, null)?.let { json.decodeFromString<CachedCatalog>(it) }
    }.getOrNull()

    @kotlinx.serialization.Serializable
    private data class CachedCatalog(val savedAt: Long, val items: List<AnimeDto>)

    private companion object {
        const val BASE_URL = "https://v3-cinemeta.strem.io"
        const val PAGE_SIZE = 100
        const val CATALOG_TTL_MS = 3 * 60 * 60 * 1000L
    }
}

private fun imdbIdFromLocalId(id: Int): String = "tt" + id.toString().padStart(7, '0')

private fun localIdFromImdbId(id: String): Int =
    id.removePrefix("tt").toIntOrNull() ?: id.hashCode().let { if (it == Int.MIN_VALUE) 0 else kotlin.math.abs(it) }

private fun dateFromMeta(released: String?, year: String?, releaseInfo: String?): String {
    val raw = released?.take(10)?.takeIf { it.length >= 4 }
        ?: year?.take(4)
        ?: releaseInfo?.take(4)
        ?: return ""
    return if (raw.length == 4) "$raw-01-01" else raw
}

private fun parseRuntime(value: String?): Int? =
    Regex("(\\d+)").find(value.orEmpty())?.value?.toIntOrNull()

private val GENRE_IDS = mapOf(
    "Action" to 28, "Adventure" to 12, "Animation" to 16, "Comedy" to 35,
    "Crime" to 80, "Documentary" to 99, "Drama" to 18, "Family" to 10751,
    "Fantasy" to 14, "History" to 36, "Horror" to 27, "Music" to 10402,
    "Mystery" to 9648, "Romance" to 10749, "Sci-Fi" to 878, "Sport" to SPORTS_GENRE_ID,
    "Thriller" to 53, "War" to 10752, "Western" to 37
).filterValues { it > 0 }

private const val SPORTS_GENRE_ID = 0

private fun CinemetaMetaDto.toAnimeDto(mediaType: String): AnimeDto {
    val genres = (genres.ifEmpty { genre }).mapNotNull { GENRE_IDS[it] }
    val rating = imdbRating?.toDoubleOrNull()
    return AnimeDto(
        id = movieDbId ?: localIdFromImdbId(id),
        imdbId = imdbId?.takeIf { it.startsWith("tt") } ?: id,
        tvName = name.takeIf { mediaType == "tv" },
        movieTitle = name.takeIf { mediaType == "movie" },
        overview = description ?: overview,
        posterPath = poster,
        backdropPath = background,
        firstAirDate = dateFromMeta(released, year, releaseInfo).takeIf { mediaType == "tv" },
        releaseDate = dateFromMeta(released, year, releaseInfo).takeIf { mediaType == "movie" },
        voteAverage = rating,
        genreIds = genres,
        mediaType = mediaType,
        originalLanguage = null,
        popularity = popularity ?: popularities["moviedb"] ?: popularities["stremio"],
        adult = false
    )
}

private fun CinemetaMetaDto.toDetails(type: String, localId: Int): AnimeDetailsDto {
    val mediaType = if (type == "movie") "movie" else "tv"
    val canonicalImdbId = imdbId?.takeIf { it.startsWith("tt") } ?: id
    val idValue = localId
    val date = dateFromMeta(released, year, releaseInfo)
    val episodes = videos.sortedWith(compareBy<CinemetaVideoDto> { it.season ?: 1 }.thenBy { it.episode ?: 0 })
    val seasons = if (mediaType == "tv") episodes.groupBy { it.season ?: 1 }.map { (season, items) ->
        SeasonDto(
            id = "$id:$season".hashCode(),
            name = "Season $season",
            overview = "",
            posterPath = poster,
            seasonNumber = season,
            episodeCount = items.size,
            airDate = items.firstOrNull()?.let { dateFromMeta(it.released ?: it.firstAired, null, null) }
        )
    }.sortedBy { it.seasonNumber } else emptyList()
    val futureEpisode = episodes.firstOrNull {
        val releaseDate = dateFromMeta(it.released ?: it.firstAired, null, null)
        releaseDate.isNotBlank() && runCatching { LocalDate.parse(releaseDate).isAfter(LocalDate.now()) }.getOrDefault(false)
    }
    val lastEpisode = episodes.lastOrNull {
        val releaseDate = dateFromMeta(it.released ?: it.firstAired, null, null)
        releaseDate.isNotBlank() && runCatching { !LocalDate.parse(releaseDate).isAfter(LocalDate.now()) }.getOrDefault(false)
    }
    val trailerIds = (trailerStreams.mapNotNull { it.ytId } + trailers.mapNotNull { it.source }).distinct()
    return AnimeDetailsDto(
        id = idValue,
        imdbId = canonicalImdbId,
        tvName = name.takeIf { mediaType == "tv" },
        movieTitle = name.takeIf { mediaType == "movie" },
        overview = description ?: overview ?: "",
        posterPath = poster,
        backdropPath = background,
        firstAirDate = date.takeIf { mediaType == "tv" },
        releaseDate = date.takeIf { mediaType == "movie" },
        voteAverage = imdbRating?.toDoubleOrNull() ?: 0.0,
        numberOfSeasons = seasons.size.takeIf { mediaType == "tv" },
        numberOfEpisodes = episodes.size.takeIf { mediaType == "tv" },
        seasons = seasons,
        runtime = parseRuntime(runtime).takeIf { mediaType == "movie" },
        status = if (mediaType == "tv") if (futureEpisode != null) "Returning Series" else "Ended" else null,
        genres = (genres.ifEmpty { genre }).map { GenreDto(GENRE_IDS[it] ?: 0, it) },
        videos = VideoResponseDto(trailerIds.mapIndexed { index, key ->
            VideoDto(id = "$id-trailer-$index", key = key, name = name, site = "YouTube", type = "Trailer")
        }),
        originalName = name.takeIf { mediaType == "tv" },
        originalTitle = name.takeIf { mediaType == "movie" },
        episodeRunTime = parseRuntime(runtime)?.let(::listOf),
        nextEpisodeToAir = futureEpisode?.toAiringEpisode(),
        lastEpisodeToAir = lastEpisode?.toAiringEpisode(),
        credits = CreditsDto(cast.mapIndexed { index, person ->
            CastDto(id = person.hashCode(), name = person)
        }),
        aggregateCredits = CreditsDto(cast.mapIndexed { index, person ->
            CastDto(id = person.hashCode(), name = person)
        })
    )
}

private fun CinemetaVideoDto.toAiringEpisode(): AiringEpisodeDto = AiringEpisodeDto(
    airDate = dateFromMeta(released ?: firstAired, null, null),
    episodeNumber = episode ?: 0,
    seasonNumber = season ?: 1,
    name = name ?: title
)

private fun CinemetaVideoDto.toEpisode(showId: Int, seasonNumber: Int, fallbackEpisode: Int): EpisodeDto {
    val episodeNumber = episode ?: fallbackEpisode
    val episodeId = id.ifBlank { "$showId:$seasonNumber:$episodeNumber" }
    return EpisodeDto(
        airDate = dateFromMeta(released ?: firstAired, null, null),
        episodeNumber = episodeNumber,
        id = episodeId.hashCode(),
        name = name ?: title ?: "Episode $episodeNumber",
        overview = overview ?: description ?: "",
        runtime = parseRuntime(runtime),
        seasonNumber = seasonNumber,
        showId = showId,
        stillPath = thumbnail,
        voteAverage = rating?.toDoubleOrNull() ?: 0.0
    )
}
