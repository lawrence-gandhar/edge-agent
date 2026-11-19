package com.personal.edgeagent.update

import com.personal.edgeagent.core.common.AppError
import com.personal.edgeagent.core.common.AppResult
import com.personal.edgeagent.core.common.DefaultDispatcherProvider
import com.personal.edgeagent.core.common.failure
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

private const val BUFFER_BYTES = 64 * 1024
private const val PERCENT = 100L
private const val MAX_MANIFEST_BYTES = 64 * 1024L

/**
 * The update check's only network code (ADR-051, with `:remote:ollama`). It contacts the address the person entered
 * and nothing else: redirects are refused, so a server cannot send the app somewhere it did not agree to.
 */
class UpdateHttp(
    private val client: OkHttpClient = defaultClient(),
    private val io: CoroutineDispatcher = DefaultDispatcherProvider.io,
) {
    suspend fun text(url: String): AppResult<String> = call(url) { response ->
        val source = response.body.source()
        if (source.request(MAX_MANIFEST_BYTES + 1)) {
            failure(AppError.InvalidArgument("The update file on the server is too large"))
        } else {
            AppResult.Success(source.readUtf8())
        }
    }

    /** Streams the body to [target], reporting whole percents (0 to 100) of [expectedBytes]. */
    suspend fun download(url: String, target: File, expectedBytes: Long, onPercent: (Int) -> Unit): AppResult<Unit> =
        call(url) { response ->
            target.parentFile?.mkdirs()
            response.body.byteStream().use { input ->
                target.outputStream().use { copy(input, it, expectedBytes, onPercent) }
            }
            AppResult.Success(Unit)
        }

    private suspend fun copy(input: InputStream, out: OutputStream, expected: Long, report: (Int) -> Unit) {
        val buffer = ByteArray(BUFFER_BYTES)
        var done = 0L
        while (true) {
            currentCoroutineContext().ensureActive()
            val read = input.read(buffer)
            if (read < 0) return
            out.write(buffer, 0, read)
            done += read
            report((done * PERCENT / expected).toInt().coerceIn(0, PERCENT.toInt()))
        }
    }

    private suspend fun <T> call(url: String, handle: suspend (Response) -> AppResult<T>): AppResult<T> =
        withContext(io) {
            try {
                awaitResponse(client.newCall(Request.Builder().url(url).build())).use { response ->
                    if (response.isSuccessful) handle(response) else failure(errorFor(response.code))
                }
            } catch (cause: IOException) {
                failure(AppError.Unavailable("Cannot reach the update server: ${cause.message ?: "no connection"}"))
            } catch (cause: IllegalArgumentException) {
                failure(AppError.InvalidArgument("The update address is not valid: ${cause.message}"))
            }
        }

    private fun errorFor(code: Int): AppError = when (code) {
        in REDIRECT_CODES -> AppError.Blocked("The server tried to redirect the request; redirects are refused")
        NOT_FOUND -> AppError.Unavailable("Nothing published there yet (HTTP 404)")
        else -> AppError.Unavailable("The update server answered HTTP $code")
    }

    companion object {
        private const val CONNECT_SECONDS = 5L
        private const val READ_SECONDS = 60L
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
