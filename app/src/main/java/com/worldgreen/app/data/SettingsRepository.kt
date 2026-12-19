package com.worldgreen.app.data

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Réglages et succès simples (SharedPreferences), exposés en StateFlow pour Compose. */
class SettingsRepository(context: Context) {
    private val prefs = context.getSharedPreferences("worldgreen_settings", Context.MODE_PRIVATE)

    /** null = suit le système. */
    private val _dark = MutableStateFlow(if (prefs.contains(K_DARK)) prefs.getBoolean(K_DARK, false) else null)
    val dark: StateFlow<Boolean?> = _dark.asStateFlow()

    private val _visitedMap = MutableStateFlow(prefs.getBoolean(K_MAP, false))
    val visitedMap: StateFlow<Boolean> = _visitedMap.asStateFlow()

    private val _readMed = MutableStateFlow(prefs.getBoolean(K_MED, false))
    val readMed: StateFlow<Boolean> = _readMed.asStateFlow()

    private val _reported = MutableStateFlow(prefs.getBoolean(K_REPORTED, false))
    val reported: StateFlow<Boolean> = _reported.asStateFlow()

    fun setDark(value: Boolean) { prefs.edit { putBoolean(K_DARK, value) }; _dark.value = value }
    fun markVisitedMap() = flag(K_MAP, _visitedMap)
    fun markReadMed() = flag(K_MED, _readMed)
    fun markReported() = flag(K_REPORTED, _reported)

    /** Vue de l'Accueil : 0 = Plantes, 1 = Aliments (mémorisée comme dans le prototype). */
    var homePage: Int
        get() = prefs.getInt(K_HOME_PAGE, 0).coerceIn(0, 1)
        set(v) = prefs.edit { putInt(K_HOME_PAGE, v.coerceIn(0, 1)) }

    /** Loupe flottante : bord d'aimantation (true = gauche) et hauteur en dp (null = position par défaut, en bas). */
    var lensLeft: Boolean
        get() = prefs.getBoolean(K_LENS_LEFT, false)
        set(v) = prefs.edit { putBoolean(K_LENS_LEFT, v) }
    var lensYDp: Float?
        get() = if (prefs.contains(K_LENS_Y)) prefs.getFloat(K_LENS_Y, 0f) else null
        set(v) = prefs.edit { if (v == null) remove(K_LENS_Y) else putFloat(K_LENS_Y, v) }

    /** Fiche aliment : mode professionnel (tableau complet + copie). */
    private val _foodPro = MutableStateFlow(prefs.getBoolean(K_FOOD_PRO, false))
    val foodPro: StateFlow<Boolean> = _foodPro.asStateFlow()
    fun setFoodPro(value: Boolean) { prefs.edit { putBoolean(K_FOOD_PRO, value) }; _foodPro.value = value }

    /** Intensité des animations : « soft » (douce), « signature » (défaut) ou « extreme ». */
    private val _motionLevel = MutableStateFlow(prefs.getString(K_MOTION, null) ?: "signature")
    val motionLevel: StateFlow<String> = _motionLevel.asStateFlow()
    fun setMotionLevel(value: String) { prefs.edit { putString(K_MOTION, value) }; _motionLevel.value = value }

    var importedDataVersion: Int
        get() = prefs.getInt(K_DATA, 0)
        set(v) = prefs.edit { putInt(K_DATA, v) }

    private fun flag(key: String, state: MutableStateFlow<Boolean>) {
        if (!state.value) { prefs.edit { putBoolean(key, true) }; state.value = true }
    }

    private companion object {
        const val K_DARK = "dark"
        const val K_MAP = "visited_map"
        const val K_MED = "read_med"
        const val K_REPORTED = "reported"
        const val K_DATA = "data_version"
        const val K_HOME_PAGE = "home_page"
        const val K_LENS_LEFT = "lens_left"
        const val K_LENS_Y = "lens_y_dp"
        const val K_FOOD_PRO = "food_pro"
        const val K_MOTION = "motion_level"
    }
}
