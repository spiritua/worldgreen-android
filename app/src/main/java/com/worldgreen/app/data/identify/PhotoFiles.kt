package com.worldgreen.app.data.identify

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import com.worldgreen.app.domain.CropSquare
import com.worldgreen.app.domain.Framing
import java.io.File
import java.io.InputStream
import kotlin.math.min

/** Cadre de visée au moment de la prise de vue (pixels de la vue d'aperçu). */
data class ViewFrame(val viewW: Float, val viewH: Float, val cx: Float, val cy: Float, val side: Float)

/**
 * Photos de travail de l'identification. Toute photo (appareil ou galerie) est redressée selon son orientation EXIF puis
 * réencodée : le fichier obtenu ne contient plus AUCUNE métadonnée (position GPS, date, modèle du téléphone).
 */
class PhotoFiles(private val context: Context) {
    private val dir get() = File(context.cacheDir, "identify").apply { mkdirs() }

    fun newCapture(): File = File(dir, "raw_${System.nanoTime()}.jpg")

    /** Photo prise : garde la zone du cadre. L'original est supprimé. */
    fun fromCapture(raw: File, frame: ViewFrame?): File = try {
        clean({ raw.inputStream() }) { w, h -> frame?.let { Framing.crop(it.viewW, it.viewH, it.cx, it.cy, it.side, w, h) } }
    } finally { raw.delete() }

    /** Photo choisie dans la galerie (Photo Picker) : image entière, sans ses métadonnées. */
    fun fromUri(uri: Uri): File = clean({ context.contentResolver.openInputStream(uri) ?: error("photo illisible") }) { _, _ -> null }

    private fun clean(open: () -> InputStream, crop: (Int, Int) -> CropSquare?): File {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        open().use { BitmapFactory.decodeStream(it, null, bounds) }
        check(bounds.outWidth > 0 && bounds.outHeight > 0) { "photo illisible" }
        val orientation = runCatching {
            open().use { ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL) }
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
        var sample = 1
        while (min(bounds.outWidth, bounds.outHeight) / (sample * 2) >= SHORT_SIDE) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample; inPreferredConfig = Bitmap.Config.ARGB_8888 }
        val raw = open().use { BitmapFactory.decodeStream(it, null, opts) } ?: error("photo illisible")
        var bmp = upright(raw, orientation)
        crop(bmp.width, bmp.height)?.let { c ->
            val cut = Bitmap.createBitmap(bmp, c.left, c.top, c.size, c.size)
            if (cut !== bmp) { bmp.recycle(); bmp = cut }
        }
        val out = File(dir, "photo_${System.nanoTime()}.jpg")
        out.outputStream().use { check(bmp.compress(Bitmap.CompressFormat.JPEG, 90, it)) }
        bmp.recycle()
        return out
    }

    private fun upright(b: Bitmap, orientation: Int): Bitmap {
        val m = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> m.setScale(-1f, 1f)
            ExifInterface.ORIENTATION_ROTATE_180 -> m.setRotate(180f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> m.setScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> { m.setRotate(90f); m.postScale(-1f, 1f) }
            ExifInterface.ORIENTATION_ROTATE_90 -> m.setRotate(90f)
            ExifInterface.ORIENTATION_TRANSVERSE -> { m.setRotate(-90f); m.postScale(-1f, 1f) }
            ExifInterface.ORIENTATION_ROTATE_270 -> m.setRotate(-90f)
            else -> return b
        }
        val r = Bitmap.createBitmap(b, 0, 0, b.width, b.height, m, true)
        if (r !== b) b.recycle()
        return r
    }

    /** Supprime les photos de travail (l'historique garde ses propres vignettes). */
    fun clear() { dir.listFiles()?.forEach { it.delete() } }

    private companion object { const val SHORT_SIDE = 1000 }
}
