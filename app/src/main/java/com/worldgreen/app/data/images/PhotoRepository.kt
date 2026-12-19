package com.worldgreen.app.data.images

import android.content.Context
import android.util.Log
import android.util.LruCache
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

/**
 * Photo publique avec son crédit. [thumbUrl] : petite image pour les listes ; [url] : image de fiche.
 * [license] : code court affiché (ex. « CC BY-NC 4.0 », « CC0 ») ; [attribution] : auteur tel que fourni
 * par la source ; [pageUrl] : page de la photo (crédit cliquable) ; [source] : « iNaturalist » ou
 * « Wikimedia Commons ».
 */
data class WebPhoto(
    val thumbUrl: String,
    val url: String,
    val attribution: String,
    val license: String,
    val pageUrl: String?,
    val source: String,
    /** 0 photo, 1 planche d'herbier / spécimen, 2 illustration ancienne (photos précalculées du catalogue). */
    val kind: Int = 0,
) {
    /** Ligne de crédit courte : auteur · licence · source. */
    val credit: String
        get() {
            // L'attribution iNaturalist mentionne déjà la licence (« … (CC BY-NC) ») : on ne la répète pas.
            val lic = license.takeUnless { attribution.contains("(CC", true) || attribution.contains("no rights reserved", true) }
            return listOfNotNull(attribution, lic, source).filter { it.isNotBlank() }.distinct().joinToString(" · ")
        }
}

/** Résultat mis en cache pour un nom (espèce ou aliment). */
data class PhotoSet(
    val photos: List<WebPhoto>,
    /** Taxon iNaturalist reconnu (null si aucun). */
    val inatTaxonId: Long?,
    /** Nom du taxon iNaturalist retenu (peut différer du nom demandé : synonyme accepté par iNaturalist). */
    val inatName: String?,
    /** La galerie complète (photos du taxon) a été demandée. */
    val gallery: Boolean,
    val fetchedAt: Long,
) {
    val first: WebPhoto? get() = photos.firstOrNull()
}

/**
 * Photos en ligne des plantes et des aliments.
 *
 * Plantes : iNaturalist d'abord (taxon dont le nom ou le terme reconnu est exactement le nom scientifique,
 * photos sous licence libre uniquement), puis Wikipédia (image de l'article) / Wikimedia Commons en repli.
 * Aliments : Wikipédia / Commons via le nom anglais ou le nom scientifique.
 *
 * Respect des services : iNaturalist ≤ 1 requête/s (file d'attente, pas de rafale), Wikimedia espacé de
 * 200 ms ; résultats (même vides) gardés sur disque : 6 semaines (1 semaine si rien n'a été trouvé).
 * Les images elles-mêmes sont mises en cache disque par Coil.
 */
class PhotoRepository(private val context: Context) {
    private val dir by lazy { File(context.filesDir, "webphotos").apply { mkdirs() } }
    private val memory = LruCache<String, PhotoSet>(800)
    private val locks = ConcurrentHashMap<String, Mutex>()
    private val inatGate = RateGate(1100)
    private val wikiGate = RateGate(200)

    /** Cache mémoire seul (instantané, pour éviter un clignotement en remontant une liste). */
    fun peek(kind: Kind, name: String): PhotoSet? = memory.get(key(kind, name))

    enum class Kind { PLANT, FOOD }

    /**
     * Photo principale (listes). Plantes : 1 à 2 requêtes iNaturalist au plus, puis repli Wikipédia.
     * Renvoie null hors ligne sans cache ou si aucune photo libre n'existe.
     */
    suspend fun thumb(kind: Kind, name: String, wikiTitle: String? = null): WebPhoto? =
        lookup(kind, name, wikiTitle, gallery = false)?.first

    /** Galerie (fiche) : jusqu'à 8 photos sous licence libre. */
    suspend fun gallery(kind: Kind, name: String, wikiTitle: String? = null): PhotoSet? =
        lookup(kind, name, wikiTitle, gallery = true)

    private suspend fun lookup(kind: Kind, rawName: String, wikiTitle: String?, gallery: Boolean): PhotoSet? {
        val name = rawName.trim()
        if (name.length < 2) return null
        val k = key(kind, name)
        memory.get(k)?.let { if (fresh(it) && (!gallery || it.gallery || kind == Kind.FOOD)) return it }
        return locks.getOrPut(k) { Mutex() }.withLock {
            withContext(Dispatchers.IO) {
                val cached = memory.get(k) ?: readDisk(k)?.also { memory.put(k, it) }
                if (cached != null && fresh(cached) && (!gallery || cached.gallery || kind == Kind.FOOD)) return@withContext cached
                if (!Net.isOnline(context)) return@withContext cached
                val result = try {
                    when (kind) {
                        Kind.PLANT -> fetchPlant(name, cached, gallery)
                        Kind.FOOD -> PhotoSet(wikiPhotos(wikiTitle ?: name, max = 1), null, null, true, now())
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "photos « $name »", e)
                    return@withContext cached
                }
                memory.put(k, result)
                writeDisk(k, result)
                result
            }
        }
    }

