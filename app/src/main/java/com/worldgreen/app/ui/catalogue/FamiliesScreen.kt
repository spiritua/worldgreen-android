package com.worldgreen.app.ui.catalogue

import com.worldgreen.app.ui.components.PrefetchImages

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.worldgreen.app.R
import com.worldgreen.app.data.catalogue.CatalogueHit
import com.worldgreen.app.data.catalogue.CatalogueRepository
import com.worldgreen.app.data.catalogue.FamilyRow
import com.worldgreen.app.ui.appContainer
import com.worldgreen.app.ui.components.LeafArt
import com.worldgreen.app.ui.components.Muted
import com.worldgreen.app.ui.icons.WgIcons
import com.worldgreen.app.ui.motion.touchRipple
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter

@Composable
internal fun BackBar(title: String, subtitle: String?, onBack: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(start = 4.dp, end = 16.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onBack) { Icon(WgIcons.Back, stringResource(R.string.cd_back)) }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleLarge, maxLines = 1)
            subtitle?.let { Muted(it, small = true) }
        }
    }
}

/** Navigation par famille botanique : toutes les familles du catalogue, avec leur nombre d'espèces. */
@Composable
fun FamiliesScreen(onBack: () -> Unit, onOpenFamily: (FamilyRow) -> Unit) {
    val repo = appContainer().catalogue
    val families by produceState<List<FamilyRow>?>(null) { repo.prepare(); value = repo.families() }
    var filter by rememberSaveable { mutableStateOf("") }
    val shown = remember(families, filter) {
        val q = CatalogueRepository.normalize(filter)
        families.orEmpty().filter { q.isEmpty() || CatalogueRepository.normalize(it.name).contains(q) }
    }
    Column(Modifier.fillMaxSize().touchRipple()) {
        BackBar(
            stringResource(R.string.families_title),
            families?.let { pluralStringResource(R.plurals.families_count, it.size, it.size) },
            onBack,
        )
        OutlinedTextField(
            value = filter,
            onValueChange = { filter = it },
            singleLine = true,
            leadingIcon = { Icon(WgIcons.Search, null) },
            placeholder = { Text(stringResource(R.string.families_filter)) },
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        )
        LazyColumn(
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            itemsIndexed(shown, key = { _, f -> f.id }) { _, f ->
                val cs = MaterialTheme.colorScheme
                Surface(
                    onClick = { onOpenFamily(f) },
                    shape = RoundedCornerShape(12.dp),
                    color = cs.surfaceContainerLow,
                    border = BorderStroke(1.dp, cs.outlineVariant),
                    modifier = Modifier.fillMaxWidth().animateItem(),
                ) {
                    Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        LeafArt(f.name, Modifier.size(40.dp).clip(RoundedCornerShape(10.dp)))
                        Spacer(Modifier.width(12.dp))
                        Text(f.name, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                        Text(
                            pluralStringResource(R.plurals.species_count, f.count, formatInt(f.count)),
                            fontSize = 12.sp, color = cs.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

/** Espèces d'une famille, par ordre alphabétique, chargées par pages de 200. */
@Composable
fun FamilyScreen(id: Long, name: String, onBack: () -> Unit, onOpenSpecies: (Long) -> Unit) {
    val repo = appContainer().catalogue
    val items = remember(id) { mutableStateListOf<CatalogueHit>() }
    var done by remember(id) { mutableStateOf(false) }
    var total by remember(id) { mutableStateOf<Int?>(null) }
    val list = rememberLazyListState()
    LaunchedEffect(id) {
        repo.prepare()
        total = repo.families().firstOrNull { it.id == id }?.count
        val nearEnd by derivedStateOf {
            val last = list.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            last >= items.size - 30
        }
        snapshotFlow { nearEnd to items.size }.distinctUntilChanged().filter { it.first && !done }.collect {
            val page = repo.speciesOfFamily(id, items.size, PAGE)
            items.addAll(page)
            if (page.size < PAGE) done = true
        }
    }
    Column(Modifier.fillMaxSize().touchRipple()) {
        BackBar(name, total?.let { pluralStringResource(R.plurals.species_count, it, formatInt(it)) }, onBack)
        PrefetchImages(
            lastVisible = { list.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 },
            urlAt = { i -> items.getOrNull(i)?.photo?.thumbUrl },
        )
        LazyColumn(
            state = list,
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            itemsIndexed(items, key = { _, h -> h.id }) { _, h ->
                CatalogueListRow(h, complete = false, onClick = { onOpenSpecies(h.id) })
            }
        }
    }
}

private const val PAGE = 200
