package com.ivor.openstream.data.repository

import com.ivor.openstream.data.remote.model.AnimeDto
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Cinemeta does not publish parental certification. Kids profiles therefore use a conservative
 * family-oriented genre allowlist instead of pretending an IMDb score is an age rating.
 * This is a coarse metadata filter, not a substitute for a certified content rating.
 */
@Singleton
class KidsContentFilter @Inject constructor(
    private val profiles: ProfileRepository
) {
    val isActive: Boolean get() = profiles.isKidsActive

    suspend fun filter(items: List<AnimeDto>, moviesPreFiltered: Boolean = false): List<AnimeDto> {
        if (!isActive) return items
        return items.filter { item ->
            item.adult != true && item.genreIds.orEmpty().any { it in FAMILY_GENRES }
        }
    }

    private companion object {
        val FAMILY_GENRES = setOf(16, 10751, 99)
    }
}
