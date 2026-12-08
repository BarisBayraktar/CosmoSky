package dev.astrobaris.cosmosky.data

import dev.astrobaris.cosmosky.oauth.AtProtoOAuthClient
import dev.astrobaris.cosmosky.oauth.OAuthNetworkException
import dev.astrobaris.cosmosky.oauth.OAuthSessionExpiredException
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.UnknownHostException

class AtProtoModelsAndTextUtilsTest {
    private val json = createAtProtoJson()

    @Test
    fun `deserializes full app bsky feed defs postView with embeds, reply, reason, counts, and viewer state`() {
        val raw = """
            {
              "feed": [
                {
                  "post": {
                    "uri": "at://did:plc:alice/app.bsky.feed.post/3kxyz",
                    "cid": "bafyreic123",
                    "author": {
                      "did": "did:plc:alice",
                      "handle": "alice.bsky.social",
                      "displayName": "Alice",
                      "avatar": "https://cdn.bsky.app/img/avatar/plain/did:plc:alice/a@jpeg"
                    },
                    "record": {
                      "text": "Barış ile yeni yazı https://astro.example #uzay",
                      "createdAt": "2026-12-08T10:00:00.000Z",
                      "facets": [
                        {
                          "index": { "byteStart": 23, "byteEnd": 44 },
                          "features": [{ "${'$'}type": "app.bsky.richtext.facet#link", "uri": "https://astro.example" }]
                        },
                        {
                          "index": { "byteStart": 45, "byteEnd": 50 },
                          "features": [{ "${'$'}type": "app.bsky.richtext.facet#tag", "tag": "uzay" }]
                        }
                      ]
                    },
                    "embed": {
                      "${'$'}type": "app.bsky.embed.recordWithMedia#view",
                      "media": {
                        "${'$'}type": "app.bsky.embed.images#view",
                        "images": [
                          {
                            "thumb": "https://cdn.bsky.app/img/thumb1.jpg",
                            "fullsize": "https://cdn.bsky.app/img/full1.jpg",
                            "alt": "Nebula photograph",
                            "aspectRatio": { "width": 1600, "height": 900 }
                          }
                        ]
                      },
                      "record": {
                        "record": {
                          "${'$'}type": "app.bsky.embed.record#viewRecord",
                          "uri": "at://did:plc:bob/app.bsky.feed.post/quoted1",
                          "cid": "bafyquoted",
                          "author": {
                            "did": "did:plc:bob",
                            "handle": "bob.bsky.social",
                            "displayName": "Bob"
                          },
                          "value": {
                            "text": "Original quoted post text",
                            "createdAt": "2026-12-08T09:00:00.000Z"
                          },
                          "indexedAt": "2026-12-08T09:00:01.000Z"
                        }
                      }
                    },
                    "replyCount": 4,
                    "repostCount": 12,
                    "likeCount": 89,
                    "quoteCount": 3,
                    "indexedAt": "2026-12-08T10:00:01.000Z",
                    "viewer": {
                      "like": "at://did:plc:me/app.bsky.feed.like/l1",
                      "repost": "at://did:plc:me/app.bsky.feed.repost/r1"
                    }
                  },
                  "reason": {
                    "${'$'}type": "app.bsky.feed.defs#reasonRepost",
                    "by": {
                      "did": "did:plc:carol",
                      "handle": "carol.bsky.social",
                      "displayName": "Carol"
                    },
                    "indexedAt": "2026-12-08T10:05:00.000Z"
                  }
                }
              ],
              "cursor": "cursor-page-2"
            }
        """.trimIndent()

        val timeline = json.decodeFromString<Timeline>(raw)
        assertEquals("cursor-page-2", timeline.cursor)
        assertEquals(1, timeline.feed.size)

        val item = timeline.feed.first()
        assertTrue(item.reason?.isRepost == true)
        assertEquals("Carol", item.reason?.by?.label)

        val post = item.post
        assertEquals("at://did:plc:alice/app.bsky.feed.post/3kxyz", post.uri)
        assertEquals("bafyreic123", post.cid)
        assertEquals(4, post.replyCount)
        assertEquals(12, post.repostCount)
        assertEquals(89, post.likeCount)
        assertEquals(3, post.quoteCount)
        assertEquals("at://did:plc:me/app.bsky.feed.like/l1", post.viewer?.like)
        assertEquals("at://did:plc:me/app.bsky.feed.repost/r1", post.viewer?.repost)

        val embed = post.parsedEmbed
        assertTrue(embed is PostEmbed.RecordWithMedia)
        val rwm = embed as PostEmbed.RecordWithMedia
        assertTrue(rwm.media is PostEmbed.Images)
        val images = (rwm.media as PostEmbed.Images).images
        assertEquals(1, images.size)
        assertEquals("Nebula photograph", images.first().alt)
        assertEquals(1600, images.first().aspectRatio?.width)

        assertTrue(rwm.record is QuotedRecord.Post)
        val quoted = rwm.record as QuotedRecord.Post
        assertEquals("Original quoted post text", quoted.text)
        assertEquals("Bob", quoted.author.label)

        // Verify UTF-8 byte offsets handle multi-byte Turkish chars ('ı', 'ş') accurately
        val spans = AtProtoTextUtils.resolveFacetSpans(post.record.text, post.record.facets)
        assertEquals(2, spans.size)
        assertEquals("https://astro.example", post.record.text.substring(spans[0].startChar, spans[0].endChar))
        assertEquals("#uzay", post.record.text.substring(spans[1].startChar, spans[1].endChar))
    }

