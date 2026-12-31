package com.worldgreen.app.data.precision

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.net.ConnectivityManager
import android.os.Build
import android.os.Process
import android.util.Log
import androidx.core.content.edit
import com.worldgreen.app.domain.PackFile
import com.worldgreen.app.domain.PackManifest
import com.worldgreen.app.domain.PrecisionLimit
import com.worldgreen.app.domain.PrecisionRules
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

enum class PackError { NETWORK, MOBILE_DATA, SPACE, CORRUPT, SERVER }

sealed interface PackState {
    /** [partial] : octets déjà reçus, gardés pour reprendre. [missing] : place qui manque (erreur SPACE). */
    data class Absent(val partial: Long = 0, val error: PackError? = null, val missing: Long = 0) : PackState
    data class Downloading(val done: Long, val total: Long) : PackState
    data object Checking : PackState
    data object Ready : PackState
}

/** Mesures faites sur ce téléphone, sans photo ni résultat. */
data class PrecisionTiming(val photoMs: Long, val loadMs: Long)

/**
 * Pack facultatif du mode précision : téléchargé une fois, contrôlé, gardé dans le dossier privé de l'appli (hors sauvegarde),
 * supprimable. Rien n'est envoyé : c'est un simple téléchargement de fichiers publics.
 */
class PrecisionStore(private val context: Context) {
    private val prefs = context.getSharedPreferences("worldgreen_precision", Context.MODE_PRIVATE)
    private val dir = File(context.noBackupFilesDir, "precision")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val network = context.getSystemService(ConnectivityManager::class.java)
    private val http by lazy { OkHttpClient.Builder().connectTimeout(20, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS).build() }
    private var job: Job? = null
    /** Requête en cours : une pause la coupe sans attendre le réseau. */
    @Volatile private var call: Call? = null

    private fun read(name: String) = context.assets.open("precision/$name").bufferedReader().useLines { PackManifest.parse(it) }
    /** Version voulue par cette version de l'appli. */
    val manifest: PackManifest by lazy { read("pack.tsv") }
    /** Versions précédentes, encore utilisables telles quelles. */
    private val older: List<PackManifest> by lazy { listOf(read("pack-1.tsv")) }
    /** Pack contrôlé et en service ; peut être une version précédente tant que la mise à jour n'est pas finie. */
    @Volatile var installed: PackManifest? = PackManifest.installed(listOf(manifest) + older, prefs.getString(VERIFIED, null)) { file(it).length() }
        private set
    /** null : ce téléphone convient. */
    val limit: PrecisionLimit? by lazy { PrecisionRules.limit(Process.is64Bit(), memory().totalMem) }

    private val _state = MutableStateFlow(if (installed != null) PackState.Ready else PackState.Absent(received()))
    val state: StateFlow<PackState> = _state.asStateFlow()
    /** Mise à jour du pack en service : null = rien à faire, [PackState.Absent] = proposée. Seuls les fichiers changés sont téléchargés. */
    private val _update = MutableStateFlow(offer())
    val update: StateFlow<PackState?> = _update.asStateFlow()
    private val _enabled = MutableStateFlow(prefs.getBoolean(ENABLED, true))
    val enabled: StateFlow<Boolean> = _enabled.asStateFlow()
    private val _timing = MutableStateFlow(prefs.getLong(PHOTO_MS, 0).takeIf { it > 0 }?.let { PrecisionTiming(it, prefs.getLong(LOAD_MS, 0)) })
    val timing: StateFlow<PrecisionTiming?> = _timing.asStateFlow()
    /** L'appli s'est arrêtée pendant le dernier calcul : le mode reste coupé jusqu'à ce que l'utilisateur le relance. */
    private val _stopped = MutableStateFlow(prefs.getBoolean(RUNNING, false) && killed())
    val stopped: StateFlow<Boolean> = _stopped.asStateFlow()

    /** Fermée par l'utilisateur pendant un calcul : rien à signaler. Avant Android 11, la raison n'est pas connue : prudence. */
    private fun killed(): Boolean {
        if (Build.VERSION.SDK_INT < 30) return true
        val last = runCatching { context.getSystemService(ActivityManager::class.java).getHistoricalProcessExitReasons(null, 0, 1).firstOrNull() }.getOrNull() ?: return true
        return last.reason != ApplicationExitInfo.REASON_USER_REQUESTED && last.reason != ApplicationExitInfo.REASON_USER_STOPPED
    }

