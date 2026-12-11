package com.ivor.openstream.domain.model

/** The curated lists shown on Home: everything by default, with dedicated anime rows. */
enum class AnimeCatalog {
    /** Popular movies and series from Cinemeta's public feeds. */
    TRENDING,

    /** Series with new episodes airing this week. */
    NEW_EPISODES,

    POPULAR_MOVIES,
    POPULAR_SERIES,

    /** Highly rated films with enough votes to trust the score. */
    TOP_RATED_MOVIES,

    /** Trending series narrowed to Japanese animation. */
    TRENDING_ANIME,

    /** Anime series with an episode that aired in the last week. */
    RECENT_ANIME_EPISODES,

    ANIME_MOVIES
}
