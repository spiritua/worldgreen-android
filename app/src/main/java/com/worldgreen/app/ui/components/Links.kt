package com.worldgreen.app.ui.components

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import java.net.URI

private val URL_RE = Regex("https?://[^\\s<>\"')\\]]+")

/** N'accepte que http(s) (même règle que safeUrl() du prototype). */
fun safeUrl(u: String?): String? = u?.trim()?.takeIf { it.startsWith("http://", true) || it.startsWith("https://", true) }

fun hostOf(u: String): String = runCatching { URI(u).host.orEmpty().removePrefix("www.") }.getOrDefault("")

/** Texte libre dont les URL deviennent des liens cliquables (linkify() du prototype). */
@Composable
fun linkified(text: String): AnnotatedString {
    val style = TextLinkStyles(SpanStyle(color = MaterialTheme.colorScheme.primary, textDecoration = TextDecoration.Underline))
    return buildAnnotatedString {
        var last = 0
        URL_RE.findAll(text).forEach { m ->
            append(text.substring(last, m.range.first))
            withLink(LinkAnnotation.Url(m.value, style)) { append(m.value) }
            last = m.range.last + 1
        }
        append(text.substring(last))
    }
}
