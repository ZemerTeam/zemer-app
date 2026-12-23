package com.jtech.zemer.yidscreen

import com.jtech.zemer.BuildConfig
import com.jtech.zemer.yidscreen.YidScreenProtocol.json
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okio.Buffer
import timber.log.Timber
import java.io.IOException
import java.util.Base64
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

/**
 * The hub's API. A plain web client on purpose: the hub is the household's own server, so it gets none of
 * the headers the Zemer servers do, and no redirect is followed (one would carry the token elsewhere).
 */
internal class YidScreenClient {
    private val http by lazy {
        OkHttpClient.Builder()
            .followRedirects(false)
            .followSslRedirects(false)
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(HELD_TIMEOUT_S, TimeUnit.SECONDS)
            .build()
    }

    /**
     * For held requests. OkHttp silently repeats a GET whose connection dropped, and the repeat is held too, so a
     * restarted hub would go unnoticed, showing nothing, for the length of the hold. An unheld request keeps the
     * repeat: after a rest its connection is usually one the hub has closed.
     */
    private val heldHttp by lazy { http.newBuilder().retryOnConnectionFailure(false).build() }

    suspend fun pair(address: String, code: String, phoneName: String): HubAnswer = send(
        request(address, "pair").post(
            body(
                buildJsonObject {
                    put("code", code)
                    put("name", phoneName)
                    put("app", "zemer")
                    put("appVersion", BuildConfig.VERSION_NAME)
                }.toString(),
            ),
        ),
    )

    suspend fun unpair(pairing: YidScreenPairing): HubAnswer = send(request(pairing, "pair").delete())

    /** Held by the hub until a button is pressed or [waitSeconds] pass. */
    suspend fun commands(pairing: YidScreenPairing, waitSeconds: Int): HubAnswer =
        send(request(pairing, "commands?wait=$waitSeconds").get(), if (waitSeconds > 0) heldHttp else http, HELD_TIMEOUT_S)

    suspend fun state(pairing: YidScreenPairing, state: YidScreenState): HubAnswer =
        send(request(pairing, "state").post(body(json.encodeToString(YidScreenState.serializer(), state))))

    suspend fun cover(pairing: YidScreenPairing, trackId: String, jpeg: ByteArray): HubAnswer = send(
        request(pairing, "cover").post(
            body(
                buildJsonObject {
                    put("track", trackId)
                    put("data", Base64.getEncoder().encodeToString(jpeg))
                }.toString(),
            ),
        ),
    )

    private fun request(address: String, path: String) = Request.Builder().url(YidScreenAddress.endpoint(address, path))

    private fun request(pairing: YidScreenPairing, path: String) =
        request(pairing.address, path).header("Authorization", "Bearer ${pairing.token}")

    private fun body(text: String) = text.toRequestBody(JSON_TYPE)

    private suspend fun send(
        request: Request.Builder,
        client: OkHttpClient = http,
        timeoutSeconds: Long = SHORT_TIMEOUT_S,
    ): HubAnswer = try {
        val call = client.newCall(request.build()).apply { timeout().timeout(timeoutSeconds, TimeUnit.SECONDS) }
        call.await()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        // The household's server must never be able to break playback, whatever it answers. Only the type is
        // logged: the message names the house's address, and breadcrumbs reach crash reports.
        Timber.tag(TAG).d("hub not reached: %s", e.javaClass.simpleName)
        HubAnswer.Failed(null)
    }

    private suspend fun Call.await(): HubAnswer = suspendCancellableCoroutine { cont ->
        cont.invokeOnCancellation { cancel() }
        enqueue(
            object : Callback {
                override fun onFailure(call: Call, e: IOException) = cont.resumeWith(Result.failure(e))

                override fun onResponse(call: Call, response: Response) {
                    val answer = runCatching {
                        response.use { YidScreenProtocol.classify(it.code, it.header("Retry-After"), it.text()) }
                    }
                    answer.onSuccess { cont.resume(it) }.onFailure { cont.resumeWith(Result.failure(it)) }
                }
            },
        )
    }

    /** At most [MAX_ANSWER_BYTES]; a longer body is not a hub answer and fails to parse. */
    private fun Response.text(): String {
        val read = Buffer()
        val source = body.source()
        while (read.size < MAX_ANSWER_BYTES && source.read(read, MAX_ANSWER_BYTES - read.size) != -1L) Unit
        return read.readUtf8()
    }

    private companion object {
        const val TAG = "YidScreen"
        const val HELD_TIMEOUT_S = 40L
        const val SHORT_TIMEOUT_S = 15L
        const val MAX_ANSWER_BYTES = 64L * 1024
        val JSON_TYPE = "application/json".toMediaType()
    }
}