    private suspend fun fetchPlant(name: String, cached: PhotoSet?, gallery: Boolean): PhotoSet {
        // 1. Taxon iNaturalist (réutilise l'identifiant déjà trouvé si on complète seulement la galerie).
        var taxonId = cached?.inatTaxonId
        var taxonName = cached?.inatName
        val photos = ArrayList<WebPhoto>()
        if (taxonId == null || cached?.photos.isNullOrEmpty()) {
            val res = inatGate.run {
                getJson("https://api.inaturalist.org/v1/taxa?q=${enc(name)}&rank=species&per_page=10")
            }?.optJSONArray("results")
            val taxon = res?.let { arr ->
                (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }.firstOrNull { t ->
                    t.optString("name").equals(name, true) || t.optString("matched_term").equals(name, true)
                }
            }
            if (taxon != null) {
                taxonId = taxon.optLong("id").takeIf { it > 0 }
                taxonName = taxon.optString("name").takeIf { it.isNotBlank() }
                taxon.optJSONObject("default_photo")?.let(::inatPhoto)?.let(photos::add)
            }
        } else {
            photos += cached.photos.filter { it.source == INAT }
        }
        // 2. Photos du taxon (galerie de la fiche, ou si la photo par défaut n'est pas sous licence libre).
        var gotGallery = cached?.gallery == true
        if (taxonId != null && (gallery || photos.isEmpty()) && !gotGallery) {
            val tp = inatGate.run { getJson("https://api.inaturalist.org/v1/taxa/$taxonId") }
                ?.optJSONArray("results")?.optJSONObject(0)?.optJSONArray("taxon_photos")
            if (tp != null) {
                for (i in 0 until tp.length()) {
                    val p = tp.optJSONObject(i)?.optJSONObject("photo")?.let(::inatPhoto) ?: continue
                    if (photos.none { it.url == p.url }) photos += p
                }
            }
            gotGallery = true
        }
        // 3. Repli : image de l'article Wikipédia (fichier Commons avec auteur et licence).
        if (photos.isEmpty()) photos += wikiPhotos(name, max = 1)
        return PhotoSet(photos.take(8), taxonId, taxonName, gotGallery || taxonId == null, now())
    }

    /** Photo iNaturalist gardée seulement sous licence libre ; l'attribution fournie est toujours affichée. */
    private fun inatPhoto(p: JSONObject): WebPhoto? {
        val lic = p.optString("license_code").lowercase().takeIf { it in OPEN_INAT } ?: return null
        val square = p.optString("square_url").takeIf { it.startsWith("https://") } ?: return null
        val medium = p.optString("medium_url").takeIf { it.startsWith("https://") } ?: square
        val id = p.optLong("id")
        return WebPhoto(
            thumbUrl = square.replace("/square.", "/small."),
            url = medium.replace("/medium.", "/large."),
            attribution = p.optString("attribution").trim(),
            license = licenseLabel(lic),
            pageUrl = if (id > 0) "https://www.inaturalist.org/photos/$id" else null,
            source = INAT,
        )
    }

    /**
     * Image principale d'un article Wikipédia anglais (images libres uniquement : pilicense=free), puis
     * auteur et licence lus sur Wikimedia Commons. Sans licence connue, la photo n'est pas gardée.
     */
    private suspend fun wikiPhotos(title: String, max: Int): List<WebPhoto> {
        val page = wikiGate.run {
            getJson(
                "https://en.wikipedia.org/w/api.php?action=query&format=json&formatversion=2&redirects=1" +
                    "&prop=pageimages&piprop=name&pilicense=free&titles=" + enc(title),
            )
        }?.optJSONObject("query")?.optJSONArray("pages")?.optJSONObject(0) ?: return emptyList()
        val file = page.optString("pageimage").takeIf { it.isNotBlank() } ?: return emptyList()
        val info = wikiGate.run {
            getJson(
                "https://commons.wikimedia.org/w/api.php?action=query&format=json&formatversion=2&prop=imageinfo" +
                    "&iiprop=url%7Cextmetadata&iiurlwidth=960&titles=" + enc("File:$file"),
            )
        }?.optJSONObject("query")?.optJSONArray("pages")?.optJSONObject(0)?.optJSONArray("imageinfo")?.optJSONObject(0)
            ?: return emptyList()
        val meta = info.optJSONObject("extmetadata")
        fun m(k: String) = meta?.optJSONObject(k)?.optString("value")?.let(::stripHtml)?.takeIf { it.isNotBlank() }
        val license = m("LicenseShortName") ?: return emptyList()
        val big = info.optString("thumburl").ifBlank { info.optString("url") }.takeIf { it.startsWith("https://") } ?: return emptyList()
        val small = if (big.contains("/960px-")) big.replace("/960px-", "/330px-") else big
        return listOf(
            WebPhoto(
                thumbUrl = small, url = big,
                attribution = m("Artist") ?: m("Credit").orEmpty(),
                license = license,
                pageUrl = info.optString("descriptionurl").takeIf { it.startsWith("https://") },
                source = COMMONS,
            ),
        ).take(max)
    }

