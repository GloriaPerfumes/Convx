package com.music.innertube

import com.music.innertube.mappers.HomeMapper
import com.music.innertube.mappers.discoveryRequest
import com.music.innertube.models.response.BrowseResponse
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DiscoveryRequestTest {
    @Test fun keepsWorkingAccountResponse() = runBlocking {
        val requests = mutableListOf<Boolean>()
        val result = discoveryRequest("FEmusic_home", true, String::isNotEmpty) { publicOnly ->
            requests.add(publicOnly)
            "personalized"
        }
        assertEquals("personalized", result.getOrThrow())
        assertEquals(listOf(false), requests)
    }

    @Test fun emptyOrRejectedSessionUsesOnePublicRead() = runBlocking {
        for (id in listOf("FEmusic_home", "FEmusic_explore", "FEmusic_moods_and_genres")) {
            for (reject in listOf(false, true)) {
                val requests = mutableListOf<Boolean>()
                val result = discoveryRequest(id, true, String::isNotEmpty) { publicOnly ->
                    requests.add(publicOnly)
                    if (publicOnly) "public" else if (reject) error("session unavailable") else ""
                }
                assertEquals("public", result.getOrThrow())
                assertEquals(listOf(false, true), requests)
            }
        }
    }

    @Test fun slowAccountDoesNotBlockPublicRead() = runBlocking {
        val result = discoveryRequest("FEmusic_home", true, String::isNotEmpty, accountBudgetMs = 40L) {
            if (it) "public" else awaitCancellation()
        }
        assertEquals("public", result.getOrThrow())
    }

    @Test fun neverReplaysPrivateOrGuestFailures() = runBlocking {
        for ((id, signedIn) in listOf("FEmusic_liked_playlists" to true, "FEmusic_home" to false)) {
            val requests = mutableListOf<Boolean>()
            val result = discoveryRequest(id, signedIn, String::isNotEmpty) {
                requests.add(it)
                error("network unavailable")
            }
            assertTrue(result.isFailure)
            assertEquals(listOf(false), requests)
        }
    }

    @Test fun respectsCancellationAndRateLimit() = runBlocking {
        var attempts = 0
        val limited = discoveryRequest("FEmusic_explore", true, String::isNotEmpty) {
            attempts++
            throw InnerTubeRateLimitException(5000L)
        }
        assertTrue(limited.isFailure)
        assertEquals(1, attempts)
        try {
            discoveryRequest("FEmusic_explore", true, String::isNotEmpty) {
                attempts++
                throw CancellationException("left screen")
            }
            error("Cancellation was swallowed")
        } catch (_: CancellationException) {
            assertEquals(2, attempts)
        }
    }

    @Test fun failedPublicReadDoesNotBecomeAnEmptySuccess() = runBlocking {
        var attempts = 0
        val result = discoveryRequest("FEmusic_home", true, String::isNotEmpty) {
            attempts++
            ""
        }
        assertTrue(result.isFailure)
        assertEquals(2, attempts)
    }

    @Test fun findsSectionsBeyondAnEmptyFirstTab() {
        val json = Json { ignoreUnknownKeys = true; explicitNulls = false }
        val shelf = """{"contents":[{}]}"""
        val tabs = """{"tabs":[{"tabRenderer":{}},{"tabRenderer":{"content":{"sectionListRenderer":$shelf}}}]}"""
        for (contents in listOf(
            """{"singleColumnBrowseResultsRenderer":$tabs}""",
            """{"twoColumnBrowseResultsRenderer":$tabs}""",
            """{"sectionListRenderer":$shelf}""",
        )) {
            val parsed = json.decodeFromString<BrowseResponse>("""{"contents":$contents,"responseContext":{}}""")
            assertEquals(1, with(HomeMapper) { parsed.discoveryShelf()?.contents?.size })
        }
    }
}
