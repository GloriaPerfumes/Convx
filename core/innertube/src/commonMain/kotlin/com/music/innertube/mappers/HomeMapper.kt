package com.music.innertube.mappers

import com.music.innertube.InnerTube
import com.music.innertube.models.AlbumItem
import com.music.innertube.models.GridRenderer
import com.music.innertube.models.SectionListRenderer
import com.music.innertube.models.MusicCarouselShelfRenderer
import com.music.innertube.models.YouTubeClient.Companion.WEB_REMIX
import com.music.innertube.models.getContinuation
import com.music.innertube.models.response.BrowseResponse
import com.music.innertube.pages.BrowseResult
import com.music.innertube.pages.ExplorePage
import com.music.innertube.pages.HomePage
import com.music.innertube.pages.MoodAndGenres
import com.music.innertube.pages.NewReleaseAlbumPage
import com.music.innertube.pages.RelatedPage
import io.ktor.client.call.body

internal object HomeMapper {
    // Some accounts receive the populated tab after a placeholder, or a
    // two-column layout instead of the first single-column tab.
    internal fun BrowseResponse.discoveryShelf(): SectionListRenderer? {
        val page = contents ?: return null
        val shelves = page.singleColumnBrowseResultsRenderer?.tabs.orEmpty()
            .mapNotNull { it.tabRenderer.content?.sectionListRenderer } +
            listOfNotNull(page.sectionListRenderer) +
            page.twoColumnBrowseResultsRenderer?.tabs.orEmpty()
                .mapNotNull { it?.tabRenderer?.content?.sectionListRenderer } +
            listOfNotNull(page.twoColumnBrowseResultsRenderer?.secondaryContents?.sectionListRenderer)
        return shelves.firstOrNull { !it.contents.isNullOrEmpty() } ?: shelves.firstOrNull()
    }

    suspend fun home(innerTube: InnerTube, continuation: String?, params: String?, browseId: String): Result<HomePage> {
        if (continuation != null) return homeContinuation(innerTube, continuation)
        return innerTube.discovery<HomePage>(browseId, { page -> page.sections.any { it.items.isNotEmpty() } }) { publicOnly ->
            val response = innerTube.browse(WEB_REMIX, browseId = browseId, params = params, publicOnly = publicOnly)
                .body<BrowseResponse>()
            val sectionListRender = response.discoveryShelf()
            val next = sectionListRender?.continuations?.getContinuation()
            val sections = sectionListRender?.contents.orEmpty()
                .mapNotNull(HomePage.Section::fromSectionListContent)
            val chips = sectionListRender?.header?.chipCloudRenderer?.chips?.mapNotNull { HomePage.Chip.fromChipCloudChipRenderer(it) }
            HomePage(chips, sections, next, response.background?.musicThumbnailRenderer?.getThumbnailUrl(), publicOnly)
        }
    }

    suspend fun homeContinuation(innerTube: InnerTube, continuation: String, publicOnly: Boolean = false): Result<HomePage> = runCatching {
        val response = innerTube.browse(WEB_REMIX, continuation = continuation, publicOnly = publicOnly).body<BrowseResponse>()
        val continuation =
            response.continuationContents?.sectionListContinuation?.continuations?.getContinuation()
        HomePage(
            null,
            response.continuationContents?.sectionListContinuation?.contents
                ?.mapNotNull(HomePage.Section::fromSectionListContent)
                .orEmpty(),
            continuation,
            publicOnly = publicOnly,
        )
    }