    /* ------------------------------------------------------------------ outils */

    private fun getJson(url: String): JSONObject? {
        val req = Request.Builder().url(url).header("Accept", "application/json").build()
        Net.client.newCall(req).execute().use { r ->
            if (!r.isSuccessful) {
                Log.w(TAG, "HTTP ${r.code} pour $url")
                return null
            }
            return JSONObject(r.body?.string() ?: return null)
        }
    }

    private fun fresh(s: PhotoSet): Boolean {
        val age = now() - s.fetchedAt
        return age in 0 until (if (s.photos.isEmpty()) WEEK else 6 * WEEK)
    }

    private fun key(kind: Kind, name: String): String =
        kind.name.first() + MessageDigest.getInstance("SHA-1").digest(name.trim().lowercase().toByteArray())
            .joinToString("") { "%02x".format(it) }.take(24)

    private fun readDisk(k: String): PhotoSet? = runCatching {
        val f = File(dir, "$k.json").takeIf { it.exists() } ?: return null
        val o = JSONObject(f.readText())
        if (o.optInt("v") != CACHE_VERSION) return null
        val arr = o.optJSONArray("photos") ?: JSONArray()
        PhotoSet(
            photos = (0 until arr.length()).mapNotNull { i ->
                val p = arr.optJSONObject(i) ?: return@mapNotNull null
                WebPhoto(
                    p.optString("thumb"), p.optString("url"), p.optString("attribution"), p.optString("license"),
                    p.optString("page").takeIf { it.isNotBlank() }, p.optString("source"),
                )
            },
            inatTaxonId = o.optLong("taxon").takeIf { it > 0 },
            inatName = o.optString("taxonName").takeIf { it.isNotBlank() },
            gallery = o.optBoolean("gallery"),
            fetchedAt = o.optLong("at"),
        )
    }.getOrNull()

    private fun writeDisk(k: String, s: PhotoSet) {
        runCatching {
            val o = JSONObject()
                .put("v", CACHE_VERSION).put("at", s.fetchedAt).put("gallery", s.gallery)
                .put("taxon", s.inatTaxonId ?: 0L).put("taxonName", s.inatName.orEmpty())
                .put("photos", JSONArray().apply {
                    s.photos.forEach { p ->
                        put(JSONObject().put("thumb", p.thumbUrl).put("url", p.url).put("attribution", p.attribution)
                            .put("license", p.license).put("page", p.pageUrl.orEmpty()).put("source", p.source))
                    }
                })
            File(dir, "$k.json").writeText(o.toString())
        }
    }

    companion object {
        private const val TAG = "PhotoRepository"
        private const val CACHE_VERSION = 1
        private const val WEEK = 7L * 24 * 3600 * 1000
        const val INAT = "iNaturalist"
        const val COMMONS = "Wikimedia Commons"
        const val GBIF = "GBIF"

        /** Licences iNaturalist acceptées (les variantes « ND » sont exclues : l'appli recadre les photos). */
        private val OPEN_INAT = setOf("cc0", "cc-by", "cc-by-sa", "cc-by-nc", "cc-by-nc-sa")

        private fun licenseLabel(code: String) = when (code) {
            "cc0" -> "CC0"
            else -> code.uppercase().replace("CC-", "CC ")
        }

        private fun now() = System.currentTimeMillis()
        private fun enc(s: String) = URLEncoder.encode(s, "UTF-8").replace("+", "%20")

        fun stripHtml(s: String): String =
            s.replace(Regex("<[^>]*>"), "").replace("&amp;", "&").replace("&quot;", "\"").replace("&#039;", "'")
                .replace("&#39;", "'").replace("&nbsp;", " ").replace(Regex("\\s+"), " ").trim().take(160)
    }
}
