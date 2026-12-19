package com.worldgreen.app.data.catalogue

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.util.Log
import com.worldgreen.app.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/** Données publiques récupérées à la demande (Wikipédia / Wikimedia Commons / Wikidata), mises en cache. */
data class Enrichment(
    val summary: String?,
    val summaryLang: String?,
    val pageTitle: String?,
    val pageUrl: String?,
    val imageFile: String?,
    val imageArtist: String?,
    val imageLicense: String?,
    val imagePageUrl: String?,
    val vernacularFr: List<String>,
    val vernacularEn: List<String>,
    val wikidataId: String?,
    val fetchedAt: Long,
) {
    val isEmpty: Boolean get() = summary == null && imageFile == null && vernacularFr.isEmpty() && vernacularEn.isEmpty()
}

/**
 * Enrichissement facultatif d'une fiche catalogue quand le téléphone est en ligne.
 * Tout est mis en cache dans le stockage interne ; hors ligne, le cache (s'il existe) est utilisé.
 * Rien n'est inventé : seuls des contenus publics, avec leur crédit et leur licence, sont affichés.
 */
class OnlineEnrichment(private val context: Context) {
    private val http = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()
    private val dir get() = File(context.filesDir, "enrich").apply { mkdirs() }
    private val ua = "WorldGreen/${BuildConfig.VERSION_NAME} (Android; ${BuildConfig.APPLICATION_ID}) okhttp"

    fun isOnline(): Boolean {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return false
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }

    private fun key(name: String): String =
        MessageDigest.getInstance("SHA-1").digest(name.trim().lowercase().toByteArray())
            .joinToString("") { "%02x".format(it) }.take(24)

    /** Cache seul (instantané, hors ligne). */
    suspend fun cached(name: String): Enrichment? = withContext(Dispatchers.IO) {
        val f = File(dir, key(name) + ".json")
        if (!f.exists()) null else runCatching { fromJson(JSONObject(f.readText())) }.getOrNull()
    }

    /** Cache si récent, sinon réseau (si en ligne). Renvoie null si rien n'est disponible. */
    suspend fun get(name: String, lang: String): Enrichment? = withContext(Dispatchers.IO) {
        val cached = cached(name)
        val age = cached?.let { System.currentTimeMillis() - it.fetchedAt } ?: Long.MAX_VALUE
        val maxAge = if (cached?.isEmpty == true) WEEK else 6 * WEEK
        if (cached != null && age < maxAge) return@withContext cached
        if (!isOnline()) return@withContext cached
        val fresh = runCatching { fetch(name, lang) }.onFailure { Log.w(TAG, "enrichissement « $name »", it) }.getOrNull()
            ?: return@withContext cached
        runCatching { File(dir, key(name) + ".json").writeText(toJson(fresh).toString()) }
        fresh
    }