    @Test
    fun `buildOutgoingFacets produces accurate UTF-8 byte slices with emoji and Turkish characters`() {
        val text = "🚀 Barış @alice.bsky.social https://cosmosky.dev #astronomi"
        val facets = AtProtoTextUtils.buildOutgoingFacets(
            text = text,
            resolvedMentionDids = mapOf("alice.bsky.social" to "did:plc:alice"),
        )
        assertEquals(3, facets.size)

        val spans = AtProtoTextUtils.resolveFacetSpans(text, facets)
        assertEquals(3, spans.size)
        assertEquals("@alice.bsky.social", text.substring(spans[0].startChar, spans[0].endChar))
        assertEquals(FacetKind.Mention("did:plc:alice", isDid = true), spans[0].kind)
        assertEquals("https://cosmosky.dev", text.substring(spans[1].startChar, spans[1].endChar))
        assertEquals("#astronomi", text.substring(spans[2].startChar, spans[2].endChar))
    }

    @Test
    fun `countGraphemes and compact count formatting work accurately`() {
        assertEquals(5, AtProtoTextUtils.countGraphemes("Barış"))
        assertEquals(1, AtProtoTextUtils.countGraphemes("🚀"))
        assertEquals("", AtProtoTextUtils.formatCompactCount(0))
        assertEquals("42", AtProtoTextUtils.formatCompactCount(42))
        assertEquals("1.5K", AtProtoTextUtils.formatCompactCount(1500))
        assertNotNull(AtProtoTextUtils.formatRelativeTime("2026-12-08T10:00:00.000Z"))
    }

    @Test
    fun `extracts saved feed order, interests, profile links, warning labels, and detects transient DNS errors`() {
        val prefsJson = """
            [
              {
                "${'$'}type": "app.bsky.actor.defs#savedFeedsPrefV2",
                "items": [
                  { "type": "feed", "value": "at://did:plc:z72i7hdynmk6r22z27h6tvur/app.bsky.feed.generator/whats-hot", "pinned": true },
                  { "type": "timeline", "value": "following", "pinned": true },
                  { "type": "list", "value": "at://did:plc:astro/app.bsky.graph.list/3kscience", "pinned": true },
                  { "type": "feed", "value": "at://did:plc:abc/app.bsky.feed.generator/science", "pinned": true },
                  { "type": "feed", "value": "at://did:plc:abc/app.bsky.feed.generator/unpinned", "pinned": false }
                ]
              },
              {
                "${'$'}type": "app.bsky.actor.defs#interestsPref",
                "tags": ["science", "technology", "education"]
              }
            ]
        """.trimIndent()
        val prefs = json.decodeFromString<List<JsonObject>>(prefsJson)
        val allSaved = extractSavedFeedOrder(prefs)
        val pinned = allSaved.filter { it.pinned }
        assertEquals(5, allSaved.size)
        assertEquals(4, pinned.size)
        assertEquals("feed", pinned[0].type)
        assertEquals("timeline", pinned[1].type)
        assertEquals("list", pinned[2].type)
        assertEquals("at://did:plc:astro/app.bsky.graph.list/3kscience", pinned[2].value)
        assertEquals("at://did:plc:abc/app.bsky.feed.generator/science", pinned[3].value)

        val interests = extractUserInterests(prefs)
        assertEquals(listOf("science", "technology", "education"), interests)

        val links = extractProfileLinks("Visit https://youtube.com/@gelecekbilimde and https://gelecekbilimde.net.")
        assertEquals(2, links.size)
        assertEquals("YouTube", links[0].label)
        assertEquals("gelecekbilimde.net", links[1].label)

        val labeledPost = PostView(
            uri = "at://did:plc:x/app.bsky.feed.post/1",
            cid = "c1",
            author = Profile(did = "did:plc:x", handle = "x.bsky.social"),
            labels = listOf(ContentLabel(value = "graphic-media")),
        )
        assertEquals(listOf("Graphic Media"), labeledPost.visibleWarningLabels())

        // Transient DNS error like UnknownHostException("Unable to resolve host \"bsky.social\"")
        val dnsFailure = OAuthNetworkException(
            "Network unavailable",
            UnknownHostException("Unable to resolve host \"bsky.social\""),
        )
        assertTrue(AtProtoOAuthClient.isTransientNetworkError(dnsFailure))
        assertFalse(AtProtoOAuthClient.isTransientNetworkError(OAuthSessionExpiredException("invalid_grant")))
    }

    @Test
    fun `deserializes app bsky actor link profile links with title, icon, and safe URL validation`() {
        val profileJson = """
            {
              "did": "did:plc:4nu4ngd5cknn4n5xpz5zivej",
              "handle": "astrobaris.bsky.social",
              "displayName": "Barış Bayraktar",
              "description": "Mastodon: https://scicomm.xyz/@astrobaris",
              "links": [
                {
                  "uri": "at://did:plc:4nu4ngd5cknn4n5xpz5zivej/app.bsky.actor.link/3n3rqhexmf625",
                  "cid": "bafyreig32yi7",
                  "url": "https://astrobaris.codeberg.page/",
                  "title": "Personal website",
                  "icon": "https://cdn.bsky.app/img/avatar/plain/did:plc:4nu4ngd5cknn4n5xpz5zivej/icon"
                },
                {
                  "url": "javascript:alert(1)",
                  "title": "Evil"
                }
              ]
            }
        """.trimIndent()
        val profile = json.decodeFromString<Profile>(profileJson)
        assertEquals(2, profile.links.size)
        assertEquals("Personal website", profile.links[0].displayTitle)
        assertEquals("https://astrobaris.codeberg.page/", profile.links[0].safeUrl)
        assertEquals("https://cdn.bsky.app/img/avatar/plain/did:plc:4nu4ngd5cknn4n5xpz5zivej/icon", profile.links[0].safeIconUrl)
        assertEquals(null, profile.links[1].safeUrl)
    }
}
