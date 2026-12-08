package dev.astrobaris.cosmosky.ui.components

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import dev.astrobaris.cosmosky.data.AtProtoTextUtils
import dev.astrobaris.cosmosky.data.Facet
import dev.astrobaris.cosmosky.data.FacetKind
import dev.astrobaris.cosmosky.ui.theme.LocalCosmoSkyColors

@Composable
fun RichPostText(
    text: String,
    facets: List<Facet>,
    onLinkClick: (String) -> Unit,
    onMentionClick: (String) -> Unit,
    onHashtagClick: (String) -> Unit,
    modifier: Modifier = Modifier,
    style: TextStyle = MaterialTheme.typography.bodyMedium,
    maxLines: Int = Int.MAX_VALUE,
    onPlainTextClick: (() -> Unit)? = null,
) {
    val linkColor = LocalCosmoSkyColors.current.linkText
    val spans = remember(text, facets) { AtProtoTextUtils.resolveFacetSpans(text, facets) }

    val annotated = remember(text, spans, linkColor) {
        buildAnnotatedString {
            append(text)
            for (span in spans) {
                val safeStart = span.startChar.coerceIn(0, text.length)
                val safeEnd = span.endChar.coerceIn(safeStart, text.length)
                if (safeEnd <= safeStart) continue
                addStyle(SpanStyle(color = linkColor), safeStart, safeEnd)
                when (val kind = span.kind) {
                    is FacetKind.Link -> addStringAnnotation("LINK", kind.url, safeStart, safeEnd)
                    is FacetKind.Mention -> addStringAnnotation("MENTION", kind.didOrHandle, safeStart, safeEnd)
                    is FacetKind.Tag -> addStringAnnotation("TAG", kind.tag, safeStart, safeEnd)
                }
            }
        }
    }

    val layoutResult = remember { mutableStateOf<TextLayoutResult?>(null) }

    Text(
        text = annotated,
        style = style.copy(color = MaterialTheme.colorScheme.onSurface),
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
        onTextLayout = { layoutResult.value = it },
        modifier = modifier.pointerInput(annotated, onPlainTextClick) {
            detectTapGestures { offset ->
                val layout = layoutResult.value ?: return@detectTapGestures
                val position = layout.getOffsetForPosition(offset)
                val linkAnn = annotated.getStringAnnotations("LINK", position, position).firstOrNull()
                if (linkAnn != null) {
                    onLinkClick(linkAnn.item)
                    return@detectTapGestures
                }
                val mentionAnn = annotated.getStringAnnotations("MENTION", position, position).firstOrNull()
                if (mentionAnn != null) {
                    onMentionClick(mentionAnn.item)
                    return@detectTapGestures
                }
                val tagAnn = annotated.getStringAnnotations("TAG", position, position).firstOrNull()
                if (tagAnn != null) {
                    onHashtagClick(tagAnn.item)
                    return@detectTapGestures
                }
                onPlainTextClick?.invoke()
            }
        },
    )
}
