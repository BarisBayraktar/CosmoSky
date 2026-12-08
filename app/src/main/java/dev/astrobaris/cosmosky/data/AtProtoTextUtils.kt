package dev.astrobaris.cosmosky.data

import java.text.BreakIterator
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

data class TextFacetSpan(
    val startChar: Int,
    val endChar: Int,
    val kind: FacetKind,
)

sealed interface FacetKind {
    data class Link(val url: String) : FacetKind
    data class Mention(val didOrHandle: String, val isDid: Boolean) : FacetKind
    data class Tag(val tag: String) : FacetKind
}

object AtProtoTextUtils {
    const val MAX_POST_GRAPHEMES = 300

    private val URL_REGEX = Regex("""(?i)\bhttps?://[^\s<>()\[\]{}"']+""")
    private val MENTION_REGEX = Regex("""(?<![\w@])@([a-zA-Z0-9](?:[a-zA-Z0-9-]{0,61}[a-zA-Z0-9])?(?:\.[a-zA-Z0-9](?:[a-zA-Z0-9-]{0,61}[a-zA-Z0-9])?)+)""")
    private val HASHTAG_REGEX = Regex("""(?<![\w#])#([\p{L}\p{N}_]{1,64})""")

    private val shortDateFormatter = DateTimeFormatter.ofPattern("MMM d", Locale.ENGLISH)
    private val shortDateYearFormatter = DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.ENGLISH)
    private val fullDetailFormatter = DateTimeFormatter.ofPattern("HH:mm · MMM d, yyyy", Locale.ENGLISH)

    /**
     * Counts Unicode extended grapheme clusters for Bluesky's 300-grapheme post limit.
     */
    fun countGraphemes(text: String): Int {
        if (text.isEmpty()) return 0
        val iterator = BreakIterator.getCharacterInstance(Locale.ROOT)
        iterator.setText(text)
        var count = 0
        while (iterator.next() != BreakIterator.DONE) {
            count++
        }
        return count
    }

    /**
     * Converts ATProto UTF-8 byte offsets into UTF-16 char spans, falling back to regex detection
     * if the post has no explicit facets.
     */
    fun resolveFacetSpans(text: String, facets: List<Facet>): List<TextFacetSpan> {
        if (text.isEmpty()) return emptyList()
        if (facets.isEmpty()) {
            return detectFallbackSpans(text)
        }

        val byteToChar = buildUtf8ByteToCharMap(text)
        val totalBytes = byteToChar.size - 1
        val spans = mutableListOf<TextFacetSpan>()

        for (facet in facets) {
            val startByte = facet.index.byteStart.coerceIn(0, totalBytes)
            val endByte = facet.index.byteEnd.coerceIn(startByte, totalBytes)
            val startChar = byteToChar[startByte]
            val endChar = byteToChar[endByte]
            if (endChar <= startChar) continue

            val feature = facet.features.firstOrNull() ?: continue
            val kind = when (feature.type) {
                "app.bsky.richtext.facet#link" -> {
                    val safeUrl = sanitizeWebUrl(feature.uri) ?: continue
                    FacetKind.Link(safeUrl)
                }
                "app.bsky.richtext.facet#mention" -> {
                    val did = feature.did?.takeIf { it.startsWith("did:") } ?: continue
                    FacetKind.Mention(didOrHandle = did, isDid = true)
                }
                "app.bsky.richtext.facet#tag" -> {
                    val tag = feature.tag?.trim()?.takeIf { it.isNotEmpty() } ?: continue
                    FacetKind.Tag(tag)
                }
                else -> continue
            }
            spans.add(TextFacetSpan(startChar = startChar, endChar = endChar, kind = kind))
        }
        return spans.sortedBy { it.startChar }
    }

    /**
     * Builds outgoing ATProto facets with accurate UTF-8 byte slices for links, hashtags,
     * and resolved @mentions (`handle -> did`).
     */
    fun buildOutgoingFacets(
        text: String,
        resolvedMentionDids: Map<String, String> = emptyMap(),
    ): List<Facet> {
        if (text.isBlank()) return emptyList()
        val charToByte = buildCharToUtf8ByteMap(text)
        val facets = mutableListOf<Facet>()

        for (match in URL_REGEX.findAll(text)) {
            val rawUrl = trimTrailingPunctuation(match.value)
            val safeUrl = sanitizeWebUrl(rawUrl) ?: continue
            val startChar = match.range.first
            val endChar = startChar + rawUrl.length
            facets.add(
                Facet(
                    index = ByteSlice(charToByte[startChar], charToByte[endChar]),
                    features = listOf(
                        FacetFeature(
                            type = "app.bsky.richtext.facet#link",
                            uri = safeUrl,
                        ),
                    ),
                ),
            )
        }

        for (match in MENTION_REGEX.findAll(text)) {
            val handle = match.groupValues[1].lowercase(Locale.ROOT)
            val did = resolvedMentionDids[handle] ?: continue
            val startChar = match.range.first
            val endChar = match.range.last + 1
            facets.add(
                Facet(
                    index = ByteSlice(charToByte[startChar], charToByte[endChar]),
                    features = listOf(
                        FacetFeature(
                            type = "app.bsky.richtext.facet#mention",
                            did = did,
                        ),
                    ),
                ),
            )
        }

        for (match in HASHTAG_REGEX.findAll(text)) {
            val tag = match.groupValues[1]
            val startChar = match.range.first
            val endChar = match.range.last + 1
            // Avoid overlapping with URL fragments like https://example.com/#section
            val overlapsLink = facets.any { existing ->
                val bStart = charToByte[startChar]
                val bEnd = charToByte[endChar]
                bStart < existing.index.byteEnd && bEnd > existing.index.byteStart
            }
            if (overlapsLink) continue
            facets.add(
                Facet(
                    index = ByteSlice(charToByte[startChar], charToByte[endChar]),
                    features = listOf(
                        FacetFeature(
                            type = "app.bsky.richtext.facet#tag",
                            tag = tag,
                        ),
                    ),
                ),
            )
        }

        return facets.sortedBy { it.index.byteStart }
    }

    fun extractMentionHandles(text: String): List<String> =
        MENTION_REGEX.findAll(text)
            .map { it.groupValues[1].lowercase(Locale.ROOT) }
            .distinct()
            .toList()

    private fun detectFallbackSpans(text: String): List<TextFacetSpan> {
        val spans = mutableListOf<TextFacetSpan>()

        for (match in URL_REGEX.findAll(text)) {
            val cleaned = trimTrailingPunctuation(match.value)
            val safe = sanitizeWebUrl(cleaned) ?: continue
            spans.add(
                TextFacetSpan(
                    startChar = match.range.first,
                    endChar = match.range.first + cleaned.length,
                    kind = FacetKind.Link(safe),
                ),
            )
        }

        for (match in MENTION_REGEX.findAll(text)) {
            val start = match.range.first
            val end = match.range.last + 1
            if (spans.any { start < it.endChar && end > it.startChar }) continue
            spans.add(
                TextFacetSpan(
                    startChar = start,
                    endChar = end,
                    kind = FacetKind.Mention(didOrHandle = match.groupValues[1], isDid = false),
                ),
            )
        }

        for (match in HASHTAG_REGEX.findAll(text)) {
            val start = match.range.first
            val end = match.range.last + 1
            if (spans.any { start < it.endChar && end > it.startChar }) continue
            spans.add(
                TextFacetSpan(
                    startChar = start,
                    endChar = end,
                    kind = FacetKind.Tag(match.groupValues[1]),
                ),
            )
        }

        return spans.sortedBy { it.startChar }
    }

    private fun trimTrailingPunctuation(raw: String): String {
        var result = raw
        while (result.isNotEmpty() && result.last() in charArrayOf('.', ',', '!', '?', ';', ':', ')')) {
            if (result.last() == ')' && result.count { it == '(' } >= result.count { it == ')' }) {
                break
            }
            result = result.dropLast(1)
        }
        return result
    }

    private fun buildUtf8ByteToCharMap(text: String): IntArray {
        val bytes = text.toByteArray(Charsets.UTF_8)
        val map = IntArray(bytes.size + 1)
        var byteIdx = 0
        var charIdx = 0
        while (charIdx < text.length) {
            val codePoint = text.codePointAt(charIdx)
            val charCount = Character.charCount(codePoint)
            val utf8Len = when {
                codePoint <= 0x7F -> 1
                codePoint <= 0x7FF -> 2
                codePoint <= 0xFFFF -> 3
                else -> 4
            }
            for (b in 0 until utf8Len) {
                if (byteIdx + b < map.size) {
                    map[byteIdx + b] = charIdx
                }
            }
            byteIdx += utf8Len
            charIdx += charCount
        }
        if (byteIdx < map.size) {
            map[byteIdx] = text.length
        }
        return map
    }

    private fun buildCharToUtf8ByteMap(text: String): IntArray {
        val map = IntArray(text.length + 1)
        var byteIdx = 0
        var charIdx = 0
        while (charIdx < text.length) {
            val codePoint = text.codePointAt(charIdx)
            val charCount = Character.charCount(codePoint)
            val utf8Len = when {
                codePoint <= 0x7F -> 1
                codePoint <= 0x7FF -> 2
                codePoint <= 0xFFFF -> 3
                else -> 4
            }
            map[charIdx] = byteIdx
            if (charCount == 2 && charIdx + 1 < text.length) {
                map[charIdx + 1] = byteIdx
            }
            byteIdx += utf8Len
            charIdx += charCount
        }
        map[text.length] = byteIdx
        return map
    }

    fun formatRelativeTime(
        isoTimestamp: String,
        nowMillis: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): String {
        if (isoTimestamp.isBlank()) return ""
        val instant = runCatching { Instant.parse(isoTimestamp) }.getOrNull() ?: return ""
        val diffSec = ((nowMillis - instant.toEpochMilli()) / 1000L).coerceAtLeast(0L)
        return when {
            diffSec < 60 -> "${diffSec.coerceAtLeast(1)}s"
            diffSec < 3600 -> "${diffSec / 60}m"
            diffSec < 86_400 -> "${diffSec / 3600}h"
            diffSec < 86_400 * 7 -> "${diffSec / 86_400}d"
            else -> {
                val thenZoned = instant.atZone(zoneId)
                val nowZoned = Instant.ofEpochMilli(nowMillis).atZone(zoneId)
                if (thenZoned.year == nowZoned.year) {
                    shortDateFormatter.format(thenZoned)
                } else {
                    shortDateYearFormatter.format(thenZoned)
                }
            }
        }
    }

    fun formatDetailTimestamp(
        isoTimestamp: String,
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): String {
        if (isoTimestamp.isBlank()) return ""
        val instant = runCatching { Instant.parse(isoTimestamp) }.getOrNull() ?: return isoTimestamp
        return fullDetailFormatter.format(instant.atZone(zoneId))
    }

    fun formatCompactCount(count: Int): String {
        if (count <= 0) return ""
        return when {
            count < 1_000 -> count.toString()
            count < 10_000 -> String.format(Locale.ENGLISH, "%.1fK", count / 1_000f).removeSuffix(".0K").let {
                if (it.endsWith("K")) it else "${it}K"
            }
            count < 1_000_000 -> "${count / 1_000}K"
            else -> String.format(Locale.ENGLISH, "%.1fM", count / 1_000_000f).replace(".0M", "M")
        }
    }

    fun extractHostLabel(url: String): String {
        return runCatching {
            java.net.URI(url).host?.removePrefix("www.") ?: url
        }.getOrDefault(url)
    }
}