    suspend fun explore(innerTube: InnerTube): Result<ExplorePage> = innerTube.discovery<ExplorePage>(
        "FEmusic_explore", { it.newReleaseAlbums.isNotEmpty() || it.moodAndGenres.isNotEmpty() },
    ) { publicOnly ->
        val response = innerTube.browse(WEB_REMIX, browseId = "FEmusic_explore", publicOnly = publicOnly).body<BrowseResponse>()
        val shelves = response.discoveryShelf()?.contents
        ExplorePage(
            newReleaseAlbums = shelves?.find {
                it.musicCarouselShelfRenderer?.header?.musicCarouselShelfBasicHeaderRenderer?.moreContentButton?.buttonRenderer?.navigationEndpoint?.browseEndpoint?.browseId == "FEmusic_new_releases_albums"
            }?.musicCarouselShelfRenderer?.contents
                ?.mapNotNull { it.musicTwoRowItemRenderer }
                ?.mapNotNull(NewReleaseAlbumPage::fromMusicTwoRowItemRenderer).orEmpty(),
            moodAndGenres = shelves?.find {
                it.musicCarouselShelfRenderer?.header?.musicCarouselShelfBasicHeaderRenderer?.moreContentButton?.buttonRenderer?.navigationEndpoint?.browseEndpoint?.browseId == "FEmusic_moods_and_genres"
            }?.musicCarouselShelfRenderer?.contents
                ?.mapNotNull { it.musicNavigationButtonRenderer }
                ?.mapNotNull(MoodAndGenres.Companion::fromMusicNavigationButtonRenderer)
                .orEmpty()
        )
    }

    suspend fun newReleaseAlbums(innerTube: InnerTube): Result<List<AlbumItem>> = innerTube.discovery<List<AlbumItem>>(
        "FEmusic_new_releases_albums", { it.isNotEmpty() },
    ) { publicOnly ->
        val response = innerTube.browse(WEB_REMIX, browseId = "FEmusic_new_releases_albums", publicOnly = publicOnly).body<BrowseResponse>()
        response.discoveryShelf()?.contents?.firstOrNull()?.gridRenderer?.items
            ?.mapNotNull { it.musicTwoRowItemRenderer }
            ?.mapNotNull(NewReleaseAlbumPage::fromMusicTwoRowItemRenderer)
            .orEmpty()
    }

    suspend fun moodAndGenres(innerTube: InnerTube): Result<List<MoodAndGenres>> = innerTube.discovery<List<MoodAndGenres>>(
        "FEmusic_moods_and_genres", { sections -> sections.any { it.items.isNotEmpty() } },
    ) { publicOnly ->
        val response = innerTube.browse(WEB_REMIX, browseId = "FEmusic_moods_and_genres", publicOnly = publicOnly).body<BrowseResponse>()
        response.discoveryShelf()?.contents.orEmpty()
            .mapNotNull(MoodAndGenres.Companion::fromSectionListRendererContent)
    }

    suspend fun browse(innerTube: InnerTube, browseId: String, params: String?): Result<BrowseResult> = innerTube.discovery<BrowseResult>(
        browseId, { result -> result.items.any { it.items.isNotEmpty() } },
    ) { publicOnly ->
        val response = innerTube.browse(WEB_REMIX, browseId = browseId, params = params, publicOnly = publicOnly).body<BrowseResponse>()
        BrowseResult(
            title = response.header?.musicHeaderRenderer?.title?.runs?.firstOrNull()?.text,
            items = response.discoveryShelf()?.contents?.mapNotNull { content ->
                when {
                    content.gridRenderer != null -> {
                        BrowseResult.Item(
                            title = content.gridRenderer.header?.gridHeaderRenderer?.title?.runs?.firstOrNull()?.text,
                            items = content.gridRenderer.items
                                .mapNotNull(GridRenderer.Item::musicTwoRowItemRenderer)
                                .mapNotNull(RelatedPage.Companion::fromMusicTwoRowItemRenderer)
                        )
                    }

                    content.musicCarouselShelfRenderer != null -> {
                        BrowseResult.Item(
                            title = content.musicCarouselShelfRenderer.header?.musicCarouselShelfBasicHeaderRenderer?.title?.runs?.firstOrNull()?.text,
                            items = content.musicCarouselShelfRenderer.contents
                                .mapNotNull(MusicCarouselShelfRenderer.Content::musicTwoRowItemRenderer)
                                .mapNotNull(RelatedPage.Companion::fromMusicTwoRowItemRenderer)
                        )
                    }

                    else -> null
                }
            }.orEmpty()
        )
    }
}
