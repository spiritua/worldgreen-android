package com.worldgreen.app.domain

/**
 * Le même aliment, dans le même état, figure souvent dans plusieurs tables (USDA, Ciqual, fiches vérifiées).
 * Une liste n'en montre qu'une fiche : la première des [variants] (de la préférée à la moins préférée) qui est présente dans
 * [list] et [usable] ; à défaut, la première présente. L'ordre de la liste est gardé et aucune valeur n'est mélangée.
 */
fun <T> onePerFood(list: List<T>, id: (T) -> String, variants: (T) -> List<String>, usable: (T) -> Boolean = { true }): List<T> {
    if (list.none { variants(it).size > 1 }) return list
    val present = list.associateBy(id)
    return list.filter { x ->
        val v = variants(x)
        if (v.size < 2) return@filter true
        val here = v.mapNotNull { present[it] }
        val chosen = here.firstOrNull(usable) ?: here.firstOrNull() ?: x
        id(chosen) == id(x)
    }
}
