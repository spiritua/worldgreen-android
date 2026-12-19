package com.worldgreen.app.data.catalogue

import com.worldgreen.app.data.images.PhotoRepository
import com.worldgreen.app.data.images.WebPhoto
import java.net.URLEncoder
import java.security.MessageDigest

/**
 * Photos précalculées du catalogue (table `photo`, scripts/build_catalogue.py) : les adresses sont
 * reconstruites ici, sans aucun appel d'API ; les images sont chargées directement depuis les CDN.
 *
 * src : 0 iNaturalist Open Data, 1 Wikidata (fichier Commons), 2 catégorie Wikimedia Commons, 3 GBIF.
 * kind : 0 photo, 1 planche d'herbier / spécimen, 2 illustration ancienne.
 */
object CataloguePhotos {
    private const val INAT = "https://inaturalist-open-data.s3.amazonaws.com/photos/"
    private const val COMMONS = "https://upload.wikimedia.org/wikipedia/commons/"
    private const val GBIF = "https://api.gbif.org/v1/image/cache/"

    fun build(src: Int, pid: Long?, ref: String?, width: Int?, license: String, author: String, kind: Int): WebPhoto? {
        if (author.isBlank() || license.isBlank()) return null
        return when (src) {
            0 -> {
                val id = pid ?: return null
                val ext = ref?.takeIf { it.matches(Regex("[a-zA-Z0-9]{2,5}")) } ?: "jpg"
                val attribution = if (license.equals("CC0", true)) "$author, no rights reserved (CC0)"
                else "(c) $author, some rights reserved ($license)"
                WebPhoto(
                    thumbUrl = "$INAT$id/small.$ext", url = "$INAT$id/large.$ext",
                    attribution = attribution, license = license,
                    pageUrl = "https://www.inaturalist.org/photos/$id", source = PhotoRepository.INAT, kind = kind,
                )
            }
            1, 2 -> {
                val file = ref?.trim()?.replace(' ', '_')?.takeIf { it.isNotEmpty() } ?: return null
                val md5 = MessageDigest.getInstance("MD5").digest(file.toByteArray()).joinToString("") { "%02x".format(it) }
                val enc = URLEncoder.encode(file, "UTF-8").replace("+", "%20")
                val dir = "${md5[0]}/${md5.substring(0, 2)}/"
                fun sized(px: Int) = if (width != null && width in 1..px) "$COMMONS$dir$enc"
                else "${COMMONS}thumb/$dir$enc/${px}px-$enc"
                WebPhoto(
                    thumbUrl = sized(330), url = sized(960), attribution = author, license = license,
                    pageUrl = "https://commons.wikimedia.org/wiki/File:$enc", source = PhotoRepository.COMMONS, kind = kind,
                )
            }
            3 -> {
                val key = pid ?: return null
                val md5 = ref?.takeIf { it.matches(Regex("[0-9a-f]{32}")) } ?: return null
                WebPhoto(
                    thumbUrl = "${GBIF}200x/occurrence/$key/media/$md5", url = "${GBIF}occurrence/$key/media/$md5",
                    attribution = author, license = license,
                    pageUrl = "https://www.gbif.org/occurrence/$key", source = PhotoRepository.GBIF, kind = kind,
                )
            }
            else -> null
        }
    }
}
