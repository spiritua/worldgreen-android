package com.worldgreen.app.ui.catalogue

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.worldgreen.app.R
import com.worldgreen.app.data.catalogue.CatalogueHit
import com.worldgreen.app.ui.components.LeafArt
import com.worldgreen.app.ui.components.WebImage
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import com.worldgreen.app.ui.components.Pill
import com.worldgreen.app.ui.icons.WgIcons
import com.worldgreen.app.ui.theme.ScientificStyle
import java.text.NumberFormat

/** Nombre avec séparateur de milliers de la langue courante (365 813 / 365,813). */
fun formatInt(n: Int): String = NumberFormat.getIntegerInstance().format(n)

/** Ligne d'espèce du catalogue (résultats de recherche, liste d'une famille). */
@Composable
fun CatalogueListRow(hit: CatalogueHit, complete: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        color = cs.surfaceContainerLow,
        border = BorderStroke(1.dp, cs.outlineVariant),
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(horizontal = 10.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            // Vignette précalculée (adresse dans le catalogue) chargée directement depuis le CDN, en parallèle ;
            // feuille stylisée en attendant ou sans photo. Aucun appel d'API dans les listes.
            Box(Modifier.size(52.dp).clip(RoundedCornerShape(12.dp))) {
                LeafArt(hit.family, Modifier.fillMaxSize())
                hit.photo?.let { WebImage(it.thumbUrl, hit.name, Modifier.fillMaxSize()) }
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                // Un seul texte : si la place manque, c'est l'auteur qui est coupé, jamais le nom de la plante.
                Text(
                    buildAnnotatedString {
                        withStyle(ScientificStyle.copy(fontSize = 15.sp).toSpanStyle()) { append(hit.name) }
                        hit.author?.let { withStyle(SpanStyle(fontSize = 12.sp, color = cs.onSurfaceVariant)) { append(" $it") } }
                    },
                    color = cs.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                // Nom vernaculaire principal (FR/EN, hors ligne) ou nom local qui a permis de trouver l'espèce.
                val vern = rememberVernacular(hit.name)
                if (hit.viaLocal != null) {
                    Text(stringResource(R.string.noms_via_local, hit.viaLocal), fontSize = 13.sp, color = cs.primary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                } else if (vern != null) {
                    Text(vern, fontSize = 13.sp, color = cs.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Text(
                    if (hit.viaSynonym) stringResource(R.string.catalogue_via_synonym, hit.family) else hit.family,
                    fontSize = 12.sp, color = if (hit.viaSynonym) cs.primary else cs.onSurfaceVariant, maxLines = 1,
                )
            }
            if (complete) {
                Spacer(Modifier.width(6.dp))
                Pill(stringResource(R.string.badge_complete), cs.primaryContainer, cs.onPrimaryContainer, icon = WgIcons.Book, small = true)
            }
        }
    }
}

/** Nom vernaculaire principal d'une espèce (langue de l'appareil, FR par défaut), lu hors ligne et mis en cache. */
@Composable
fun rememberVernacular(scientific: String): String? {
    val repo = com.worldgreen.app.ui.appContainer().localNames
    val fr = androidx.compose.ui.platform.LocalConfiguration.current.locales[0].language != "en"
    val v by androidx.compose.runtime.produceState(repo.cachedVernacular(scientific, fr), scientific, fr) {
        value = repo.vernacular(scientific, fr)
    }
    return v
}
