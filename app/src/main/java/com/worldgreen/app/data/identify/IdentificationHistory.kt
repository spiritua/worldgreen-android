package com.worldgreen.app.data.identify

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
import com.worldgreen.app.domain.AnswerLevel
import com.worldgreen.app.domain.IdMethod
import com.worldgreen.app.domain.IdMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

/** Candidat mémorisé : [name] = nom scientifique (plante) ou clé du produit (fruit, légume). */
@Serializable data class SavedCandidate(val name: String, val score: Float, val common: String? = null, val produce: Boolean = false, val fragile: Boolean = false)

@Serializable
data class SavedIdentification(val id: Long, val mode: String, val method: String, val candidates: List<SavedCandidate>, val nothingSeen: Boolean = false,
    /** Ce qui avait été affirmé (null : entrée ancienne, rien n'est affirmé). */
    val level: AnswerLevel? = null, val genus: String? = null,
    /** Le mode précision avait répondu. */
    val precise: Boolean = false,
) {
    val idMode: IdMode get() = runCatching { IdMode.valueOf(mode) }.getOrDefault(IdMode.PLANT)
    val idMethod: IdMethod get() = runCatching { IdMethod.valueOf(method) }.getOrDefault(IdMethod.ON_DEVICE)
}

/**
 * Historique des identifications, sur ce téléphone seulement (dossier privé de l'appli, exclu des sauvegardes :
 * noBackupFilesDir). Aucune position n'est enregistrée. Chaque entrée, ou tout l'historique, peut être supprimée.
 */
class IdentificationHistory(context: Context) {
    private val dir = File(context.noBackupFilesDir, "identifications")
    private val index get() = File(dir, "index.json")
    private val json = Json { ignoreUnknownKeys = true }
    private val lock = Mutex()
    private val _items = MutableStateFlow<List<SavedIdentification>>(emptyList())
    val items: StateFlow<List<SavedIdentification>> = _items.asStateFlow()
    private var loaded = false

    suspend fun load() = lock.withLock { withContext(Dispatchers.IO) { ensure() } }

    private fun ensure() {
        if (loaded) return
        _items.value = runCatching { json.decodeFromString<List<SavedIdentification>>(index.readText()) }.getOrDefault(emptyList())
        loaded = true
    }

    fun photo(id: Long): File = File(dir, "$id.jpg")

    suspend fun save(item: SavedIdentification, photo: File) = lock.withLock {
        withContext(Dispatchers.IO) {
            ensure()
            runCatching {
                dir.mkdirs()
                if (!photo(item.id).exists()) thumb(photo, photo(item.id))
                val list = (listOf(item) + _items.value.filter { it.id != item.id })
                list.drop(MAX).forEach { photo(it.id).delete() }
                write(list.take(MAX))
            }.onFailure { Log.w("Historique", "enregistrement impossible", it) }
            Unit
        }
    }

    suspend fun delete(id: Long) = lock.withLock {
        withContext(Dispatchers.IO) { ensure(); photo(id).delete(); write(_items.value.filter { it.id != id }) }
    }

    suspend fun clear() = lock.withLock {
        withContext(Dispatchers.IO) { dir.deleteRecursively(); loaded = true; _items.value = emptyList() }
    }

    private fun write(list: List<SavedIdentification>) {
        dir.mkdirs()
        val tmp = File(dir, "index.tmp")
        tmp.writeText(json.encodeToString(list))
        check(tmp.renameTo(index)) { "renommage impossible" }
        _items.value = list
    }

    private fun thumb(src: File, dst: File) {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(src.path, o)
        var s = 1
        while (minOf(o.outWidth, o.outHeight) / (s * 2) >= 420) s *= 2
        val b = BitmapFactory.decodeFile(src.path, BitmapFactory.Options().apply { inSampleSize = s }) ?: return
        dst.outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 82, it) }
        b.recycle()
    }

    private companion object { const val MAX = 200 }
}
