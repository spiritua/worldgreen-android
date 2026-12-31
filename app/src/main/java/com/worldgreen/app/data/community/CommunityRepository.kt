package com.worldgreen.app.data.community

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import com.worldgreen.app.BuildConfig
import com.worldgreen.app.domain.GeoBox
import com.worldgreen.app.domain.GuardContext
import com.worldgreen.app.domain.community.CommunityParsing
import com.worldgreen.app.domain.community.CommunityProfile
import com.worldgreen.app.domain.community.Draft
import com.worldgreen.app.domain.community.DraftState
import com.worldgreen.app.domain.community.Login
import com.worldgreen.app.domain.community.MyObservation
import com.worldgreen.app.domain.community.PhotoServer
import com.worldgreen.app.domain.community.ReportReason
import com.worldgreen.app.domain.community.SendOutcome
import com.worldgreen.app.domain.community.ServerRule
import com.worldgreen.app.domain.community.SharedObservation
import com.worldgreen.app.domain.community.SharedPage
import com.worldgreen.app.domain.community.Trouble
import com.worldgreen.app.domain.community.after
import com.worldgreen.app.domain.community.cleanPhotos
import com.worldgreen.app.domain.community.guardShared
import com.worldgreen.app.domain.community.placeToSend
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.RequestBody.Companion.toRequestBody

/** Compte connecté. [pseudonym] null : pas encore choisi, rien ne peut être publié. */
data class Account(val id: String, val email: String?, val pseudonym: String?)

/** Dernier essai de connexion Google, à expliquer dans la feuille de connexion. */
sealed interface LoginState {
    data object Idle : LoginState
    data object Exchanging : LoginState
    data class Failed(val trouble: Trouble) : LoginState
}

/**
 * Observations partagées (Supabase). Lire la carte ne demande pas de compte. Un ajout est toujours enregistré d'abord sur
 * le téléphone, puis envoyé ; il n'est effacé du téléphone que lorsque le serveur a rendu l'observation publiée.
 */
class CommunityRepository(private val context: Context) {
    private val api = SupabaseApi(context, BuildConfig.SUPABASE_URL, BuildConfig.SUPABASE_PUBLISHABLE_KEY)
    private val secret by lazy { SecureStore(context) }
    val store = DraftStore(context)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val configured get() = api.configured
    val apiKey get() = api.key

    private val _account = MutableStateFlow<Account?>(null)
    val account: StateFlow<Account?> = _account
    private val _login = MutableStateFlow<LoginState>(LoginState.Idle)
    val login: StateFlow<LoginState> = _login
    /** Raison pour laquelle des brouillons attendent encore ; null si le dernier envoi a abouti. */
    private val _waiting = MutableStateFlow<Trouble?>(null)
    val waiting: StateFlow<Trouble?> = _waiting
    /** Observations publiées pendant cette session, par identifiant de brouillon : preuve à montrer à l'utilisateur. */
    private val _published = MutableStateFlow<Map<String, SharedObservation>>(emptyMap())
    val published: StateFlow<Map<String, SharedObservation>> = _published
    /** Change à chaque écriture réussie : la carte et les listes se rechargent. */
    private val _version = MutableStateFlow(0)
    val version: StateFlow<Int> = _version

    @Serializable private data class Tokens(val access: String, val refresh: String, val expiresAt: Long, val userId: String, val email: String?)
    @Serializable private data class PendingLogin(val verifier: String, val startedAt: Long)
    @Serializable private class UserBody(val id: String, val email: String? = null)
    @Serializable private class TokenBody(
        @SerialName("access_token") val access: String, @SerialName("refresh_token") val refresh: String,
        @SerialName("expires_in") val expiresIn: Long = 3600, val user: UserBody,
    )

    private val json = CommunityParsing.json
    private val tokenLock = Mutex()
    private var tokens: Tokens? = null
    private val sendLock = Mutex()
    /** Tenu pendant tout changement qui attache ou détache une photo, pour que le ménage ne passe pas au milieu. */
    private val photoLock = Mutex()

