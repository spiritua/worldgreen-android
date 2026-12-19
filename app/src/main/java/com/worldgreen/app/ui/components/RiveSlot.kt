package com.worldgreen.app.ui.components

import android.annotation.SuppressLint
import androidx.annotation.RawRes
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import app.rive.Fit
import app.rive.Rive
import app.rive.RiveFileSource
import app.rive.rememberRiveFile
import app.rive.rememberRiveWorkerOrNull
import app.rive.Result as RiveResult

/**
 * Emplacement d'animation Rive (runtime app.rive:rive-android, nouvelle API Compose `app.rive.*`).
 *
 * Comment l'utiliser :
 *  1. Créer l'animation dans l'éditeur Rive (https://rive.app) et l'exporter en `.riv`.
 *  2. La copier dans `app/src/main/res/raw/` avec un nom en minuscules, ex. `wg_mascotte.riv`
 *     (aucun fichier n'est fourni : le dossier res/raw est volontairement vide).
 *  3. Le Profil l'affiche automatiquement à la place de l'avatar grâce à [rememberOptionalRaw]("wg_mascotte").
 *     Ailleurs : `RiveSlot(R.raw.mon_fichier, Modifier.size(120.dp))`.
 *
 * En cas d'échec (fichier invalide, GPU indisponible), [fallback] est affiché.
 */
@Composable
fun RiveSlot(
    @RawRes resId: Int,
    modifier: Modifier = Modifier,
    fallback: @Composable () -> Unit = {},
) {
    val worker = rememberRiveWorkerOrNull()
    if (worker == null) { Box(modifier) { fallback() }; return }
    when (val file = rememberRiveFile(RiveFileSource.RawRes.from(resId), worker)) {
        is RiveResult.Success -> Rive(file = file.value, modifier = modifier, playing = true, fit = Fit.Contain())
        is RiveResult.Loading -> Box(modifier)
        is RiveResult.Error -> Box(modifier) { fallback() }
    }
}

/** Renvoie l'id d'une ressource res/raw/<name> si elle existe, sinon null (pas de fichier inventé). */
@SuppressLint("DiscouragedApi")
@Composable
fun rememberOptionalRaw(name: String): Int? {
    val context = LocalContext.current
    return remember(name) {
        context.resources.getIdentifier(name, "raw", context.packageName).takeIf { it != 0 }
    }
}
