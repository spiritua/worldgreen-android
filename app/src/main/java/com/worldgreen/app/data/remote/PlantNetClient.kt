package com.worldgreen.app.data.remote

import com.worldgreen.app.BuildConfig
import com.worldgreen.app.domain.IdRules
import com.worldgreen.app.domain.PlantNetError
import com.worldgreen.app.domain.PlantNetRules
import com.worldgreen.app.domain.PlantOrgan
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * API Pl@ntNet v2 : POST /v2/identify/all (doc : https://my.plantnet.org/doc/api/identify), 1 à 5 photos d'un même individu.
 *
 * Deux façons d'y accéder, choisies à la compilation :
 *  - directe : la clé est dans l'APK (BuildConfig.PLANTNET_API_KEY). Elle est donc EXTRACTIBLE : à réserver aux essais ;
 *  - par un serveur relais (PLANTNET_RELAY_URL) : l'appli envoie la même requête au relais, sans clé, et c'est lui qui l'ajoute.
 *
 * La clé voyage dans l'adresse de la requête : aucune adresse ni aucun message d'erreur brut n'est jamais écrit dans les journaux.
 */
class PlantNetClient(
    private val apiKey: String = BuildConfig.PLANTNET_API_KEY,
    private val relayUrl: String = BuildConfig.PLANTNET_RELAY_URL,
    private val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build(),
) {
    val available: Boolean get() = relayUrl.isNotBlank() || apiKey.isNotBlank()

    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true; explicitNulls = false }

    /** Photos déjà nettoyées (PhotoFiles) : aucune métadonnée n'est transmise. */
    suspend fun identify(photos: List<Pair<File, PlantOrgan>>, lang: String): PlantNetReply = withContext(Dispatchers.IO) {
        check(available) { "Pl@ntNet non configuré" }
        require(photos.size in 1..IdRules.MAX_PHOTOS)
        val body = MultipartBody.Builder().setType(MultipartBody.FORM).apply {
            photos.forEachIndexed { i, (f, organ) ->
                addFormDataPart("organs", organ.api)
                addFormDataPart("images", "photo$i.jpg", f.asRequestBody("image/jpeg".toMediaType()))
            }
        }.build()
        val base = relayUrl.trimEnd('/').ifBlank { "https://my-api.plantnet.org" }
        val url = "$base/v2/identify/all".toHttpUrl().newBuilder()
            .addQueryParameter("nb-results", IdRules.SHOWN.toString())
            .addQueryParameter("no-reject", "false")
            .addQueryParameter("lang", lang)
            .apply { if (relayUrl.isBlank()) addQueryParameter("api-key", apiKey) }
            .build()
        val (code, text) = try {
            http.newCall(Request.Builder().url(url).post(body).build()).execute().use { it.code to it.body?.string().orEmpty() }
        } catch (e: IOException) {
            return@withContext PlantNetReply.Failed(PlantNetError.NO_NETWORK)
        }
        PlantNetRules.errorOf(code)?.let { return@withContext PlantNetReply.Failed(it) }
        if (code == 404) return@withContext PlantNetReply.Ok(emptyList(), null) // « Species not found » : pas une plante, ou rien de probable
        val r = runCatching { json.decodeFromString<IdentifyResponse>(text) }.getOrNull()
            ?: return@withContext PlantNetReply.Failed(PlantNetError.SERVER)
        PlantNetReply.Ok(
            r.results.mapNotNull { x ->
                val sci = x.species?.scientificNameWithoutAuthor ?: return@mapNotNull null
                PlantNetMatch(sci, x.species.commonNames.firstOrNull(), x.score)
            },
            r.remainingIdentificationRequests,
        )
    }

    @Serializable private data class IdentifyResponse(val results: List<ResultDto> = emptyList(), val remainingIdentificationRequests: Int? = null)
    @Serializable private data class ResultDto(val score: Double = 0.0, val species: SpeciesDto? = null)
    @Serializable private data class SpeciesDto(val scientificNameWithoutAuthor: String? = null, val commonNames: List<String> = emptyList())
}

sealed interface PlantNetReply {
    /** [remaining] : requêtes restantes aujourd'hui pour l'appli entière. */
    data class Ok(val matches: List<PlantNetMatch>, val remaining: Int?) : PlantNetReply
    data class Failed(val error: PlantNetError) : PlantNetReply
}

/** [score] : 0..1, tel que rendu par Pl@ntNet. */
data class PlantNetMatch(val scientificName: String, val commonName: String?, val score: Double)
