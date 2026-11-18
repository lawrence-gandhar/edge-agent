package com.personal.edgeagent.remote.ollama

import com.personal.edgeagent.core.common.AppError
import com.personal.edgeagent.core.common.AppResult
import com.personal.edgeagent.core.common.DefaultDispatcherProvider
import com.personal.edgeagent.core.common.failure
import com.personal.edgeagent.domain.inference.RemoteInferenceSettings
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.Response
import java.io.IOException
import java.net.SocketTimeoutException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

/** The current server settings while Server mode is on and agreed to, or null (then no request is ever made). */
fun interface RemoteConfigSource {
    fun current(): RemoteInferenceSettings?
}

/**
 * The only code in the app that opens a network connection (ADR-050, enforced by an architecture rule). Every call
 * goes to the address the person entered: redirects are refused so a server cannot send the app somewhere else.
 */
class RemoteHttp(
    private val client: OkHttpClient = defaultClient(),
    /** Every call runs here, so no caller (a view model on Main included) ever reads a socket on its own thread. */
    private val io: CoroutineDispatcher = DefaultDispatcherProvider.io,
) {
    suspend fun get(url: String, token: String): AppResult<ByteArray> = send(builder(url, token).get().build())

    suspend fun post(url: String, token: String, body: RequestBody): AppResult<ByteArray> =
        send(builder(url, token).post(body).build())

    private fun builder(url: String, token: String): Request.Builder = Request.Builder().url(url).apply {
        if (token.isNotBlank()) header("Authorization", "Bearer ${token.trim()}")
    }

    private suspend fun send(request: Request): AppResult<ByteArray> = withContext(io) { sendOnIo(request) }

    private suspend fun sendOnIo(request: Request): AppResult<ByteArray> = try {
        read(awaitResponse(client.newCall(request)))
    } catch (_: SocketTimeoutException) {
        failure(AppError.Timeout(client.readTimeoutMillis.toLong()))
    } catch (cause: IOException) {
        failure(AppError.Unavailable("Cannot reach the server: ${cause.message ?: cause.javaClass.simpleName}"))
    } catch (cause: IllegalArgumentException) {
        failure(AppError.InvalidArgument("The server address is not valid: ${cause.message}"))
    }

    private fun read(response: Response): AppResult<ByteArray> = response.use {
        val bytes = it.body.bytes()
        if (it.isSuccessful) AppResult.Success(bytes) else failure(errorFor(it.code, bytes))
    }

    private fun errorFor(code: Int, body: ByteArray): AppError = when {
        code in REDIRECT_CODES -> AppError.Blocked("The server tried to redirect the request; redirects are refused")
        code == UNAUTHORIZED || code == FORBIDDEN ->
            AppError.Blocked("The server refused the request (HTTP $code); check the token")
        code == NOT_FOUND -> AppError.Unavailable("Not found on the server (HTTP 404): ${snippet(body)}")
        else -> AppError.Unavailable("The server answered HTTP $code: ${snippet(body)}")
    }

    private fun snippet(body: ByteArray): String = body.decodeToString().take(SNIPPET_CHARS).trim()

    companion object {
        private const val CONNECT_SECONDS = 5L
        private const val READ_SECONDS = 120L
        private const val SNIPPET_CHARS = 200
        private const val UNAUTHORIZED = 401
        private const val FORBIDDEN = 403
        private const val NOT_FOUND = 404
        private val REDIRECT_CODES = 300..399

        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .followRedirects(false)
            .followSslRedirects(false)
            .connectTimeout(CONNECT_SECONDS, TimeUnit.SECONDS)
            .readTimeout(READ_SECONDS, TimeUnit.SECONDS)
            .build()
    }
}

private suspend fun awaitResponse(call: Call): Response = suspendCancellableCoroutine { continuation ->
    continuation.invokeOnCancellation { call.cancel() }
    call.enqueue(object : Callback {
        override fun onResponse(call: Call, response: Response) = continuation.resume(response)

        override fun onFailure(call: Call, e: IOException) {
            if (!continuation.isCancelled) continuation.resumeWith(Result.failure(e))
        }
    })
}

/** Joins an address and a path without doubling the slash. */
internal fun join(base: String, path: String): String = base.trim().trimEnd('/') + path
