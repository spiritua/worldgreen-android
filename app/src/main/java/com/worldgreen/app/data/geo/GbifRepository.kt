package com.worldgreen.app.data.geo

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
import android.util.LruCache
import com.worldgreen.app.data.images.Net
import com.worldgreen.app.data.images.RateGate
import com.worldgreen.app.domain.BlurGrid
import com.worldgreen.app.domain.DensityPlan
import com.worldgreen.app.domain.GeoBox
import com.worldgreen.app.domain.GuardContext
import com.worldgreen.app.domain.LocationGuard
import com.worldgreen.app.domain.LocationPolicy
import com.worldgreen.app.domain.ObservationGuard
import com.worldgreen.app.domain.Precision
import com.worldgreen.app.domain.SafeObservation
import com.worldgreen.app.domain.TileId
import com.worldgreen.app.domain.boxAround
import com.worldgreen.app.domain.densityPlan
import com.worldgreen.app.domain.snap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.Cache
import okhttp3.CacheControl
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.File
import java.io.IOException
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.Calendar
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Espèce que l'appli a le droit de localiser. Seul moyen d'interroger GBIF pour une espèce : le constructeur est
 * privé et [of] refuse les plantes interdites, donc aucun écran ne peut contourner la règle.
 */
class LocatableSpecies private constructor(val taxon: GbifTaxon, val policy: LocationPolicy, val iucn: String?) {
    val plan: DensityPlan = checkNotNull(densityPlan(policy))

    companion object {
        fun of(taxon: GbifTaxon, names: List<String?>, family: String?, iucn: String?, localIucn: String?, ctx: GuardContext): LocatableSpecies? {
            val all = names + taxon.species + taxon.matchedName
            val families = listOf(family, taxon.family).distinct()
            val policies = families.map { LocationGuard.policy(all, it, listOfNotNull(iucn, localIucn), ctx) }
            if (LocationPolicy.FORBIDDEN in policies) return null
            return LocatableSpecies(taxon, if (LocationPolicy.BLURRED in policies) LocationPolicy.BLURRED else LocationPolicy.EXACT, iucn ?: localIucn)
        }
    }
}

sealed interface GbifResult<out T> {
    data class Ok<T>(val value: T) : GbifResult<T>
    data object Offline : GbifResult<Nothing>
    data object Failed : GbifResult<Nothing>
}

/** Observations contrôlées d'une zone. [total] : nombre annoncé par GBIF dans la zone demandée. */
@Serializable
data class ObservationSet(val total: Int, val items: List<SafeObservation>, val fetchedAt: Long, val examined: Int = 0)

/**
 * Localisations GBIF (api.gbif.org) : correspondance de nom, densité, observations, « Autour de moi ».
 * Chaque enregistrement passe par [ObservationGuard] avant de sortir d'ici ; le cache ne contient que des
 * observations déjà contrôlées, jamais la réponse brute.
 */
class GbifRepository(private val context: Context) {
    private val json = Json { ignoreUnknownKeys = true }
    private val gate = RateGate(250)
    private val dir get() = File(context.cacheDir, "gbif_observations").apply { mkdirs() }
    private val memory = LruCache<String, ObservationSet>(80)
    private val taxa = LruCache<String, GbifTaxon>(200)
    private val titles = LruCache<String, String>(200)
    private val prefs get() = context.getSharedPreferences("gbif", Context.MODE_PRIVATE)

    /** Tuiles de densité : cache HTTP de 40 Mo ; 24 h si le serveur ne précise rien. */
    private val tileClient: OkHttpClient by lazy {
        Net.client.newBuilder()
            .cache(Cache(File(context.cacheDir, "gbif_tiles"), 40L * 1024 * 1024))
            .addNetworkInterceptor { chain ->
                val r = chain.proceed(chain.request())
                if (r.header("Cache-Control") != null || r.header("Expires") != null) r
                else r.newBuilder().header("Cache-Control", "public, max-age=86400").build()
            }
            .build()
    }

