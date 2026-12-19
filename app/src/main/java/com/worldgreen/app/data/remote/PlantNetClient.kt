package com.worldgreen.app.data.remote

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.worldgreen.app.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Client minimal de l'API Pl@ntNet v2 : POST /v2/identify/all (multipart « images » + « organs »).
 * Doc : https://my.plantnet.org/doc — la clé vient de local.properties via BuildConfig.PLANTNET_API_KEY.
 */
class PlantNetClient(
    private val apiKey: String = BuildConfig.PLANTNET_API_KEY,
    private val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build(),
) {
    val hasKey: Boolean get() = apiKey.isNotBlank()

    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true; explicitNulls = false }

    /** @throws IOException en cas d'erreur réseau ou de réponse HTTP non 2xx. */
    suspend fun identify(photo: File, lang: String): List<PlantNetMatch> = withContext(Dispatchers.IO) {
        check(hasKey) { "PLANTNET_API_KEY absente" }
        val jpeg = downscale(photo)
        val body = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart("images", "photo.jpg", jpeg.toRequestBody("image/jpeg".toMediaType()))
            .addFormDataPart("organs", "auto")
            .build()
        // La clé est passée en paramètre « api-key », comme l'exige l'API Pl@ntNet.
        val url = "https://my-api.plantnet.org/v2/identify/all?include-related-images=false&no-reject=false" +
            "&nb-results=3&lang=$lang&api-key=$apiKey"
        val request = Request.Builder().url(url).post(body).build()
        http.newCall(request).execute().use { resp ->
            val text = resp.body?.string().orEmpty()
            if (resp.code == 404) return@withContext emptyList() // « Species not found »
            if (!resp.isSuccessful) throw IOException("Pl@ntNet HTTP ${resp.code}")
            json.decodeFromString<IdentifyResponse>(text).results.mapNotNull { r ->
                val sp = r.species ?: return@mapNotNull null
                val sci = sp.scientificNameWithoutAuthor ?: return@mapNotNull null
                PlantNetMatch(
                    scientificName = sci,
                    author = sp.scientificNameAuthorship,
                    commonName = sp.commonNames.firstOrNull(),
                    family = sp.family?.scientificNameWithoutAuthor,
                    score = r.score,
                )
            }
        }
    }

    /** Réduit la photo (≤ 1280 px, JPEG 85) pour un envoi rapide. */
    private fun downscale(file: File): ByteArray {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= 1280) sample *= 2
        val bmp = BitmapFactory.decodeFile(file.absolutePath, BitmapFactory.Options().apply { inSampleSize = sample })
            ?: return file.readBytes()
        return ByteArrayOutputStream().use { out ->
            bmp.compress(Bitmap.CompressFormat.JPEG, 85, out)
            bmp.recycle()
            out.toByteArray()
        }
    }

    @Serializable private data class IdentifyResponse(val results: List<ResultDto> = emptyList())
    @Serializable private data class ResultDto(val score: Double = 0.0, val species: SpeciesDto? = null)
    @Serializable private data class SpeciesDto(
        val scientificNameWithoutAuthor: String? = null,
        val scientificNameAuthorship: String? = null,
        val commonNames: List<String> = emptyList(),
        val family: TaxonDto? = null,
    )
    @Serializable private data class TaxonDto(val scientificNameWithoutAuthor: String? = null)
}

data class PlantNetMatch(
    val scientificName: String,
    val author: String?,
    val commonName: String?,
    val family: String?,
    /** 0..1 */
    val score: Double,
)
