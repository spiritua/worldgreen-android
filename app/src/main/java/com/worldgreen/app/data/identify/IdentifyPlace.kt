package com.worldgreen.app.data.identify

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import com.worldgreen.app.domain.GeoPrior
import com.worldgreen.app.domain.ZoneGrid
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/** Lieu pris en compte par l'identification. Sans choix de l'utilisateur : [Off]. */
sealed interface PlaceChoice {
    data object Off : PlaceChoice
    data object Position : PlaceChoice
    data class Country(val iso: String) : PlaceChoice
}

/** Lieu effectivement utilisé : [zones] vide = lieu inconnu, l'analyse n'en tient pas compte. */
class PlaceUse(val choice: PlaceChoice, val zones: Set<String>)

/**
 * Lieu de l'identification. La position n'est lue que si l'utilisateur l'a choisie ici ET l'a déjà autorisée ailleurs dans
 * l'appli (aucune demande n'est faite depuis cet écran). Elle est aussitôt réduite à une zone botanique ; ni la position ni la
 * zone ne sont enregistrées, envoyées ou écrites dans le journal.
 */
class IdentifyPlace(private val context: Context) {
    private val prefs = context.getSharedPreferences("worldgreen_identify", Context.MODE_PRIVATE)
    private val _choice = MutableStateFlow(read())
    val choice: StateFlow<PlaceChoice> = _choice.asStateFlow()
    /** L'utilisateur a-t-il déjà répondu, même par « ne pas tenir compte du lieu » ? */
    val answered: Boolean get() = prefs.contains(KEY)

    private val grid by lazy { ZoneGrid.parse(context.assets.open("$DIR/grille.bin").use { it.readBytes() }) }
    val countries: Map<String, Set<String>> by lazy { context.assets.open("$DIR/pays.tsv").bufferedReader().useLines { GeoPrior.countries(it) } }
    val prior: GeoPrior by lazy {
        context.assets.open("$DIR/zones.tsv").bufferedReader().useLines { z ->
            context.assets.open("$DIR/regions.tsv").bufferedReader().useLines { r -> GeoPrior.parse(z, r) }
        }
    }

    private fun read(): PlaceChoice = when (val v = prefs.getString(KEY, null)) {
        null, OFF -> PlaceChoice.Off
        POSITION -> PlaceChoice.Position
        else -> PlaceChoice.Country(v)
    }

    fun choose(c: PlaceChoice) {
        prefs.edit { putString(KEY, when (c) { PlaceChoice.Off -> OFF; PlaceChoice.Position -> POSITION; is PlaceChoice.Country -> c.iso }) }
        _choice.value = c
    }

    fun positionAllowed(): Boolean = listOf(Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION)
        .any { ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED }

    suspend fun current(): PlaceUse = withContext(Dispatchers.IO) {
        val c = _choice.value
        val zones = try {
            when (c) {
                PlaceChoice.Off -> emptySet()
                is PlaceChoice.Country -> countries[c.iso].orEmpty()
                PlaceChoice.Position -> if (positionAllowed()) locate()?.let { (la, lo) -> grid.zonesAt(la, lo) }.orEmpty() else emptySet()
            }
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) {
            Log.w("IdentifyPlace", "lieu indisponible (${e.javaClass.simpleName})"); emptySet()
        }
        PlaceUse(c, zones)
    }

    /** Dernière position connue, sinon une position approximative si elle arrive vite. */
    @SuppressLint("MissingPermission")
    private suspend fun locate(): Pair<Double, Double>? {
        val client = LocationServices.getFusedLocationProviderClient(context)
        suspend fun ask(task: () -> com.google.android.gms.tasks.Task<android.location.Location?>): Pair<Double, Double>? =
            suspendCancellableCoroutine { k ->
                task().addOnCompleteListener { t -> if (k.isActive) k.resume(if (t.isSuccessful) t.result?.let { it.latitude to it.longitude } else null) }
            }
        withTimeoutOrNull(1_000) { ask { client.lastLocation } }?.let { return it }
        val stop = CancellationTokenSource()
        return try { withTimeoutOrNull(2_500) { ask { client.getCurrentLocation(Priority.PRIORITY_BALANCED_POWER_ACCURACY, stop.token) } } } finally { stop.cancel() }
    }

    private companion object { const val KEY = "place"; const val OFF = "off"; const val POSITION = "position"; const val DIR = "identification" }
}