    init {
        scope.launch {
            store.load()
            tokenLock.withLock {
                tokens = secret.get(K_TOKENS)?.let { runCatching { json.decodeFromString(Tokens.serializer(), it) }.getOrNull() }
                tokens?.let { t -> _account.value = Account(t.userId, t.email, context.prefs().getString(K_PSEUDO + t.userId, null)) }
            }
            if (tokens != null) refreshProfile()
            sync()
            sweepPhotos()
        }
        // Reprise dès que le réseau revient, tant que l'appli est ouverte ; sinon à la prochaine ouverture de la carte.
        runCatching {
            context.getSystemService(ConnectivityManager::class.java)?.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) { scope.launch { sync(); sweepPhotos() } }
            })
        }
    }

    private fun Context.prefs() = getSharedPreferences("communaute", Context.MODE_PRIVATE)
    private fun ok(@Suppress("UNUSED_PARAMETER") s: String) = Reply.Ok(Unit)
    private fun bumped() = _version.update { it + 1 }

    /* ---------------------------------------------------------------- jetons */

    private suspend fun accept(text: String): Reply<Unit> {
        val b = runCatching { json.decodeFromString(TokenBody.serializer(), text) }.getOrNull() ?: return Reply.Failed(Trouble.Unavailable)
        val t = Tokens(b.access, b.refresh, System.currentTimeMillis() + b.expiresIn * 1000, b.user.id, b.user.email)
        tokens = t
        withContext(Dispatchers.IO) { secret.put(K_TOKENS, json.encodeToString(Tokens.serializer(), t)) }
        _account.value = Account(t.userId, t.email, context.prefs().getString(K_PSEUDO + t.userId, null))
        return Reply.Ok(Unit)
    }

    private fun forget() {
        tokens = null
        secret.put(K_TOKENS, null)
        _account.value = null
    }

    /** Jeton valable, renouvelé si besoin. Une panne ne déconnecte pas ; seul un refus du serveur le fait. */
    private suspend fun token(renew: Boolean = false): Reply<String> = tokenLock.withLock {
        val t = tokens ?: return Reply.Failed(Trouble.SignedOut)
        if (!renew && t.expiresAt - System.currentTimeMillis() > 60_000) return Reply.Ok(t.access)
        when (val r = api.post("/auth/v1/token?grant_type=refresh_token", null, buildJsonObject { put("refresh_token", t.refresh) })) {
            is Reply.Ok -> accept(r.value).then { Reply.Ok(tokens!!.access) }
            is Reply.Failed -> when (val e = r.trouble) {
                is Trouble.Refused -> if (e.code.startsWith("over_")) r else { forget(); Reply.Failed(Trouble.SignedOut) }
                Trouble.SignedOut -> { forget(); r }
                else -> r
            }
        }
    }

    /** Appel au nom du compte ; un jeton refusé est renouvelé une fois. */
    private suspend fun <T> signed(block: suspend (String) -> Reply<T>): Reply<T> {
        val first = token().then { block(it) }
        return if (first is Reply.Failed && first.trouble == Trouble.SignedOut && tokens != null) token(renew = true).then { block(it) } else first
    }

    internal suspend fun call(name: String, args: JsonObjectBuilder.() -> Unit = {}): Reply<String> = signed { api.rpc(name, it, buildJsonObject(args)) }

    /** Lecture ouverte à tous ; avec le compte s'il y en a un, pour les auteurs bloqués et « à moi ». */
    internal suspend fun anyone(name: String, args: JsonObjectBuilder.() -> Unit): Reply<String> {
        if (tokens != null) call(name, args).let { if (it is Reply.Ok || it is Reply.Failed && it.trouble != Trouble.SignedOut) return it }
        return api.rpc(name, null, buildJsonObject(args))
    }

    private fun <T> decode(s: kotlinx.serialization.KSerializer<T>, text: String): Reply<T> =
        runCatching { json.decodeFromString(s, text) }.fold({ Reply.Ok(it) }, { Reply.Failed(Trouble.Unavailable) })

    /* ---------------------------------------------------------------- connexion */

    /** Adresse à ouvrir dans un onglet du navigateur. Vérifie d'abord que Google est activé côté serveur. */
    suspend fun startGoogle(): Reply<String> {
        _login.value = LoginState.Idle
        return api.send("GET", "/auth/v1/settings", null, null).then { text ->
            val google = runCatching { json.parseToJsonElement(text).jsonObject["external"]?.jsonObject?.get("google")?.jsonPrimitive?.booleanOrNull }.getOrNull()
            if (google != true) return@then Reply.Failed(Trouble.Refused("google_disabled"))
            val verifier = Login.newVerifier()
            val pending = json.encodeToString(PendingLogin.serializer(), PendingLogin(verifier, System.currentTimeMillis()))
            if (!withContext(Dispatchers.IO) { secret.put(K_PENDING, pending) }) return@then Reply.Failed(Trouble.Refused("keystore"))
            Reply.Ok(Login.googleUrl(api.base, BuildConfig.APPLICATION_ID, verifier))
        }
    }

    /** Retour du navigateur (AuthCallbackActivity). Le secret PKCE ne sert qu'une fois. */
    fun finishGoogle(uri: String) {
        scope.launch {
            val p = secret.get(K_PENDING)?.let { runCatching { json.decodeFromString(PendingLogin.serializer(), it) }.getOrNull() }
            when (val r = Login.parseReturn(uri, BuildConfig.APPLICATION_ID, p?.startedAt, System.currentTimeMillis())) {
                Login.Return.Ignored -> Unit
                is Login.Return.Error -> { secret.put(K_PENDING, null); _login.value = LoginState.Failed(Trouble.Refused(r.code)) }
                is Login.Return.Code -> {
                    secret.put(K_PENDING, null)
                    _login.value = LoginState.Exchanging
                    val out = signIn("/auth/v1/token?grant_type=pkce", buildJsonObject { put("auth_code", r.code); put("code_verifier", p!!.verifier) })
                    _login.value = if (out is Reply.Failed) LoginState.Failed(out.trouble) else LoginState.Idle
                }
            }
        }
    }

    /** Dans la portée du dépôt : la feuille de connexion se ferme dès le compte reçu, sans interrompre la lecture du profil. */
    private suspend fun signIn(path: String, body: JsonObject): Reply<Unit> = scope.async {
        val r = api.post(path, null, body).then { tokenLock.withLock { accept(it) } }
        if (r is Reply.Ok) { refreshProfile(); sync(); bumped() }
        r
    }.await()

    suspend fun sendCode(email: String): Reply<Unit> =
        api.post("/auth/v1/otp", null, buildJsonObject { put("email", email.trim()); put("create_user", true) }).then(::ok)

    suspend fun verifyCode(email: String, code: String): Reply<Unit> =
        signIn("/auth/v1/verify", buildJsonObject { put("type", "email"); put("email", email.trim()); put("token", code.trim()) })

    suspend fun refreshProfile(): Reply<CommunityProfile> = call("wg_profil").then { decode(CommunityProfile.serializer(), it) }.also(::keepProfile)

    /** Le pseudonyme est toujours tapé par l'utilisateur : rien n'est proposé d'après son compte Google. */
    suspend fun setPseudonym(name: String): Reply<CommunityProfile> =
        call("wg_definir_profil") { put("p_pseudonyme", name.trim()); put("p_regles_version", RULES_VERSION) }
            .then { decode(CommunityProfile.serializer(), it) }.also { keepProfile(it); if (it is Reply.Ok) sync() }

    private fun keepProfile(r: Reply<CommunityProfile>) {
        val p = (r as? Reply.Ok)?.value ?: return
        val a = _account.value ?: return
        context.prefs().edit().putString(K_PSEUDO + a.id, p.pseudonym).apply()
        _account.value = a.copy(pseudonym = p.pseudonym)
    }

    suspend fun signOut() {
        tokens?.let { api.send("POST", "/auth/v1/logout?scope=local", it.access, ByteArray(0).toRequestBody()) }
        tokenLock.withLock { withContext(Dispatchers.IO) { forget() } }
        bumped()
    }

    /* ---------------------------------------------------------------- lecture */

    suspend fun map(box: GeoBox, species: String?, ctx: GuardContext): Reply<SharedPage> = anyone("wg_carte") {
        put("p_sud", box.south); put("p_ouest", box.west); put("p_nord", box.north); put("p_est", box.east)
        put("p_nom", species); put("p_limite", 500)
    }.then { t -> CommunityParsing.page(t)?.let { Reply.Ok(it.copy(observations = guardShared(it.observations, ctx))) } ?: Reply.Failed(Trouble.Unavailable) }

    /** Règle du serveur pour une plante. Avec un compte, déclenche aussi la lecture de son statut UICN. */
    suspend fun rule(species: String): Reply<ServerRule> = anyone("wg_regle") { put("p_nom", species) }.then { decode(ServerRule.serializer(), it) }

    suspend fun mine(): Reply<List<MyObservation>> = call("wg_mes_observations").then { decode(ListSerializer(MyObservation.serializer()), it) }
    suspend fun blocked(): Reply<List<String>> = call("wg_bloques").then { decode(ListSerializer(String.serializer()), it) }
    suspend fun export(): Reply<String> = call("wg_exporter")

    fun photoUrl(name: String) = api.photoUrl(name)

    /* ---------------------------------------------------------------- envoi des brouillons */

    /** Enregistre d'abord sur le téléphone, puis tente l'envoi en tâche de fond. */
    suspend fun submit(d: Draft) {
        val old = store.drafts.value.firstOrNull { it.id == d.id }?.photoFile
        store.save(d)
        if (old != null && old != d.photoFile) store.photo(old).delete()
        scope.launch { sync() }
    }

    suspend fun dropDraft(d: Draft) {
        // Même nom sur le téléphone et sur le serveur : une photo déposée juste avant une coupure est retrouvée aussi.
        (d.photoUploaded ?: d.photoFile)?.let { queuePhotos(listOf(it)) }
        store.delete(d.id)
        scope.launch { sweepPhotos() }
        sync()
    }

    suspend fun sync() = sendLock.withLock {
        val todo = store.drafts.value.filter { it.state == DraftState.WAITING }.sortedBy { it.createdAt }
        if (todo.isEmpty()) { _waiting.value = null; return@withLock }
        if (!configured) { _waiting.value = Trouble.NotConfigured; return@withLock }
        val a = _account.value
        if (a == null) { _waiting.value = Trouble.SignedOut; return@withLock }
        if (a.pseudonym == null) { _waiting.value = Trouble.Refused("WG_PSEUDONYME"); return@withLock }
        _waiting.value = null
        for (d0 in todo) {
            if (d0.account != null && d0.account != a.id) { _waiting.value = Trouble.Refused("autre_compte"); continue }
            val d = d0.copy(account = a.id)
            store.update(d.id) { it.copy(account = a.id) }
            val r = sendOne(d)
            val outcome = when (r) {
                is Reply.Ok -> SendOutcome.Sent(r.value)
                is Reply.Failed -> (r.trouble as? Trouble.Refused)?.let { SendOutcome.Refused(it.code) } ?: SendOutcome.Later
            }
            if (outcome is SendOutcome.Sent) _published.update { it + (d.id to outcome.public) }
            // Refus définitif : la photo déjà déposée ne servira pas, elle est retirée du serveur et sera redéposée au besoin.
            if (d.after(outcome)?.state == DraftState.REFUSED) store.drafts.value.firstOrNull { it.id == d.id }?.photoUploaded?.let { p ->
                queuePhotos(listOf(p)); store.update(d.id) { it.copy(photoUploaded = null) }
                scope.launch { sweepPhotos() }
            }
            if (d.after(outcome) == null) { store.delete(d.id); bumped() } else store.update(d.id) { it.after(outcome) }
            if (r is Reply.Failed && d.after(outcome)?.state == DraftState.WAITING) { _waiting.value = r.trouble; break }
        }
    }

    private suspend fun sendOne(d: Draft): Reply<SharedObservation> {
        val photo = d.photoUploaded ?: d.photoFile?.let { f ->
            photoLock.withLock { unqueuePhotos(setOf(f)) } // un envoi corrigé réutilise le même nom
            when (val u = upload(f)) { is Reply.Ok -> { store.update(d.id) { it.copy(photoUploaded = f) }; f }; is Reply.Failed -> return u }
        }
        val (lat, lon) = placeToSend(d.approximate, d.lat, d.lon)
        return call("wg_ajouter") {
            put("p_id_client", d.id); put("p_nom", d.species); put("p_lat", lat); put("p_lon", lon); put("p_precision_m", d.accuracyM)
            put("p_approximative", d.approximate); put("p_jour", d.day); put("p_genre", d.kindCode); put("p_note", d.note); put("p_photo", photo)
        }.then { t -> CommunityParsing.shared(t)?.let { Reply.Ok(it) } ?: Reply.Failed(Trouble.Unavailable) }
    }

    /** Le nom du fichier est un identifiant aléatoire : « déjà déposé » veut dire que l'envoi précédent avait réussi. */
    private suspend fun upload(file: String): Reply<Unit> {
        val bytes = withContext(Dispatchers.IO) { runCatching { store.photo(file).readBytes() }.getOrNull() } ?: return Reply.Failed(Trouble.Refused("WG_PHOTO"))
        val r = signed { api.upload(file, bytes, it) }
        return when {
            r is Reply.Ok || r is Reply.Failed && r.trouble == Trouble.Refused("duplicate") -> Reply.Ok(Unit)
            else -> r as Reply.Failed
        }
    }

    /* ---------------------------------------------------------------- actions en ligne */

    /** Modification immédiate (pas de brouillon). [newPhoto] : fichier local à déposer ; [keepPhoto] : garder l'ancienne. */
    suspend fun edit(o: MyObservation, d: Draft, newPhoto: String?, keepPhoto: Boolean): Reply<SharedObservation> {
        val photo = newPhoto ?: o.photo.takeIf { keepPhoto }
        // Notées avant l'envoi : quelle que soit l'issue, celle qui ne sert pas sera effacée, l'autre gardée (cleanPhotos).
        val r = photoLock.withLock { queuePhotos(listOfNotNull(newPhoto, o.photo.takeIf { it != photo })); editNow(o, d, newPhoto, photo) }
        scope.launch { sweepPhotos() }
        return r
    }

    private suspend fun editNow(o: MyObservation, d: Draft, newPhoto: String?, photo: String?): Reply<SharedObservation> {
        if (newPhoto != null) upload(newPhoto).let { if (it is Reply.Failed) return it }
        val (lat, lon) = placeToSend(d.approximate, d.lat, d.lon)
        val r = call("wg_modifier") {
            put("p_id", o.id); put("p_lat", lat); put("p_lon", lon); put("p_precision_m", d.accuracyM); put("p_approximative", d.approximate)
            put("p_jour", d.day); put("p_genre", d.kindCode); put("p_note", d.note); put("p_photo", photo)
        }.then { t -> CommunityParsing.shared(t)?.let { Reply.Ok(it) } ?: Reply.Failed(Trouble.Unavailable) }
        if (r is Reply.Ok) {
            newPhoto?.let { store.photo(it).delete() }
            bumped()
        }
        return r
    }

    suspend fun delete(id: String, photo: String?): Reply<Unit> {
        val r = photoLock.withLock { queuePhotos(listOfNotNull(photo)); call("wg_supprimer") { put("p_id", id) }.then(::ok) }
        if (r is Reply.Ok) bumped()
        scope.launch { sweepPhotos() }
        return r
    }

    suspend fun confirm(id: String, yes: Boolean): Reply<SharedObservation> = call("wg_confirmer") { put("p_id", id); put("p_oui", yes) }
        .then { t -> CommunityParsing.shared(t)?.let { Reply.Ok(it) } ?: Reply.Failed(Trouble.Unavailable) }.also { if (it is Reply.Ok) bumped() }

    suspend fun report(id: String, reason: ReportReason, detail: String): Reply<Unit> =
        call("wg_signaler") { put("p_id", id); put("p_motif", reason.code); put("p_detail", detail) }.then(::ok).also { if (it is Reply.Ok) bumped() }

    suspend fun block(id: String): Reply<Unit> = call("wg_bloquer") { put("p_id", id) }.then(::ok).also { if (it is Reply.Ok) bumped() }
    suspend fun unblock(pseudonym: String): Reply<Unit> = call("wg_debloquer") { put("p_pseudonyme", pseudonym) }.then(::ok).also { if (it is Reply.Ok) bumped() }

    /* ---------------------------------------------------------------- photos à effacer */

    /** « compte/photo », enregistré avant d'agir : l'effacement reprend après une panne, une coupure ou la fermeture de l'appli. */
    @Synchronized private fun changeQueue(change: (Set<String>) -> Set<String>) {
        val old = context.prefs().getStringSet(K_PHOTOS, null).orEmpty().toSet()
        val new = change(old)
        if (new != old) context.prefs().edit().putStringSet(K_PHOTOS, new).commit()
    }
    private fun queuePhotos(names: List<String>) { _account.value?.id?.let { a -> changeQueue { q -> q + names.map { "$a/$it" } } } }
    private fun unqueuePhotos(names: Set<String>) { _account.value?.id?.let { a -> changeQueue { q -> q - names.map { "$a/$it" }.toSet() } } }

    /** Efface du serveur les photos devenues inutiles. Relancé à l'ouverture de l'appli et au retour du réseau. */
    private suspend fun sweepPhotos() = photoLock.withLock {
        val a = _account.value?.id ?: return@withLock
        val waiting = context.prefs().getStringSet(K_PHOTOS, null).orEmpty().filter { it.startsWith("$a/") }.map { it.substringAfter('/') }.toSet()
        val left = cleanPhotos(waiting, object : PhotoServer {
            override suspend fun stored() = (call("wg_mes_photos").then { decode(ListSerializer(String.serializer()), it) } as? Reply.Ok)?.value?.toSet()
            override suspend fun used() = (mine() as? Reply.Ok)?.value?.mapNotNull { it.photo }?.toSet()
            override suspend fun delete(names: List<String>) { deletePhotos(names) }
        })
        unqueuePhotos(waiting - left)
    }

    private suspend fun deletePhotos(names: List<String>): Reply<Unit> = signed { t ->
        api.send("DELETE", "/storage/v1/object/${SupabaseApi.BUCKET}", t,
            JsonObject(mapOf("prefixes" to JsonArray(names.map { JsonPrimitive(it) }))).toString().toRequestBody(SupabaseApi.JSON))
    }.then(::ok)

    /** Efface les photos, puis le compte et tout ce qui s'y rattache. Les brouillons du téléphone sont gardés à part. */
    suspend fun deleteAccount(): Reply<Unit> = call("wg_mes_photos").then { decode(ListSerializer(String.serializer()), it) }
        .then { names -> names.chunked(100).fold<List<String>, Reply<Unit>>(Reply.Ok(Unit)) { r, l -> r.then { deletePhotos(l) } } }
        .then { call("wg_supprimer_compte") }.then(::ok)
        .also {
            if (it is Reply.Ok) {
                _account.value?.let { a -> context.prefs().edit().remove(K_PSEUDO + a.id).apply(); changeQueue { q -> q.filterNot { it.startsWith("${a.id}/") }.toSet() } }
                tokenLock.withLock { withContext(Dispatchers.IO) { forget() } }
                bumped()
            }
        }

    companion object {
        /** Des photos attendent d'être effacées du serveur : le dépôt doit être créé dès l'ouverture de l'appli. */
        fun hasPhotosToDelete(context: Context) = !context.getSharedPreferences("communaute", Context.MODE_PRIVATE).getStringSet(K_PHOTOS, null).isNullOrEmpty()
        /** Version des règles de la communauté acceptées avec le pseudonyme (communaute_regles dans strings_communaute.xml). */
        const val RULES_VERSION = 1
        private const val K_TOKENS = "jetons"
        private const val K_PENDING = "connexion"
        private const val K_PSEUDO = "pseudonyme_"
        private const val K_PHOTOS = "photos_a_effacer"
    }
}
