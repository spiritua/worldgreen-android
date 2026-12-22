package com.worldgreen.app.domain.community

import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

/** Connexion Google par Supabase : OAuth avec PKCE (S256), retour par lien profond. Sans dépendance Android (LoginTest). */
object Login {
    const val HOST = "login-callback"
    /** Une demande de connexion plus ancienne est ignorée. */
    const val MAX_AGE_MS = 10 * 60 * 1000L

    fun redirect(applicationId: String) = "$applicationId://$HOST"

    fun newVerifier(random: SecureRandom = SecureRandom()): String =
        ByteArray(48).also(random::nextBytes).let { Base64.getUrlEncoder().withoutPadding().encodeToString(it) }

    fun challenge(verifier: String): String =
        Base64.getUrlEncoder().withoutPadding().encodeToString(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII)))

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8").replace("+", "%20")

    fun googleUrl(base: String, applicationId: String, verifier: String) =
        "$base/auth/v1/authorize?provider=google&redirect_to=${enc(redirect(applicationId))}" +
            "&code_challenge=${challenge(verifier)}&code_challenge_method=s256&prompt=select_account"

    sealed interface Return {
        data class Code(val code: String) : Return
        data class Error(val code: String) : Return
        /** Adresse qui n'est pas la nôtre, sans demande en cours ou trop tardive : ignorée. */
        data object Ignored : Return
    }

    private val CODE = Regex("^[A-Za-z0-9._~-]{8,200}$")

    /**
     * Contrôle du retour. Une autre appli peut appeler ce lien : sans demande en cours ([startedAt] null) rien n'est fait,
     * et un code étranger ne sert à rien sans le secret PKCE gardé sur le téléphone.
     */
    fun parseReturn(uri: String, applicationId: String, startedAt: Long?, now: Long): Return {
        val u = runCatching { URI(uri) }.getOrNull() ?: return Return.Ignored
        if (u.scheme != applicationId || u.host != HOST && u.authority != HOST || !u.path.isNullOrEmpty() && u.path != "/") return Return.Ignored
        if (startedAt == null || now - startedAt !in 0..MAX_AGE_MS) return Return.Ignored
        val q = listOfNotNull(u.rawQuery, u.rawFragment).flatMap { it.split('&') }.mapNotNull { p ->
            val i = p.indexOf('=')
            if (i <= 0) null else p.take(i) to runCatching { URLDecoder.decode(p.substring(i + 1), "UTF-8") }.getOrDefault("")
        }.toMap()
        if ("error" in q || "error_code" in q) return Return.Error(q["error_code"]?.ifEmpty { null } ?: q["error"].orEmpty())
        return q["code"]?.takeIf { CODE.matches(it) }?.let { Return.Code(it) } ?: Return.Error("bad_oauth_callback")
    }
}
