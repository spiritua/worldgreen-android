package com.worldgreen.app.data.securite

import android.content.Context
import android.util.Log
import com.worldgreen.app.domain.FoodSafety
import com.worldgreen.app.domain.PartRule
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Parties à risque des plantes alimentaires, avec leurs sources. Illisible : les alertes d'origine restent telles quelles. */
class FoodSafetyRepository private constructor(private val context: Context) {
    private val table: Map<String, PartRule> by lazy {
        runCatching { FoodSafety.parse(context.assets.open("securite/parties.json").bufferedReader().use { it.readText() }) }
            .onFailure { Log.e("Securite", "parties.json illisible", it) }.getOrDefault(emptyMap())
    }

    suspend fun all(): Map<String, PartRule> = withContext(Dispatchers.IO) { table }

    suspend fun rule(accepted: String?): PartRule? = accepted?.let { all()[it.trim()] }

    companion object {
        @Volatile private var instance: FoodSafetyRepository? = null
        fun get(context: Context): FoodSafetyRepository = instance ?: synchronized(this) {
            instance ?: FoodSafetyRepository(context.applicationContext).also { instance = it }
        }
    }
}
