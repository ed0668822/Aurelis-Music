// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.data.innertube

import com.music.aurelis.data.model.SearchResult
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ArtistMetadataParsingTest {

    private fun json(text: String): JsonObject = Json.parseToJsonElement(text).jsonObject

    @Test
    fun artistFromSubtitle_handlesMultilingualTokensAndNumericArtistNames() {
        assertEquals("Bad Bunny", InnertubeParser.artistFromSubtitle("Canción • Bad Bunny • 12 M de reproducciones"))
        assertEquals("Rosalía", InnertubeParser.artistFromSubtitle("Sencillo · Rosalía · 2026 · 1:04:30"))
        assertEquals("Daft Punk", InnertubeParser.artistFromSubtitle("Vídeo • Daft Punk • 245 mil visualizaciones"))
        assertEquals("21 Savage", InnertubeParser.artistFromSubtitle("Song • 21 Savage • 3:12"))
        assertEquals("50 Cent", InnertubeParser.artistFromSubtitle("Song • 50 Cent • 4:01"))
        assertEquals("30 Seconds to Mars", InnertubeParser.artistFromSubtitle("Song • 30 Seconds to Mars • 3:50"))
        assertEquals("", InnertubeParser.artistFromSubtitle("Canción • 3:45"))
        assertEquals("", InnertubeParser.artistFromSubtitle("Song • 2026 • 1:02:15"))
    }

    @Test
    fun parseHome_trendingForYouTwoRowItemPreservesStructuredArtistAndUserChannel() {
        val response = json(
            """
            {
              "contents": { "singleColumnBrowseResultsRenderer": { "tabs": [ { "tabRenderer": {
                "content": { "sectionListRenderer": { "contents": [
                  { "musicCarouselShelfRenderer": {
                    "header": { "musicCarouselShelfBasicHeaderRenderer": {
                      "title": { "runs": [ { "text": "Trending songs for you" } ] }
                    } },
                    "contents": [
                      { "musicTwoRowItemRenderer": {
                        "title": { "runs": [ { "text": "MONACO" } ] },
                        "subtitle": { "runs": [
                          { "text": "Canción • " },
                          { "text": "Bad Bunny", "navigationEndpoint": { "browseEndpoint": {
                            "browseId": "UC_BAD_BUNNY",
                            "browseEndpointContextSupportedConfigs": {
                              "browseEndpointContextMusicConfig": { "pageType": "MUSIC_PAGE_TYPE_ARTIST" }
                            }
                          } } },
                          { "text": " · " },
                          { "text": "nadie sabe", "navigationEndpoint": { "browseEndpoint": {
                            "browseId": "MPRE_NADIE",
                            "browseEndpointContextSupportedConfigs": {
                              "browseEndpointContextMusicConfig": { "pageType": "MUSIC_PAGE_TYPE_ALBUM" }
                            }
                          } } },
                          { "text": " • 4:27" }
                        ] },
                        "navigationEndpoint": { "watchEndpoint": { "videoId": "vid_monaco" } }
                      } },
                      { "musicTwoRowItemRenderer": {
                        "title": { "runs": [ { "text": "Indie Cut" } ] },
                        "subtitle": { "runs": [
                          { "text": "Canción · " },
                          { "text": "Indie Label", "navigationEndpoint": { "browseEndpoint": {
                            "browseId": "UC_INDIE",
                            "browseEndpointContextSupportedConfigs": {
                              "browseEndpointContextMusicConfig": { "pageType": "MUSIC_PAGE_TYPE_USER_CHANNEL" }
                            }
                          } } }
                        ] },
                        "navigationEndpoint": { "watchEndpoint": { "videoId": "vid_indie" } }
                      } }
                    ]
                  } }
                ] } }
              } } ] } }
            }
            """,
        )

        val shelf = InnertubeParser.parseHome(response).single()
        assertEquals("Trending songs for you", shelf.title)
        assertEquals(2, shelf.items.size)

        val first = shelf.items[0]
        assertEquals("Bad Bunny", first.artist)
        assertEquals("UC_BAD_BUNNY", first.artistId)
        assertEquals("nadie sabe", first.albumName)
        assertEquals("MPRE_NADIE", first.albumId)
        assertEquals("4:27", first.durationText)

        val firstSong = InnertubeParser.songFromShelfItem(first)
        assertNotNull(firstSong)
        assertEquals("Bad Bunny", firstSong.artist)
        assertEquals("UC_BAD_BUNNY", firstSong.artistId)
        assertEquals("nadie sabe", firstSong.albumName)

        val second = shelf.items[1]
        assertEquals("Indie Label", second.artist)
        assertEquals("UC_INDIE", second.artistId)
    }

    @Test
    fun parseResponsiveListItem_scansThirdFlexColumnAndSupportsEmbeddedBullets() {
        val response = json(
            """
            {
              "contents": { "tabbedSearchResultsRenderer": { "tabs": [ { "tabRenderer": {
                "content": { "sectionListRenderer": { "contents": [
                  { "musicShelfRenderer": {
                    "contents": [
                      { "musicResponsiveListItemRenderer": {
                        "playlistItemData": { "videoId": "vid_three_col" },
                        "flexColumns": [
                          { "musicResponsiveListItemFlexColumnRenderer": {
                            "text": { "runs": [ { "text": "Midnight Sun" } ] }
                          } },
                          { "musicResponsiveListItemFlexColumnRenderer": {
                            "text": { "runs": [ { "text": "Canción • 12 M de reproducciones" } ] }
                          } },
                          { "musicResponsiveListItemFlexColumnRenderer": {
                            "text": { "runs": [
                              { "text": "Aurora", "navigationEndpoint": { "browseEndpoint": {
                                "browseId": "UC_AURORA",
                                "browseEndpointContextSupportedConfigs": {
                                  "browseEndpointContextMusicConfig": { "pageType": "MUSIC_PAGE_TYPE_ARTIST" }
                                }
                              } } },
                              { "text": " & " },
                              { "text": "Guest Vocal" },
                              { "text": " · 1:05:10" }
                            ] }
                          } }
                        ]
                      } }
                    ]
                  } }
                ] } }
              } } ] } }
            }
            """,
        )

        val song = InnertubeParser.parseSearchPage(response)
            .rows.filterIsInstance<SearchResult.Track>().single().song
        assertEquals("Aurora, Guest Vocal", song.artist)
        assertEquals("UC_AURORA", song.artistId)
        assertEquals("1:05:10", song.durationText)
        assertEquals(1, song.artists.size)
        assertEquals("Aurora", song.artists[0].name)
        assertEquals("UC_AURORA", song.artists[0].browseId)
    }

    @Test
    fun parseSearchPage_doesNotMisparseRejectedVideoAlbumAsTrack() {
        val response = json(
            """
            {
              "contents": { "tabbedSearchResultsRenderer": { "tabs": [ { "tabRenderer": {
                "content": { "sectionListRenderer": { "contents": [
                  { "musicShelfRenderer": {
                    "contents": [
                      { "musicResponsiveListItemRenderer": {
                        "navigationEndpoint": { "browseEndpoint": {
                          "browseId": "MPRE_VIDEO_COMP",
                          "browseEndpointContextSupportedConfigs": {
                            "browseEndpointContextMusicConfig": { "pageType": "MUSIC_PAGE_TYPE_ALBUM" }
                          }
                        } },
                        "overlay": { "musicItemThumbnailOverlayRenderer": { "content": {
                          "musicPlayButtonRenderer": { "playNavigationEndpoint": {
                            "watchEndpoint": { "videoId": "should_not_be_track" }
                          } }
                        } } },
                        "flexColumns": [
                          { "musicResponsiveListItemFlexColumnRenderer": {
                            "text": { "runs": [ { "text": "Daily Top Music Videos" } ] }
                          } },
                          { "musicResponsiveListItemFlexColumnRenderer": {
                            "text": { "runs": [ { "text": "Album • 50 videos" } ] }
                          } }
                        ]
                      } }
                    ]
                  } }
                ] } }
              } } ] } }
            }
            """,
        )

        val rows = InnertubeParser.parseSearchPage(response).rows
        assertTrue(rows.isEmpty())
    }

    @Test
    fun parseWatchQueue_usesShortBylineFallbackAndMusicVideoType() {
        val response = json(
            """
            {
              "contents": { "playlistPanelRenderer": { "contents": [
                { "playlistPanelVideoRenderer": {
                  "videoId": "vid_atv",
                  "title": { "runs": [ { "text": "Track ATV" } ] },
                  "shortBylineText": { "runs": [
                    { "text": "Feid", "navigationEndpoint": { "browseEndpoint": {
                      "browseId": "UC_FEID",
                      "browseEndpointContextSupportedConfigs": {
                        "browseEndpointContextMusicConfig": { "pageType": "MUSIC_PAGE_TYPE_ARTIST" }
                      }
                    } } }
                  ] },
                  "navigationEndpoint": { "watchEndpoint": {
                    "videoId": "vid_atv",
                    "watchEndpointMusicSupportedConfigs": {
                      "watchEndpointMusicConfig": { "musicVideoType": "MUSIC_VIDEO_TYPE_ATV" }
                    }
                  } }
                } },
                { "playlistPanelVideoRenderer": {
                  "videoId": "vid_omv",
                  "title": { "runs": [ { "text": "Track OMV" } ] },
                  "longBylineText": { "runs": [
                    { "text": "Karol G" }, { "text": " • " }, { "text": "45 M de visualizaciones" }
                  ] },
                  "navigationEndpoint": { "watchEndpoint": {
                    "videoId": "vid_omv",
                    "watchEndpointMusicSupportedConfigs": {
                      "watchEndpointMusicConfig": { "musicVideoType": "MUSIC_VIDEO_TYPE_OMV" }
                    }
                  } }
                } }
              ] } }
            }
            """,
        )

        val queue = InnertubeParser.parseWatchQueue(response)
        assertEquals(2, queue.size)
        assertEquals("Feid", queue[0].artist)
        assertEquals("UC_FEID", queue[0].artistId)
        assertFalse(queue[0].isVideo)
        assertEquals("Karol G", queue[1].artist)
        assertTrue(queue[1].isVideo)
    }

    @Test
    fun parseAlbumPage_recognizesSpanishReleaseHeader() {
        val page = json(
            """
            {
              "header": { "musicResponsiveHeaderRenderer": {
                "title": { "runs": [ { "text": "FERXXOCALIPSIS" } ] },
                "straplineTextOne": { "runs": [
                  { "text": "Feid", "navigationEndpoint": { "browseEndpoint": {
                    "browseId": "UC_FEID",
                    "browseEndpointContextSupportedConfigs": {
                      "browseEndpointContextMusicConfig": { "pageType": "MUSIC_PAGE_TYPE_ARTIST" }
                    }
                  } } }
                ] },
                "subtitle": { "runs": [ { "text": "Álbum" }, { "text": " • " }, { "text": "2023" } ] }
              } },
              "contents": { "musicShelfRenderer": { "contents": [
                { "musicResponsiveListItemRenderer": {
                  "playlistItemData": { "videoId": "vid_luna" },
                  "flexColumns": [
                    { "musicResponsiveListItemFlexColumnRenderer": {
                      "text": { "runs": [ { "text": "LUNA" } ] }
                    } },
                    { "musicResponsiveListItemFlexColumnRenderer": {
                      "text": { "runs": [ { "text": "120 M de reproducciones" } ] }
                    } }
                  ]
                } }
              ] } }
            }
            """,
        )

        val song = InnertubeParser.collectSongsDeep(page).single()
        assertEquals("Feid", song.artist)
        assertEquals("UC_FEID", song.artistId)
    }
}
