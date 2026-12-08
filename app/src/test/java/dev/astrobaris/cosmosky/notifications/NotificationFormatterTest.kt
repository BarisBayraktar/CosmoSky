package dev.astrobaris.cosmosky.notifications

import dev.astrobaris.cosmosky.data.NotificationItem
import dev.astrobaris.cosmosky.data.PostRecord
import dev.astrobaris.cosmosky.data.PostView
import dev.astrobaris.cosmosky.data.Profile
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NotificationFormatterTest {
    private val actor = Profile(
        did = "did:plc:baris123",
        handle = "gelecekbilimde.net",
        displayName = "Barış",
        avatar = "https://cdn.bsky.app/img/avatar/plain/did:plc:baris123/cid@jpeg",
    )

    private val subjectPostUri = "at://did:plc:me/app.bsky.feed.post/abc123"
    private val subjectPost = PostView(
        uri = subjectPostUri,
        cid = "cid-subject",
        author = Profile(did = "did:plc:me", handle = "me.bsky.social", displayName = "Me"),
        record = PostRecord(
            text = "Your original post text about exoplanets and dark energy.",
            createdAt = "2026-12-08T00:00:00.000Z",
        ),
        indexedAt = "2026-12-08T00:00:00.000Z",
    )

    @Test
    fun `formats like notification with subject post preview and thread deep link`() {
        val item = NotificationItem(
            uri = "at://did:plc:baris123/app.bsky.feed.like/1",
            cid = "cid-1",
            author = actor,
            reason = "like",
            reasonSubject = subjectPostUri,
            indexedAt = "2026-12-08T01:00:00.000Z",
        )
        val formatted = NotificationFormatter.format(item, mapOf(subjectPostUri to subjectPost))
        assertEquals("Barış liked your post", formatted.title)
        assertEquals("Your original post text about exoplanets and dark energy.", formatted.contentText)
        assertTrue(formatted.useBigText)
        assertEquals(NotificationDeepLink.OpenThread(subjectPostUri), formatted.deepLink)
        assertEquals(actor.avatar, formatted.avatarUrl)
    }

    @Test
    fun `formats reply notification with actual reply text from record`() {
        val replyUri = "at://did:plc:baris123/app.bsky.feed.post/reply99"
        val item = NotificationItem(
            uri = replyUri,
            cid = "cid-r99",
            author = actor,
            reason = "reply",
            record = buildJsonObject {
                put("text", "This is the actual reply text with detailed scientific context.")
                put("createdAt", "2026-12-08T01:05:00.000Z")
            },
            indexedAt = "2026-12-08T01:05:00.000Z",
        )
        val formatted = NotificationFormatter.format(item)
        assertEquals("Barış replied to you", formatted.title)
        assertEquals("This is the actual reply text with detailed scientific context.", formatted.contentText)
        assertTrue(formatted.useBigText)
        assertEquals(NotificationDeepLink.OpenThread(replyUri), formatted.deepLink)
    }

    @Test
    fun `formats mention notification with actual mention text from record`() {
        val mentionUri = "at://did:plc:baris123/app.bsky.feed.post/mention1"
        val item = NotificationItem(
            uri = mentionUri,
            cid = "cid-m1",
            author = actor,
            reason = "mention",
            record = buildJsonObject {
                put("text", "Hey @me.bsky.social check this out!")
            },
            indexedAt = "2026-12-08T01:06:00.000Z",
        )
        val formatted = NotificationFormatter.format(item)
        assertEquals("Barış mentioned you", formatted.title)
        assertEquals("Hey @me.bsky.social check this out!", formatted.contentText)
        assertFalse(formatted.useBigText) // short single-line text
        assertEquals(NotificationDeepLink.OpenThread(mentionUri), formatted.deepLink)
    }

    @Test
    fun `formats repost notification with subject post preview`() {
        val item = NotificationItem(
            uri = "at://did:plc:baris123/app.bsky.feed.repost/1",
            cid = "cid-rp1",
            author = actor,
            reason = "repost",
            reasonSubject = subjectPostUri,
            indexedAt = "2026-12-08T01:07:00.000Z",
        )
        val formatted = NotificationFormatter.format(item, mapOf(subjectPostUri to subjectPost))
        assertEquals("Barış reposted your post", formatted.title)
        assertEquals("Your original post text about exoplanets and dark energy.", formatted.contentText)
        assertEquals(NotificationDeepLink.OpenThread(subjectPostUri), formatted.deepLink)
    }

    @Test
    fun `formats like-via-repost and repost-via-repost using record subject post URI`() {
        val likeViaRepost = NotificationItem(
            uri = "at://did:plc:baris123/app.bsky.feed.like/vr1",
            cid = "cid-vr1",
            author = actor,
            reason = "like-via-repost",
            reasonSubject = "at://did:plc:me/app.bsky.feed.repost/repostRkey",
            record = buildJsonObject {
                put(
                    "subject",
                    buildJsonObject {
                        put("uri", subjectPostUri)
                        put("cid", "cid-subject")
                    },
                )
            },
            indexedAt = "2026-12-08T01:08:00.000Z",
        )
        val formattedLike = NotificationFormatter.format(likeViaRepost, mapOf(subjectPostUri to subjectPost))
        assertEquals("Barış liked your repost", formattedLike.title)
        assertEquals("Your original post text about exoplanets and dark energy.", formattedLike.contentText)
        assertEquals(NotificationDeepLink.OpenThread(subjectPostUri), formattedLike.deepLink)

        val repostViaRepost = likeViaRepost.copy(
            uri = "at://did:plc:baris123/app.bsky.feed.repost/vr2",
            reason = "repost-via-repost",
        )
        val formattedRepost = NotificationFormatter.format(repostViaRepost, mapOf(subjectPostUri to subjectPost))
        assertEquals("Barış reposted your repost", formattedRepost.title)
        assertEquals("Your original post text about exoplanets and dark energy.", formattedRepost.contentText)
        assertEquals(NotificationDeepLink.OpenThread(subjectPostUri), formattedRepost.deepLink)
    }

    @Test
    fun `formats quote notification with quoting post text`() {
        val quoteUri = "at://did:plc:baris123/app.bsky.feed.post/quote1"
        val item = NotificationItem(
            uri = quoteUri,
            cid = "cid-q1",
            author = actor,
            reason = "quote",
            reasonSubject = subjectPostUri,
            record = buildJsonObject { put("text", "Great point on this paper!") },
            indexedAt = "2026-12-08T01:09:00.000Z",
        )
        val formatted = NotificationFormatter.format(item)
        assertEquals("Barış quoted your post", formatted.title)
        assertEquals("Great point on this paper!", formatted.contentText)
        assertEquals(NotificationDeepLink.OpenThread(quoteUri), formatted.deepLink)
    }

    @Test
    fun `formats follow, starterpack-joined, subscribed-post, verified, unverified, and unknown reasons`() {
        val follow = NotificationFormatter.format(
            NotificationItem(
                uri = "at://did:plc:baris123/app.bsky.graph.follow/1",
                cid = "c1",
                author = actor,
                reason = "follow",
                indexedAt = "2026-12-08T01:10:00.000Z",
            ),
        )
        assertEquals("Barış followed you", follow.title)
        assertNull(follow.contentText)
        assertEquals(NotificationDeepLink.OpenProfile(actor.did), follow.deepLink)

        val starter = NotificationFormatter.format(
            NotificationItem(
                uri = "at://did:plc:baris123/app.bsky.graph.follow/2",
                cid = "c2",
                author = actor,
                reason = "starterpack-joined",
                indexedAt = "2026-12-08T01:11:00.000Z",
            ),
        )
        assertEquals("Barış joined via your starter pack", starter.title)
        assertEquals(NotificationDeepLink.OpenProfile(actor.did), starter.deepLink)

        val subscribedPostUri = "at://did:plc:baris123/app.bsky.feed.post/sub1"
        val subscribed = NotificationFormatter.format(
            NotificationItem(
                uri = subscribedPostUri,
                cid = "c3",
                author = actor,
                reason = "subscribed-post",
                record = buildJsonObject { put("text", "New cosmos episode is live!") },
                indexedAt = "2026-12-08T01:12:00.000Z",
            ),
        )
        assertEquals("New post from Barış", subscribed.title)
        assertEquals("New cosmos episode is live!", subscribed.contentText)
        assertEquals(NotificationDeepLink.OpenThread(subscribedPostUri), subscribed.deepLink)

        val verified = NotificationFormatter.format(
            NotificationItem(
                uri = "at://did:plc:baris123/app.bsky.graph.verification/1",
                cid = "c4",
                author = actor,
                reason = "verified",
                indexedAt = "2026-12-08T01:13:00.000Z",
            ),
        )
        assertEquals("Barış verified your account", verified.title)

        val unverified = NotificationFormatter.format(
            NotificationItem(
                uri = "at://did:plc:baris123/app.bsky.graph.verification/2",
                cid = "c5",
                author = actor,
                reason = "unverified",
                indexedAt = "2026-12-08T01:14:00.000Z",
            ),
        )
        assertEquals("Barış removed verification", unverified.title)

        val unknown = NotificationFormatter.format(
            NotificationItem(
                uri = "at://did:plc:baris123/app.bsky.custom/1",
                cid = "c6",
                author = actor,
                reason = "future-reason",
                indexedAt = "2026-12-08T01:15:00.000Z",
            ),
        )
        assertEquals("Barış interacted with you", unknown.title)
        assertNotEquals("New CosmoSky notification", unknown.title)
        assertNotEquals("gelecekbilimde.net", unknown.contentText)
    }

    @Test
    fun `sanitizes BiDi spoofing characters and rejects non-HTTPS avatar URLs`() {
        val maliciousActor = Profile(
            did = "did:plc:evil",
            handle = "evil.example",
            displayName = "Alice\u202Egpj.exe\nSpoof",
            avatar = "http://insecure.example/avatar.jpg",
        )
        val item = NotificationItem(
            uri = "at://did:plc:evil/app.bsky.feed.post/1",
            cid = "c-evil",
            author = maliciousActor,
            reason = "reply",
            record = buildJsonObject {
                put("text", "Line 1\u202E\u0007\n\n\n\nLine 2")
            },
            indexedAt = "2026-12-08T01:20:00.000Z",
        )
        val formatted = NotificationFormatter.format(item)
        assertFalse(formatted.title.contains('\u202E'))
        assertFalse(formatted.title.contains('\n'))
        assertNull("Non-HTTPS avatar URL must be stripped", formatted.avatarUrl)
        assertEquals("Line 1\n\nLine 2", formatted.bigText)
        assertEquals("Line 1 Line 2", formatted.contentText)
        assertTrue(formatted.useBigText)
    }

    @Test
    fun `formats group summary with accurate count and capped inbox lines`() {
        val items = (1..6).map { i ->
            NotificationFormatter.format(
                NotificationItem(
                    uri = "at://did:plc:u$i/app.bsky.feed.post/p$i",
                    cid = "c$i",
                    author = Profile(did = "did:plc:u$i", handle = "u$i.bsky.social", displayName = "User $i"),
                    reason = "reply",
                    record = buildJsonObject { put("text", "Reply number $i") },
                    indexedAt = "2026-12-08T01:0$i:00.000Z",
                ),
            )
        }
        val summary = NotificationFormatter.formatGroupSummary(items, totalCount = 6)
        assertEquals("CosmoSky", summary.title)
        assertEquals("6 new notifications", summary.summaryText)
        assertEquals(5, summary.inboxLines.size)
        assertEquals("User 6 replied to you: Reply number 6", summary.inboxLines.first())

        val single = NotificationFormatter.formatGroupSummary(items.take(1), totalCount = 1)
        assertEquals("1 new notification", single.summaryText)
    }
}
