package com.music.innertube.mappers

import com.music.innertube.InnerTube
import com.music.innertube.InnerTubeRateLimitException
import io.ktor.client.plugins.ResponseException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull

// Only public landing pages and genre tiles. Never replay library or account
// requests, arbitrary browse IDs, or a signed-in continuation as a guest.
private val publicShelves = setOf(
    "FEmusic_home", "FEmusic_explore", "FEmusic_new_releases",
    "FEmusic_new_releases_albums", "FEmusic_moods_and_genres",
    "FEmusic_moods_and_genres_category", "FEmusic_charts",
)

internal suspend fun <T : Any> InnerTube.discovery(
    id: String,
    usable: (T) -> Boolean,
    fetch: suspend (publicOnly: Boolean) -> T,
): Result<T> = discoveryRequest(
    id, useLoginForBrowse && !cookie.isNullOrBlank(), usable, fetch = fetch,
)

internal suspend fun <T : Any> discoveryRequest(
    id: String,
    personalized: Boolean,
    usable: (T) -> Boolean,
    accountBudgetMs: Long = 6_000L,
    fetch: suspend (publicOnly: Boolean) -> T,
): Result<T> {
    suspend fun attempt(publicOnly: Boolean, budget: Long): Result<T> = try {
        val page = withTimeoutOrNull(budget) { fetch(publicOnly) }
        when {
            page == null -> Result.failure(IllegalStateException("Discovery timed out"))
            !usable(page) -> Result.failure(IllegalStateException("No usable discovery shelves"))
            else -> Result.success(page)
        }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (failure: Exception) {
        Result.failure(failure)
    }

    if (id !in publicShelves) {
        return try {
            Result.success(fetch(false))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            Result.failure(failure)
        }
    }
    val first = attempt(false, if (personalized) accountBudgetMs else 18_000L)
    val failure = first.exceptionOrNull() ?: return first
    if (!personalized || failure is InnerTubeRateLimitException ||
        (failure is ResponseException && failure.response.status.value == 429)
    ) return first
    return attempt(true, 12_000L)
}
