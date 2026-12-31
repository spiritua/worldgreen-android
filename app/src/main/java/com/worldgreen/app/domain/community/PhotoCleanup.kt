package com.worldgreen.app.domain.community

/** Photos du compte sur le serveur. null : pas de réponse, on ne sait rien. */
interface PhotoServer {
    suspend fun stored(): Set<String>?
    /** Photos encore attachées à une observation. */
    suspend fun used(): Set<String>?
    suspend fun delete(names: List<String>)
}

/**
 * Efface les photos en attente et rend celles qu'il faudra réessayer. Le résultat est vérifié en relisant la liste : le serveur
 * répond « réussi » même quand il n'a rien effacé. Une photo encore attachée à une observation n'est jamais effacée : elle
 * sort de l'attente (l'observation n'a finalement pas été supprimée).
 */
suspend fun cleanPhotos(waiting: Set<String>, server: PhotoServer): Set<String> {
    if (waiting.isEmpty()) return emptySet()
    val present = waiting intersect (server.stored() ?: return waiting)
    if (present.isEmpty()) return emptySet()
    val todo = present - (server.used() ?: return waiting)
    if (todo.isEmpty()) return emptySet()
    server.delete(todo.toList())
    return todo intersect (server.stored() ?: return todo)
}
