package com.worldgreen.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import com.worldgreen.app.WorldGreenApp
import com.worldgreen.app.di.AppContainer

/** Accès au conteneur d'injection manuelle depuis un composable. */
@Composable
fun appContainer(): AppContainer = (LocalContext.current.applicationContext as WorldGreenApp).container
