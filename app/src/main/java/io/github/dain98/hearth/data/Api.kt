package io.github.dain98.hearth.data

import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.DeserializationStrategy
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.serializer
import okhttp3.Call
import okhttp3.Callback
import okhttp3.ConnectionPool
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.Response
import okio.BufferedSink
import java.io.IOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

val json = Json { ignoreUnknownKeys = true; explicitNulls = false; encodeDefaults = true }

/** A status of 0 means the server never answered. `unsure` means a change may have been saved anyway. */
class ApiError(val status: Int, message: String, val unsure: Boolean = false) : Exception(message)

private val JSON_TYPE = "application/json".toMediaType()

/** Sent at most once. OkHttp may otherwise repeat a request on a dropped connection, and add an expense twice. */
private class Once(private val bytes: ByteArray) : RequestBody() {
    override fun contentType() = JSON_TYPE
    override fun contentLength() = bytes.size.toLong()
    override fun isOneShot() = true
    override fun writeTo(sink: BufferedSink) { sink.write(bytes) }
}

/** Talks to one Hearth. Its sign-in cookie only ever goes back to exactly the address that set it. */
class Api(val base: HttpUrl, saved: List<SavedCookie> = emptyList(), private val onCookies: (List<SavedCookie>) -> Unit = {}, client: OkHttpClient = shared) {
    private var cookies = saved
    @Volatile internal var memberId: Int? = null
    private fun isHome(url: HttpUrl) = url.scheme == base.scheme && url.host == base.host && url.port == base.port

    private val http = client.newBuilder().cookieJar(object : CookieJar {
        override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
            if (!isHome(url)) return
            val now = System.currentTimeMillis()
            synchronized(this@Api) {
                val next = this@Api.cookies.filter { old -> cookies.none { it.name == old.name } } + cookies.filter { it.expiresAt > now && it.value.isNotEmpty() }.map { SavedCookie(it.name, it.value) }
                if (next == this@Api.cookies) return
                this@Api.cookies = next
                onCookies(next)
            }
        }

        override fun loadForRequest(url: HttpUrl): List<Cookie> = if (!isHome(url)) emptyList() else synchronized(this@Api) {
            this@Api.cookies.map { c -> Cookie.Builder().name(c.name).value(c.value).hostOnlyDomain(url.host).path("/").apply { if (url.isHttps) secure() }.build() }
        }
    }).build()

    fun receiptUrl(expenseId: Int) = base.newBuilder().addPathSegments("api/expenses/$expenseId/receipt").build()

    private fun request(method: String, url: HttpUrl, body: JsonElement?, revision: Long?, key: String?): Request {
        val payload = if (method == "GET") null else Once(body?.toString().orEmpty().toByteArray())
        return Request.Builder().url(url).header("content-type", "application/json").method(method, payload).apply {
            memberId?.let { header("X-Hearth-Member", it.toString()) }
            if (revision != null) header("If-Match", "\"$revision\"")
            if (key != null) header("Idempotency-Key", key)
        }.build()
    }

    suspend fun send(method: String, path: String, body: JsonElement? = null, patient: Boolean = false, revision: Long? = null, key: String? = null): String =
        exchange(method, base.resolve("api$path")!!, body, patient, revision, key).decodeToString()

    suspend inline fun <reified T> call(method: String, path: String, body: JsonElement? = null, patient: Boolean = false, revision: Long? = null, key: String? = null): T =
        decode(serializer<T>(), send(method, path, body, patient, revision, key))

    fun <T> decode(type: DeserializationStrategy<T>, text: String): T = try {
        json.decodeFromString(type, text)
    } catch (_: SerializationException) {
        throw ApiError(-1, "That address answered, but not like Hearth does. Check the address, or update the app.")
    }

    suspend fun bytes(url: HttpUrl): ByteArray = exchange("GET", url, null, false)

    /** `patient` waits longer, for a model that's reading a photo. */
    private suspend fun exchange(method: String, url: HttpUrl, body: JsonElement?, patient: Boolean, revision: Long? = null, key: String? = null): ByteArray {
        val client = if (patient) http.newBuilder().readTimeout(100, TimeUnit.SECONDS).build() else http
        val (code, bytes) = try {
            client.newCall(request(method, url, body, revision, key)).await()
        } catch (e: IOException) {
            val never = e is UnknownHostException || e is ConnectException || e is NoRouteToHostException || e is SSLException
            throw when {
                e is SSLException -> ApiError(0, "The secure connection to Hearth failed. Its certificate may have expired or not be trusted by this phone.")
                method == "GET" || never -> ApiError(0, "Can't reach Hearth. Check your connection and try again.")
                else -> ApiError(0, "The connection dropped, so this may or may not have been saved. Check before trying again.", unsure = true)
            }
        }
        if (code in 200..299) return bytes
        val message = runCatching { (json.parseToJsonElement(bytes.decodeToString()) as JsonObject)["error"]?.jsonPrimitive?.contentOrNull }.getOrNull()
        throw ApiError(code, message ?: "The server answered with an error ($code).")
    }

    companion object {
        // Hearth's server closes connections that sit idle for 5 seconds. Changes are never sent twice, so one
        // sent down a connection that's just been closed would fail. Letting go of them first avoids that.
        private val shared = OkHttpClient.Builder().connectionPool(ConnectionPool(2, 3, TimeUnit.SECONDS)).connectTimeout(8, TimeUnit.SECONDS).readTimeout(12, TimeUnit.SECONDS).writeTimeout(30, TimeUnit.SECONDS).build()

        /** Finds which of these addresses has a Hearth, following it if it moves everyone to HTTPS. */
        suspend fun find(candidates: List<HttpUrl>, client: OkHttpClient = shared): HttpUrl {
            var first: ApiError? = null
            for (base in candidates) {
                try {
                    val (at, code, text) = client.newCall(Request.Builder().url(base.newBuilder().addPathSegments("api/session").build()).build()).awaitAt()
                    if (code == 200 && runCatching { json.decodeFromString<io.github.dain98.hearth.core.Session>(text) }.isSuccess) return at.asBase()
                    first = ApiError(-1, "Something answered at that address, but it isn't Hearth.")
                } catch (e: IOException) {
                    if (first == null) first = ApiError(0, if (e is SSLException) "The secure connection to that address failed. Check it, and that its certificate is valid." else "Nothing answered at that address. Check it, and that this phone can reach it.")
                }
            }
            throw first ?: ApiError(0, "Enter the address you open Hearth at.")
        }
    }
}

fun String.asUrl() = toHttpUrl()

private suspend fun <T> Call.awaitWith(read: (Response) -> T): T = suspendCancellableCoroutine { waiting ->
    waiting.invokeOnCancellation { cancel() }
    enqueue(object : Callback {
        override fun onFailure(call: Call, e: IOException) { if (!waiting.isCancelled) waiting.resumeWithException(e) }
        override fun onResponse(call: Call, response: Response) {
            // The body can fail halfway too, and that has to reach whoever is waiting.
            val result = runCatching { response.use(read) }
            if (!waiting.isCancelled) result.fold({ waiting.resume(it) }, { waiting.resumeWithException(it) })
        }
    })
}
private suspend fun Call.await() = awaitWith { it.code to it.body.bytes() }
private suspend fun Call.awaitAt() = awaitWith { Triple(it.request.url, it.code, it.peekBody(64 * 1024).string()) }
