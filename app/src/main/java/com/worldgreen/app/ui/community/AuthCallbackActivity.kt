package com.worldgreen.app.ui.community

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import androidx.core.content.FileProvider
import com.worldgreen.app.MainActivity
import com.worldgreen.app.WorldGreenApp

/** Reçoit le retour du navigateur après la connexion Google, puis rend la main à l'écran d'où l'on venait. */
class AuthCallbackActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        intent?.takeIf { it.action == Intent.ACTION_VIEW }?.dataString?.let { (application as WorldGreenApp).container.community.finishGoogle(it) }
        // Ferme l'onglet du navigateur resté au-dessus de l'appli, sans recréer l'écran en cours.
        startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
        finish()
    }
}

/** Classe à part : évite tout conflit avec un autre FileProvider de l'appli. */
class CaptureProvider : FileProvider()