    fun isOnline() = Net.isOnline(context)

    /* ---------------------------------------------------------------- réseau */

    /** Requête annulable : quitter l'écran ou déplacer la carte interrompt le téléchargement en cours. */
    private suspend fun OkHttpClient.await(req: Request): Response = suspendCancellableCoroutine { cont ->
        val call = newCall(req)
        cont.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) { if (cont.isActive) cont.resumeWithException(e) }
            override fun onResponse(call: Call, response: Response) {
                if (cont.isActive) cont.resume(response) else response.close()
            }
        })
    }

    private suspend fun text(path: String): GbifResult<String?> {
        if (!isOnline()) return GbifResult.Offline
        return try {
            gate.run {
                Net.client.await(Request.Builder().url(API + path).header("Accept", "application/json").build()).use { r ->
                    when {
                        r.isSuccessful -> GbifResult.Ok(withContext(Dispatchers.IO) { r.body?.string() }?.takeIf { it.isNotBlank() })
                        r.code == 404 -> GbifResult.Ok(null)
                        else -> { Log.w(TAG, "GBIF ${r.code}"); GbifResult.Failed }
                    }
                }
            }
        } catch (e: CancellationException) { throw e } catch (e: IOException) {
            Log.w(TAG, "GBIF injoignable", e)
            if (isOnline()) GbifResult.Failed else GbifResult.Offline
        }
    }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8").replace("+", "%20")

    /* ---------------------------------------------------------------- espèce */

    /** Taxon GBIF d'un nom accepté WCVP, à défaut d'un de ses synonymes. Ok(null) : inconnu de GBIF. */
    private suspend fun taxon(name: String, synonyms: List<String>): GbifResult<GbifTaxon?> {
        taxa.get(name)?.let { return GbifResult.Ok(it) }
        prefs.getString("t:$name", null)?.split('\t')?.let { p ->
            val key = p.getOrNull(0)?.toLongOrNull()
            if (key != null && p.size >= 4) return GbifResult.Ok(GbifTaxon(key, p[1], p[2], p[3].ifEmpty { null }).also { taxa.put(name, it) })
        }
        for (n in (listOf(name) + synonyms.filter { LocationGuard.speciesNameOrNull(it) == it }.take(3)).distinct()) {
            when (val r = text("species/match?strict=true&kingdom=Plantae&name=" + enc(n))) {
                is GbifResult.Ok -> r.value?.let { GbifParsing.match(it, n) }?.let { t ->
                    taxa.put(name, t)
                    prefs.edit().putString("t:$name", listOf(t.key, t.species, t.matchedName, t.family.orEmpty()).joinToString("\t")).apply()
                    return GbifResult.Ok(t)
                }
                GbifResult.Offline -> return GbifResult.Offline
                GbifResult.Failed -> return GbifResult.Failed
            }
        }
        return GbifResult.Ok(null)
    }

    /**
     * Espèce localisable, avec sa règle. Ok(null) : absente de GBIF, ou interdite. Si la catégorie UICN n'a pas pu
     * être lue (panne), l'espèce est floutée jusqu'à la prochaine lecture ; sans catégorie publiée, elle ne l'est pas.
     */
    suspend fun resolve(name: String, synonyms: List<String>, family: String?, localIucn: String?, ctx: GuardContext): GbifResult<LocatableSpecies?> {
        val names = listOf(name) + synonyms
        if (LocationGuard.isForbidden(names, ctx)) return GbifResult.Ok(null)
        val t = when (val r = taxon(name, synonyms)) {
            is GbifResult.Ok -> r.value ?: return GbifResult.Ok(null)
            GbifResult.Offline -> return GbifResult.Offline
            GbifResult.Failed -> return GbifResult.Failed
        }
        val cached = prefs.getString("i:${t.key}", null)
        val iucn = cached?.ifEmpty { null } ?: if (cached != null) null else when (val r = text("species/${t.key}/iucnRedListCategory")) {
            is GbifResult.Ok -> r.value?.let(GbifParsing::iucn).also { prefs.edit().putString("i:${t.key}", it.orEmpty()).apply() }
            else -> LocationGuard.UNREAD
        }
        return GbifResult.Ok(LocatableSpecies.of(t, names, family, iucn, localIucn, ctx))
    }

    /* ---------------------------------------------------------------- densité */

    /** Tuile de densité (hexagones). Ok(null) : aucune observation dans cette tuile. */
    suspend fun densityTile(sp: LocatableSpecies, t: TileId): GbifResult<Bitmap?> {
        if (t.z > sp.plan.maxTileZoom) return GbifResult.Ok(null)
        val url = "https://api.gbif.org/v2/map/occurrence/density/${t.z}/${t.x}/${t.y}@1x.png" +
            "?srs=EPSG:3857&taxonKey=${sp.taxon.key}&bin=hex&hexPerTile=${sp.plan.hexPerTile}&style=classic-noborder.poly"
        val req = Request.Builder().url(url)
        if (!isOnline()) req.cacheControl(CacheControl.Builder().onlyIfCached().maxStale(30, TimeUnit.DAYS).build())
        return try {
            tileClient.await(req.build()).use { r ->
                when {
                    r.code == 204 || r.code == 404 -> GbifResult.Ok(null)
                    r.isSuccessful -> withContext(Dispatchers.IO) {
                        val b = r.body?.bytes()
                        GbifResult.Ok(if (b == null || b.isEmpty()) null else BitmapFactory.decodeByteArray(b, 0, b.size))
                    }
                    r.code == 504 && !isOnline() -> GbifResult.Offline
                    else -> GbifResult.Failed
                }
            }
        } catch (e: CancellationException) { throw e } catch (e: IOException) { if (isOnline()) GbifResult.Failed else GbifResult.Offline }
    }

    /* ---------------------------------------------------------------- observations */

    private fun num(v: Double) = String.format(Locale.ROOT, "%.2f", v)

    private fun searchPath(box: GeoBox, extra: String, offset: Int) =
        "occurrence/search?checklistKey=$BACKBONE&hasCoordinate=true&hasGeospatialIssue=false&occurrenceStatus=PRESENT" +
            "&license=CC0_1_0&license=CC_BY_4_0&license=CC_BY_NC_4_0" +
            "&decimalLatitude=${num(box.south)},${num(box.north)}&decimalLongitude=${num(box.west)},${num(box.east)}" +
            "&limit=$PAGE&offset=$offset$extra"

    private suspend fun load(
        box: GeoBox, extra: String, cacheTag: String, pages: Int, keep: (SafeObservation) -> Boolean,
        expected: LocationPolicy?, ctx: GuardContext,
    ): GbifResult<ObservationSet> {
        val key = sha(cacheTag + searchPath(box, extra, pages))
        val cached = memory.get(key) ?: withContext(Dispatchers.IO) {
            runCatching { json.decodeFromString(ObservationSet.serializer(), File(dir, key).readText()) }.getOrNull()
        }
        // Les règles des fiches ont pu changer depuis l'enregistrement : le cache est recontrôlé.
        val safe = cached?.let { c -> c.copy(items = c.items.filter { !LocationGuard.isForbidden(listOf(it.species), ctx) }) }
        if (safe != null && System.currentTimeMillis() - safe.fetchedAt < TTL_MS) return GbifResult.Ok(safe.also { memory.put(key, it) })
        var total = 0
        var examined = 0
        val out = ArrayList<SafeObservation>()
        for (p in 0 until pages) {
            val r = text(searchPath(box, extra, p * PAGE))
            if (r !is GbifResult.Ok) return safe?.let { GbifResult.Ok(it) } ?: if (r is GbifResult.Offline) GbifResult.Offline else GbifResult.Failed
            val page = r.value?.let { t -> withContext(Dispatchers.Default) { GbifParsing.page(t) } } ?: return GbifResult.Failed
            total = page.total
            examined += page.records.size
            page.records.mapNotNullTo(out) { rec -> ObservationGuard.sanitize(rec, expected, ctx)?.takeIf(keep) }
            if ((p + 1) * PAGE >= page.total) break
        }
        val set = ObservationSet(total, ObservationGuard.mergeZones(out), System.currentTimeMillis(), examined)
        memory.put(key, set)
        withContext(Dispatchers.IO) {
            runCatching { File(dir, key).writeText(json.encodeToString(ObservationSet.serializer(), set)); trim() }
        }
        return GbifResult.Ok(set)
    }

    /** Observations d'une espèce dans la zone affichée. */
    suspend fun observations(sp: LocatableSpecies, view: GeoBox, ctx: GuardContext): GbifResult<ObservationSet> {
        val blurred = sp.policy != LocationPolicy.EXACT
        val box = if (blurred) BlurGrid.align(view) else gridFor(view).let { snap(view, it, it) }
        return load(box, "&taxonKey=${sp.taxon.key}", sp.policy.name, 1, { true }, sp.policy, ctx)
    }

    private fun gridFor(v: GeoBox): Double = when (v.north - v.south) {
        in 0.0..0.08 -> 0.02
        in 0.08..0.4 -> 0.1
        else -> 0.5
    }

    /**
     * Espèces végétales autour d'un lieu. Deux requêtes : la première, alignée sur les mailles de floutage, trouve
     * tout ; la seconde, resserrée, ne garde que les espèces non floutées. Un résultat flouté de la requête
     * resserrée est jeté, car sa seule présence donnerait une position plus fine que la maille.
     */
    suspend fun nearby(lat: Double, lon: Double, ctx: GuardContext): GbifResult<Pair<ObservationSet, ObservationSet?>> = coroutineScope {
        val since = "&year=${Calendar.getInstance().get(Calendar.YEAR) - 20},${Calendar.getInstance().get(Calendar.YEAR)}"
        val plants = "&taxonKey=$PLANTAE$since"
        val wide = async { load(BlurGrid.align(boxAround(lat, lon, NEARBY_M)), plants, "near", 1, { true }, null, ctx) }
        val close = async {
            load(snap(boxAround(lat, lon, CLOSE_M), .01, .01), plants, "close", 2, { it.precision != Precision.BLURRED }, null, ctx)
        }
        when (val w = wide.await()) {
            is GbifResult.Ok -> GbifResult.Ok(w.value to (close.await() as? GbifResult.Ok)?.value)
            GbifResult.Offline -> { close.cancel(); GbifResult.Offline }
            GbifResult.Failed -> { close.cancel(); GbifResult.Failed }
        }
    }

    suspend fun datasetTitle(key: String): String? {
        titles.get(key)?.let { return it }
        val r = text("dataset/" + enc(key)) as? GbifResult.Ok ?: return null
        return r.value?.let(GbifParsing::datasetTitle)?.also { titles.put(key, it) }
    }

    private fun trim() {
        val files = dir.listFiles().orEmpty()
        if (files.size > 200) files.sortedBy { it.lastModified() }.take(files.size - 150).forEach { it.delete() }
    }

    private fun sha(s: String) = MessageDigest.getInstance("SHA-1").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }

    companion object {
        private const val TAG = "Gbif"
        private const val API = "https://api.gbif.org/v1/"
        /** GBIF Backbone, précisé pour que les clés numériques restent valables si GBIF change de taxonomie par défaut. */
        private const val BACKBONE = "d7dddbf4-2cf0-4f39-9b2a-bb099caae36c"
        private const val PLANTAE = 6
        private const val PAGE = 300
        private const val TTL_MS = 7L * 24 * 3600 * 1000
        /** Rayon de recherche autour de l'utilisateur, avant alignement sur les mailles. */
        const val NEARBY_M = 5_000.0
        private const val CLOSE_M = 1_500.0
    }
}