    fun loadImage(path: String?, maxPx: Int = 1080): Bitmap? {
        val f = path?.let { File(it) }?.takeIf { it.exists() } ?: return null
        return runCatching {
            val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(f.path, o)
            var s = 1
            while (o.outWidth / (s * 2) >= maxPx || o.outHeight / (s * 2) >= maxPx) s *= 2
            BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = s })
        }.getOrNull()
    }

    /* ------------------------------------------------------------------ réseau */

    private fun getJson(url: String): JSONObject? {
        val req = Request.Builder().url(url).header("User-Agent", ua).header("Accept", "application/json").build()
        http.newCall(req).execute().use { r ->
            if (!r.isSuccessful) return null
            return JSONObject(r.body?.string() ?: return null)
        }
    }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8").replace("+", "%20")

    private fun fetch(name: String, lang: String): Enrichment {
        val langs = if (lang == "en") listOf("en", "fr") else listOf("fr", "en")

        // 1. Wikidata : élément dont le nom de taxon (P225) est exactement le nom scientifique.
        val qid = getJson(
            "https://www.wikidata.org/w/api.php?action=query&list=search&format=json&srlimit=1&srsearch=" +
                enc("haswbstatement:\"P225=$name\""),
        )?.optJSONObject("query")?.optJSONArray("search")?.optJSONObject(0)?.optString("title")?.takeIf { it.startsWith("Q") }

        val vernFr = ArrayList<String>()
        val vernEn = ArrayList<String>()
        val sitelinks = HashMap<String, String>()
        var p18: String? = null
        if (qid != null) {
            val ent = getJson(
                "https://www.wikidata.org/w/api.php?action=wbgetentities&format=json&props=claims%7Csitelinks" +
                    "&sitefilter=frwiki%7Cenwiki&ids=$qid",
            )?.optJSONObject("entities")?.optJSONObject(qid)
            val claims = ent?.optJSONObject("claims")
            claims?.optJSONArray("P1843")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val v = arr.optJSONObject(i)?.optJSONObject("mainsnak")?.optJSONObject("datavalue")?.optJSONObject("value") ?: continue
                    val text = v.optString("text").trim().takeIf { it.isNotEmpty() } ?: continue
                    when (v.optString("language")) {
                        "fr" -> if (text !in vernFr) vernFr += text
                        "en" -> if (text !in vernEn) vernEn += text
                    }
                }
            }
            p18 = claims?.optJSONArray("P18")?.optJSONObject(0)?.optJSONObject("mainsnak")
                ?.optJSONObject("datavalue")?.optString("value")?.takeIf { it.isNotBlank() }
            ent?.optJSONObject("sitelinks")?.let { sl ->
                for (l in listOf("fr", "en")) sl.optJSONObject("${l}wiki")?.optString("title")?.takeIf { it.isNotBlank() }?.let { sitelinks[l] = it }
            }
        }

        // 2. Résumé Wikipédia (langue de l'appli d'abord).
        var summary: String? = null
        var sumLang: String? = null
        var title: String? = null
        var pageUrl: String? = null
        var imageName: String? = null
        for (l in langs) {
            val t = sitelinks[l] ?: if (qid == null) name else null
            t ?: continue
            val s = getJson("https://$l.wikipedia.org/api/rest_v1/page/summary/${enc(t.replace(' ', '_'))}") ?: continue
            if (s.optString("type") == "disambiguation") continue
            val extract = s.optString("extract").trim()
            if (extract.isEmpty()) continue
            summary = extract; sumLang = l; title = s.optString("title", t)
            pageUrl = s.optJSONObject("content_urls")?.optJSONObject("mobile")?.optString("page")
                ?: "https://$l.wikipedia.org/wiki/${enc(t.replace(' ', '_'))}"
            imageName = s.optJSONObject("originalimage")?.optString("source")?.let(::fileNameOf)
            break
        }
        if (imageName == null) imageName = p18

        // 3. Photo : fichier Wikimedia Commons + auteur + licence.
        var imgPath: String? = null
        var artist: String? = null
        var license: String? = null
        var imgPage: String? = null
        if (imageName != null) {
            val info = getJson(
                "https://commons.wikimedia.org/w/api.php?action=query&format=json&prop=imageinfo" +
                    "&iiprop=url%7Cextmetadata&iiurlwidth=1080&titles=" + enc("File:$imageName"),
            )?.optJSONObject("query")?.optJSONObject("pages")?.let { pages ->
                pages.keys().asSequence().mapNotNull { pages.optJSONObject(it)?.optJSONArray("imageinfo")?.optJSONObject(0) }.firstOrNull()
            }
            if (info != null) {
                val meta = info.optJSONObject("extmetadata")
                artist = meta?.optJSONObject("Artist")?.optString("value")?.let(::stripHtml)?.takeIf { it.isNotBlank() }
                license = meta?.optJSONObject("LicenseShortName")?.optString("value")?.let(::stripHtml)?.takeIf { it.isNotBlank() }
                imgPage = info.optString("descriptionurl").takeIf { it.startsWith("https://") }
                val url = info.optString("thumburl").ifBlank { info.optString("url") }
                // Une photo n'est gardée qu'avec sa licence (sinon on ne peut pas créditer correctement).
                if (url.startsWith("https://") && license != null) imgPath = download(url, key(name) + ".img")
            }
        }

        return Enrichment(
            summary = summary, summaryLang = sumLang, pageTitle = title, pageUrl = pageUrl,
            imageFile = imgPath, imageArtist = artist, imageLicense = license, imagePageUrl = imgPage,
            vernacularFr = vernFr.take(8), vernacularEn = vernEn.take(8), wikidataId = qid,
            fetchedAt = System.currentTimeMillis(),
        )
    }

    private fun download(url: String, fileName: String): String? {
        val host = runCatching { url.toHttpUrl().host }.getOrNull() ?: return null
        if (!host.endsWith("wikimedia.org") && !host.endsWith("wikipedia.org")) return null
        val req = Request.Builder().url(url).header("User-Agent", ua).build()
        http.newCall(req).execute().use { r ->
            if (!r.isSuccessful) return null
            val body = r.body ?: return null
            if (body.contentLength() > 8_000_000) return null
            val f = File(dir, fileName)
            f.outputStream().use { out -> body.byteStream().copyTo(out) }
            return f.path
        }
    }

    private fun fileNameOf(url: String): String? =
        url.substringAfterLast('/').takeIf { it.isNotBlank() }?.let { runCatching { URLDecoder.decode(it, "UTF-8") }.getOrNull() }
            ?.replace('_', ' ')

    private fun stripHtml(s: String): String =
        s.replace(Regex("<[^>]*>"), "").replace("&amp;", "&").replace("&quot;", "\"").replace("&#039;", "'")
            .replace("&nbsp;", " ").replace(Regex("\\s+"), " ").trim().take(160)

    /* ------------------------------------------------------------------ cache JSON */

    private fun toJson(e: Enrichment) = JSONObject().apply {
        put("summary", e.summary); put("summaryLang", e.summaryLang); put("pageTitle", e.pageTitle); put("pageUrl", e.pageUrl)
        put("imageFile", e.imageFile); put("imageArtist", e.imageArtist); put("imageLicense", e.imageLicense)
        put("imagePageUrl", e.imagePageUrl); put("vernacularFr", e.vernacularFr.joinToString("\n"))
        put("vernacularEn", e.vernacularEn.joinToString("\n")); put("wikidataId", e.wikidataId); put("fetchedAt", e.fetchedAt)
    }

    private fun fromJson(o: JSONObject): Enrichment {
        fun s(k: String) = if (o.isNull(k)) null else o.optString(k).takeIf { it.isNotEmpty() }
        fun l(k: String) = s(k)?.split('\n')?.filter { it.isNotBlank() }.orEmpty()
        return Enrichment(
            s("summary"), s("summaryLang"), s("pageTitle"), s("pageUrl"), s("imageFile")?.takeIf { File(it).exists() },
            s("imageArtist"), s("imageLicense"), s("imagePageUrl"), l("vernacularFr"), l("vernacularEn"), s("wikidataId"),
            o.optLong("fetchedAt"),
        )
    }

    companion object {
        private const val TAG = "Enrichment"
        private const val WEEK = 7L * 24 * 3600 * 1000
    }
}
