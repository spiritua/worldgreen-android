package com.worldgreen.app.data.community

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import com.worldgreen.app.domain.community.CommunityParsing
import com.worldgreen.app.domain.community.Draft
import com.worldgreen.app.domain.community.jpegHasMetadata
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID

/**
 * Brouillons d'ajout, dans un fichier privé de l'appli (hors de la base Room, qui peut être recréée à une mise à jour) et
 * hors sauvegarde Android, car ils contiennent la position exacte.
 */
class DraftStore(private val context: Context) {
    private val dir get() = File(context.noBackupFilesDir, "communaute").apply { mkdirs() }
    private val file get() = File(dir, "brouillons.json")
    private val serializer = ListSerializer(Draft.serializer())
    private val lock = Mutex()
    private val _drafts = MutableStateFlow<List<Draft>>(emptyList())
    val drafts: StateFlow<List<Draft>> = _drafts
    private var loaded = false

    private suspend fun edit(change: (List<Draft>) -> List<Draft>) = lock.withLock {
        withContext(Dispatchers.IO) {
            if (!loaded) {
                _drafts.value = runCatching { CommunityParsing.json.decodeFromString(serializer, file.readText()) }.getOrElse {
                    if (file.exists()) file.renameTo(File(dir, "brouillons.illisible.json")) // jamais effacé en silence
                    emptyList()
                }
                loaded = true
            }
            val next = change(_drafts.value)
            if (next != _drafts.value) {
                val tmp = File(dir, "brouillons.tmp")
                tmp.writeText(CommunityParsing.json.encodeToString(serializer, next))
                check(tmp.renameTo(file)) { "écriture du brouillon impossible" }
                _drafts.value = next
            }
        }
    }

    suspend fun load() = edit { it }
    suspend fun save(d: Draft) = edit { l -> l.filter { it.id != d.id } + d }
    /** Met à jour un brouillon s'il existe encore ; [change] rend null pour l'effacer. */
    suspend fun update(id: String, change: (Draft) -> Draft?) = edit { l -> l.mapNotNull { if (it.id == id) change(it) else it } }

    suspend fun delete(id: String) {
        val d = _drafts.value.firstOrNull { it.id == id }
        edit { l -> l.filter { it.id != id } }
        d?.photoFile?.let { photo(it).delete() }
    }

    /* ---------------------------------------------------------------- photos */

    fun photo(name: String) = File(dir, name)
    fun newCapture() = File(File(context.cacheDir, "communaute").apply { mkdirs() }, "prise.jpg")

    /** Photo prête à partager, enregistrée dans le dossier des brouillons ; null si elle ne peut pas être préparée. */
    suspend fun importPhoto(uri: Uri): String? = withContext(Dispatchers.IO) {
        preparePhoto(context, uri, MAX_BYTES)?.let { jpeg -> runCatching { "${UUID.randomUUID()}.jpg".also { photo(it).writeBytes(jpeg) } }.getOrNull() }
    }

    private companion object { const val MAX_BYTES = 500_000 }
}

private const val MAX_PX = 1280

/**
 * Photo prête à envoyer : redressée, 1280 px au plus, [maxBytes] au plus, réencodée sans aucune métadonnée. null si elle
 * est illisible ou si des métadonnées subsistent.
 */
suspend fun preparePhoto(context: Context, uri: Uri, maxBytes: Int): ByteArray? = withContext(Dispatchers.IO) {
    runCatching {
        fun open() = context.contentResolver.openInputStream(uri) ?: error("photo illisible")
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        open().use { BitmapFactory.decodeStream(it, null, o) }
        check(o.outWidth > 0 && o.outHeight > 0)
        val turn = runCatching { open().use { ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1) } }.getOrDefault(1)
        var sample = 1
        while (maxOf(o.outWidth, o.outHeight) / (sample * 2) >= MAX_PX) sample *= 2
        val raw = open().use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample }) } ?: error("photo illisible")
        val k = minOf(1f, MAX_PX.toFloat() / maxOf(raw.width, raw.height))
        val m = Matrix().apply {
            postScale(k, k)
            when (turn) {
                ExifInterface.ORIENTATION_ROTATE_90 -> postRotate(90f)
                ExifInterface.ORIENTATION_ROTATE_180 -> postRotate(180f)
                ExifInterface.ORIENTATION_ROTATE_270 -> postRotate(270f)
                ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> postScale(-1f, 1f)
                ExifInterface.ORIENTATION_FLIP_VERTICAL -> postScale(1f, -1f)
                ExifInterface.ORIENTATION_TRANSPOSE -> { postRotate(90f); postScale(-1f, 1f) }
                ExifInterface.ORIENTATION_TRANSVERSE -> { postRotate(270f); postScale(-1f, 1f) }
            }
        }
        val bmp = Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, m, true)
        val jpeg = listOf(85, 75, 65, 50, 35).firstNotNullOfOrNull { q ->
            ByteArrayOutputStream().also { bmp.compress(Bitmap.CompressFormat.JPEG, q, it) }.toByteArray().takeIf { it.size <= maxBytes }
        } ?: error("photo trop lourde")
        check(!jpegHasMetadata(jpeg)) { "métadonnées présentes" }
        jpeg
    }.getOrNull()
}
