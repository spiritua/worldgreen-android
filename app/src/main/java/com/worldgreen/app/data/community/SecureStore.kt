package com.worldgreen.app.data.community

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.util.Log
import androidx.core.content.edit
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Petites valeurs secrètes (jetons de connexion) chiffrées en AES-256-GCM. La clé reste dans l'Android Keystore : une
 * sauvegarde ou une copie du fichier est illisible ailleurs. Valeur illisible = absente, donc simple déconnexion.
 */
class SecureStore(context: Context) {
    private val prefs = context.getSharedPreferences("communaute_secret", Context.MODE_PRIVATE)

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance(PROVIDER).apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, PROVIDER).apply {
            init(
                KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build(),
            )
        }.generateKey()
    }

    /** false : rien n'a été gardé (Keystore indisponible) ; jamais de repli en clair. */
    @Synchronized fun put(name: String, value: String?): Boolean {
        if (value == null) { prefs.edit(commit = true) { remove(name) }; return true }
        return runCatching {
            val c = Cipher.getInstance(TRANSFORM).apply { init(Cipher.ENCRYPT_MODE, key()); updateAAD(name.toByteArray()) }
            val out = c.iv + c.doFinal(value.toByteArray())
            prefs.edit(commit = true) { putString(name, Base64.encodeToString(out, Base64.NO_WRAP)) }
        }.onFailure { Log.w("SecureStore", "écriture impossible : ${it.javaClass.simpleName}") }.isSuccess
    }

    @Synchronized fun get(name: String): String? {
        val raw = prefs.getString(name, null) ?: return null
        return runCatching {
            val b = Base64.decode(raw, Base64.NO_WRAP)
            val c = Cipher.getInstance(TRANSFORM).apply { init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, b, 0, IV)); updateAAD(name.toByteArray()) }
            String(c.doFinal(b, IV, b.size - IV))
        }.onFailure { Log.w("SecureStore", "valeur illisible, effacée"); prefs.edit { remove(name) } }.getOrNull()
    }

    private companion object {
        const val PROVIDER = "AndroidKeyStore"
        const val ALIAS = "worldgreen_communaute"
        const val TRANSFORM = "AES/GCM/NoPadding"
        const val IV = 12
    }
}