    /** Prêt à servir : pack contrôlé, mode activé, téléphone suffisant, pas d'arrêt brutal la dernière fois. */
    val usable: Boolean get() = installed != null && _enabled.value && limit == null && !_stopped.value

    fun file(name: String) = File(dir, name)
    private fun part(f: PackFile) = File(dir, f.name + ".part")
    private fun size(name: String) = file(name).length()
    private fun received() = manifest.files.sumOf { f -> size(f.name).takeIf { it == f.bytes } ?: part(f).length() }
    /** Octets à télécharger au total, et déjà reçus parmi eux. */
    private fun wanted(): Long = if (installed == null) manifest.bytes else manifest.missing(::size).sumOf { it.bytes }
    private fun got(): Long = if (installed == null) received() else manifest.missing(::size).sumOf { part(it).length() }
    val remaining: Long get() = (wanted() - got()).coerceAtLeast(0)
    private fun offer(error: PackError? = null, missing: Long = 0): PackState? =
        if (installed == null || installed?.stamp == manifest.stamp) null else PackState.Absent(got(), error, missing)

    fun memory() = ActivityManager.MemoryInfo().also { context.getSystemService(ActivityManager::class.java).getMemoryInfo(it) }
    fun onMobileData(): Boolean = network.activeNetwork != null && network.isActiveNetworkMetered

    fun setEnabled(on: Boolean) {
        prefs.edit { putBoolean(ENABLED, on); if (on) putBoolean(RUNNING, false) }
        _enabled.value = on; if (on) _stopped.value = false
    }

    /** Encadre le calcul : si l'appli est fermée par le système entre les deux, le prochain démarrage le sait. */
    internal fun running(on: Boolean) = prefs.edit(commit = true) { putBoolean(RUNNING, on) }

    internal fun measured(t: PrecisionTiming) {
        prefs.edit { putLong(PHOTO_MS, t.photoMs); putLong(LOAD_MS, t.loadMs) }
        _timing.value = t
    }

    /** Première installation ou mise à jour. [mobileData] : accord explicite de l'utilisateur pour ce téléchargement-ci. */
    @Synchronized
    fun download(mobileData: Boolean) {
        val updating = installed != null
        if (limit != null || job?.isActive == true || (updating && _update.value == null)) return
        fun show(s: PackState) { if (updating) _update.value = s else _state.value = s }
        fun stop(error: PackError? = null, missing: Long = 0) { (if (updating) offer(error, missing) else PackState.Absent(received(), error, missing))?.let { show(it) } }
        job = scope.launch {
            val total = wanted()
            show(PackState.Downloading(got(), total))
            try {
                fetchAll(mobileData, total, ::show)
                // Jusqu'ici, l'ancien pack n'a pas été touché : la bascule se fait en une seule écriture.
                prefs.edit(commit = true) { putString(VERIFIED, manifest.stamp); if (!updating) { putBoolean(ENABLED, true); putBoolean(RUNNING, false) } }
                installed = manifest
                if (!updating) { _enabled.value = true; _stopped.value = false }
                _update.value = null; _state.value = PackState.Ready
                clean()
            } catch (e: CancellationException) {
                stop(); throw e
            } catch (e: Stop) {
                stop(e.error, e.missing)
            } catch (e: Exception) {
                Log.w(TAG, "téléchargement interrompu (${e.javaClass.simpleName})")
                val missing = missing(total)
                stop(if (missing > 0) PackError.SPACE else PackError.NETWORK, missing)
            }
        }
    }

    /** Fichiers d'une version précédente. */
    private fun clean() { dir.listFiles()?.forEach { x -> if (manifest.files.none { it.name == x.name }) x.delete() } }

    /** Arrête en gardant ce qui est reçu. */
    fun pause() { job?.cancel(); call?.cancel() }

    fun delete(then: () -> Unit = {}) {
        val running = job
        scope.launch {
            running?.cancel(); call?.cancel(); running?.join()
            prefs.edit(commit = true) { remove(VERIFIED); remove(RUNNING); remove(PHOTO_MS); remove(LOAD_MS) }
            installed = null; dir.deleteRecursively()
            _stopped.value = false; _timing.value = null; _state.value = PackState.Absent(); _update.value = null
            then()
        }
    }

