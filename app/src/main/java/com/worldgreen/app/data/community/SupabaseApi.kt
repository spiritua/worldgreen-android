package com.worldgreen.app.data.community

import android.content.Context
import com.worldgreen.app.data.images.Net
import com.worldgreen.app.domain.community.CommunityParsing
import com.worldgreen.app.domain.community.Trouble
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.net.UnknownHostException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

sealed interface Reply<out T> {
    data class Ok<T>(val value: T) : Reply<T>
    data class Failed(val trouble: Trouble) : Reply<Nothing>
}

inline fun <T, R> Reply<T>.then(f: (T) -> Reply<R>): Reply<R> = when (this) { is Reply.Ok -> f(value); is Reply.Failed -> this }

/**
 * Appels REST à Supabase (Auth, PostgREST, Storage) avec OkHttp. La clé publiable va dans l'en-tête « apikey » : ce n'est
 * pas un JWT, elle ne doit pas être envoyée en « Authorization ». Cet en-tête ne sert qu'au jeton de l'utilisateur.
 */
class SupabaseApi(private val context: Context, val base: String, val key: String) {
    val configured = base.startsWith("https://") && key.isNotBlank()

    private suspend fun await(req: Request): Response = suspendCancellableCoroutine { cont ->
        val call = Net.client.newCall(req)
        cont.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) { if (cont.isActive) cont.resumeWithException(e) }
            override fun onResponse(call: Call, response: Response) { if (cont.isActive) cont.resume(response) else response.close() }
        })
    }

    suspend fun send(method: String, path: String, token: String?, body: RequestBody?): Reply<String> {
        if (!configured) return Reply.Failed(Trouble.NotConfigured)
        if (!Net.isOnline(context)) return Reply.Failed(Trouble.Offline)
        val req = Request.Builder().url(base + path).method(method, body).header("apikey", key).header("Accept", "application/json")
        if (token != null) req.header("Authorization", "Bearer $token")
        return try {
            await(req.build()).use { r ->
                val text = withContext(Dispatchers.IO) { r.body?.string() }.orEmpty()
                if (r.isSuccessful) Reply.Ok(text) else Reply.Failed(CommunityParsing.trouble(r.code, text))
            }
        } catch (e: CancellationException) { throw e } catch (e: UnknownHostException) {
            // Réseau présent mais nom introuvable : l'adresse d'un projet en pause disparaît.
            Reply.Failed(if (Net.isOnline(context)) Trouble.Paused else Trouble.Offline)
        } catch (e: IOException) { Reply.Failed(if (Net.isOnline(context)) Trouble.Unavailable else Trouble.Offline) }
    }

    suspend fun post(path: String, token: String?, json: JsonObject) = send("POST", path, token, json.toString().toRequestBody(JSON))
    suspend fun rpc(name: String, token: String?, args: JsonObject) = post("/rest/v1/rpc/$name", token, args)

    suspend fun upload(name: String, jpeg: ByteArray, token: String) = send("POST", "/storage/v1/object/$BUCKET/$name", token, jpeg.toRequestBody("image/jpeg".toMediaType()))

    fun photoUrl(name: String) = "$base/storage/v1/object/authenticated/$BUCKET/$name"

    companion object {
        const val BUCKET = "observations"
        val JSON = "application/json; charset=utf-8".toMediaType()
    }
}