    private class Stop(val error: PackError, val missing: Long = 0) : Exception()

    private fun missing(total: Long): Long { dir.mkdirs(); return PrecisionRules.missingSpace(total, got(), dir.usableSpace) }

    private suspend fun fetchAll(mobileData: Boolean, total: Long, show: (PackState) -> Unit) {
        missing(total).let { if (it > 0) throw Stop(PackError.SPACE, it) }
        val todo = manifest.missing(::size)
        // Fichiers déjà en place : comptés pour une première installation, absents du total d'une mise à jour.
        var before = total - todo.sumOf { it.bytes }
        for (f in todo) {
            var tries = 0
            while (part(f).length() < f.bytes) {
                val start = part(f).length()
                try { fetch(f, mobileData) { show(PackState.Downloading(before + it, total)) } } catch (e: IOException) {
                    currentCoroutineContext().ensureActive()
                    missing(total).let { if (it > 0) throw Stop(PackError.SPACE, it) }
                    // Coupure : quelques nouvelles tentatives, comptées seulement quand rien n'avance.
                    if (part(f).length() > start) tries = 0
                    if (++tries > RETRIES) throw e
                    Log.i(TAG, "coupure à ${part(f).length()} octets, reprise $tries")
                    delay(1_500L * tries)
                }
            }
            show(PackState.Checking)
            if (sha256(part(f)) != f.sha256) { part(f).delete(); Log.w(TAG, "empreinte refusée : ${f.name}"); throw Stop(PackError.CORRUPT) }
            check(part(f).renameTo(file(f.name))) { "renommage impossible" }
            before += f.bytes
            show(PackState.Downloading(before, total))
        }
    }

    private suspend fun fetch(f: PackFile, mobileData: Boolean, progress: (Long) -> Unit) {
        val p = part(f); val asked = p.length()
        if (!mobileData && onMobileData()) throw Stop(PackError.MOBILE_DATA)
        val req = Request.Builder().url(f.url).header("Accept-Encoding", "identity").apply { if (asked > 0) header("Range", "bytes=$asked-") }.build()
        val c = http.newCall(req).also { call = it }
        currentCoroutineContext().ensureActive()
        try {
            c.execute().use { r ->
                if (r.code == 416) { p.delete(); throw IOException("reprise refusée") }
                val at = PrecisionRules.resumeAt(r.code, r.header("Content-Range"), asked, f.bytes)
                    ?: if (r.code in 500..599 || r.code == 429 || r.code == 408) throw IOException("serveur ${r.code}") else throw Stop(PackError.SERVER)
                if (at > 0) Log.i(TAG, "reprise à $at octets")
                FileOutputStream(p, at > 0).use { out ->
                    val src = r.body!!.byteStream(); val buf = ByteArray(128 * 1024)
                    var done = at; var shown = 0L
                    while (true) {
                        val n = src.read(buf); if (n < 0) break
                        if (done + n > f.bytes) { out.close(); p.delete(); throw Stop(PackError.CORRUPT) }
                        out.write(buf, 0, n); done += n
                        if (done - shown > 1_000_000) {
                            shown = done; currentCoroutineContext().ensureActive()
                            // Passage du Wi-Fi aux données mobiles en cours de route : on s'arrête, rien n'est perdu.
                            if (!mobileData && onMobileData()) throw Stop(PackError.MOBILE_DATA)
                            progress(done)
                        }
                    }
                    out.fd.sync()
                }
                if (p.length() < f.bytes) throw IOException("fin prématurée")
            }
        } finally { call = null }
    }

    private suspend fun sha256(f: File): String {
        val md = MessageDigest.getInstance("SHA-256"); val buf = ByteArray(256 * 1024)
        f.inputStream().use { s -> while (true) { currentCoroutineContext().ensureActive(); val n = s.read(buf); if (n < 0) break; md.update(buf, 0, n) } }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    private companion object {
        const val TAG = "PrecisionStore"
        const val ENABLED = "enabled"; const val VERIFIED = "verified"; const val RUNNING = "running"; const val PHOTO_MS = "photo_ms"; const val LOAD_MS = "load_ms"
        const val RETRIES = 4
    }
}
