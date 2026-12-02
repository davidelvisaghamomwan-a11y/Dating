package com.example.data

import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Interceptor
import okhttp3.MediaType
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okio.BufferedSink
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

data class WorkerMediaUploadResponse(
    val objectKey: String,
    val storagePath: String,
    val bucketBinding: String,
    val visibility: String,
    val mediaKind: String,
    val contentType: String,
    val byteSize: Long,
    val ownerUid: String,
    val mediaUrl: String,
    val originalUrl: String,
    val thumbnailUrl: String? = null,
    val cloudinaryPublicId: String? = null,
    val cloudinaryOptimized: Boolean = false,
    val uploadedAt: String = ""
)

data class WorkerHealthStatus(
    val ok: Boolean,
    val service: String,
    val publicBucketBound: Boolean,
    val privateBucketBound: Boolean,
    val cloudinaryConfigured: Boolean,
    val signingConfigured: Boolean
)

class WorkerMediaException(
    val httpStatus: Int,
    val errorCode: String,
    override val message: String,
    val isRetryable: Boolean = false,
    cause: Throwable? = null
) : IOException(message, cause)

/**
 * Reusable OkHttp client for Kindred's Cloudflare Worker (`kindred-media-api`) backed by
 * Cloudflare R2 (`KINDRED_PUBLIC` / future `KINDRED_PRIVATE`) and Cloudinary.
 *
 * Guarantees:
 * - Authenticates every protected request with a live Firebase ID Token (`Authorization: Bearer`).
 * - Streams multipart uploads with real-time byte-level progress callbacks.
 * - Cancels the underlying OkHttp [Call] immediately when the calling coroutine is cancelled.
 * - Retries transient network errors and 5xx/429 responses with backoff, plus single forced ID
 *   token refresh on HTTP 401.
 * - Attaches Firebase ID tokens ONLY to configured Worker `/media/private/` URLs, never to
 *   public Cloudinary URLs or external third-party hosts.
 */
class KindredMediaApiClient(
    private val baseUrlProvider: () -> String = { KindredMediaConfig.defaultBaseUrl() },
    private val idTokenProvider: suspend (forceRefresh: Boolean) -> String? = { forceRefresh ->
        FirebaseAuth.getInstance().currentUser?.getIdToken(forceRefresh)?.await()?.token
    },
    private val httpClient: OkHttpClient = defaultOkHttpClient()
) {
    fun isConfigured(): Boolean = KindredMediaConfig.isConfiguredWorkerUrl(baseUrlProvider())

    fun buildAuthenticatedImageClient(): OkHttpClient {
        return httpClient.newBuilder()
            .addInterceptor(PrivateMediaAuthInterceptor(baseUrlProvider, idTokenProvider))
            .build()
    }

    suspend fun checkHealth(timeoutMs: Long = 10_000L): Result<WorkerHealthStatus> = withContext(Dispatchers.IO) {
        runCatching {
            val baseUrl = requireConfiguredBaseUrl()
            val request = Request.Builder()
                .url(KindredMediaConfig.buildEndpoint(baseUrl, "/health"))
                .get()
                .build()
            withTimeout(timeoutMs) {
                executeCall(request).use { response ->
                    val bodyStr = response.body?.string().orEmpty()
                    if (!response.isSuccessful) {
                        throw parseWorkerError(response.code, bodyStr)
                    }
                    val json = JSONObject(bodyStr)
                    WorkerHealthStatus(
                        ok = json.optBoolean("ok", false),
                        service = json.optString("service"),
                        publicBucketBound = json.optBoolean("publicBucketBound", false),
                        privateBucketBound = json.optBoolean("privateBucketBound", false),
                        cloudinaryConfigured = json.optBoolean("cloudinaryConfigured", false),
                        signingConfigured = json.optBoolean("signingConfigured", false)
                    )
                }
            }
        }
    }

    suspend fun uploadFileMultipart(
        file: File,
        objectKey: String,
        contentType: String,
        participantUids: List<String> = emptyList(),
        timeoutMs: Long = DEFAULT_UPLOAD_TIMEOUT_MS,
        onProgress: (Float) -> Unit = {}
    ): Result<WorkerMediaUploadResponse> = withContext(Dispatchers.IO) {
        if (!file.exists() || !file.isFile || file.length() <= 0L) {
            return@withContext Result.failure(IllegalArgumentException("Media file is missing or empty."))
        }
        val cleanContentType = contentType.trim().ifBlank { "application/octet-stream" }
        val filePart = ProgressStreamingRequestBody(
            totalBytes = file.length(),
            mediaType = cleanContentType.toMediaTypeOrNull(),
            streamOpener = { FileInputStream(file) },
            onProgress = { fraction ->
                onProgress((0.02f + fraction * 0.93f).coerceIn(0.02f, 0.95f))
            }
        )
        executeMultipartUpload(
            objectKey = objectKey,
            fileName = file.name.ifBlank { objectKey.substringAfterLast('/') },
            contentType = cleanContentType,
            fileRequestBody = filePart,
            participantUids = participantUids,
            timeoutMs = timeoutMs,
            onProgress = onProgress
        )
    }

    suspend fun uploadBytesMultipart(
        bytes: ByteArray,
        objectKey: String,
        contentType: String,
        participantUids: List<String> = emptyList(),
        timeoutMs: Long = DEFAULT_UPLOAD_TIMEOUT_MS,
        onProgress: (Float) -> Unit = {}
    ): Result<WorkerMediaUploadResponse> = withContext(Dispatchers.IO) {
        if (bytes.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("Media payload is empty."))
        }
        val cleanContentType = contentType.trim().ifBlank { "application/octet-stream" }
        val bytesPart = ProgressStreamingRequestBody(
            totalBytes = bytes.size.toLong(),
            mediaType = cleanContentType.toMediaTypeOrNull(),
            streamOpener = { bytes.inputStream() },
            onProgress = { fraction ->
                onProgress((0.02f + fraction * 0.93f).coerceIn(0.02f, 0.95f))
            }
        )
        executeMultipartUpload(
            objectKey = objectKey,
            fileName = objectKey.substringAfterLast('/').ifBlank { "upload.bin" },
            contentType = cleanContentType,
            fileRequestBody = bytesPart,
            participantUids = participantUids,
            timeoutMs = timeoutMs,
            onProgress = onProgress
        )
    }

    private suspend fun executeMultipartUpload(
        objectKey: String,
        fileName: String,
        contentType: String,
        fileRequestBody: RequestBody,
        participantUids: List<String>,
        timeoutMs: Long,
        onProgress: (Float) -> Unit
    ): Result<WorkerMediaUploadResponse> {
        val cleanKey = objectKey.trim().trimStart('/')
        if (cleanKey.isBlank()) {
            return Result.failure(IllegalArgumentException("Object key is missing."))
        }
        val baseUrl = runCatching { requireConfiguredBaseUrl() }.getOrElse {
            return Result.failure(it)
        }
        val cleanParticipants = participantUids
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .distinct()
            .joinToString(",")

        return try {
            val responseObj = withTimeout(timeoutMs) {
                executeWithAuthAndRetry(maxAttempts = DEFAULT_MAX_RETRY_ATTEMPTS) { token ->
                    onProgress(0.02f)
                    val multipart = MultipartBody.Builder()
                        .setType(MultipartBody.FORM)
                        .addFormDataPart("objectKey", cleanKey)
                        .addFormDataPart("contentType", contentType)
                        .apply {
                            if (cleanParticipants.isNotBlank()) {
                                addFormDataPart("participants", cleanParticipants)
                            }
                        }
                        .addFormDataPart("file", fileName, fileRequestBody)
                        .build()

                    val reqBuilder = Request.Builder()
                        .url(KindredMediaConfig.buildEndpoint(baseUrl, "/media/upload"))
                        .header("Authorization", "Bearer $token")
                        .header("X-Object-Key", cleanKey)
                    if (cleanParticipants.isNotBlank()) {
                        reqBuilder.header("X-Match-Participants", cleanParticipants)
                    }
                    reqBuilder.post(multipart)

                    executeCall(reqBuilder.build()).use { response ->
                        val bodyText = response.body?.string().orEmpty()
                        if (!response.isSuccessful) {
                            throw parseWorkerError(response.code, bodyText)
                        }
                        onProgress(0.98f)
                        parseUploadResponse(bodyText)
                    }
                }
            }
            onProgress(1f)
            Result.success(responseObj)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun refreshSignedPrivateUrl(
        objectKey: String,
        timeoutMs: Long = DEFAULT_CONTROL_TIMEOUT_MS
    ): Result<String> = withContext(Dispatchers.IO) {
        val cleanKey = objectKey.trim().trimStart('/')
        if (cleanKey.isBlank()) {
            return@withContext Result.failure(IllegalArgumentException("Object key is missing."))
        }
        val baseUrl = runCatching { requireConfiguredBaseUrl() }.getOrElse {
            return@withContext Result.failure(it)
        }
        return@withContext try {
            val signedUrl = withTimeout(timeoutMs) {
                executeWithAuthAndRetry(maxAttempts = 2) { token ->
                    val jsonBody = JSONObject().put("objectKey", cleanKey).toString()
                    val body = jsonBody.toRequestBody(JSON_MEDIA_TYPE)
                    val request = Request.Builder()
                        .url(KindredMediaConfig.buildEndpoint(baseUrl, "/media/sign-url"))
                        .header("Authorization", "Bearer $token")
                        .post(body)
                        .build()
                    executeCall(request).use { response ->
                        val bodyText = response.body?.string().orEmpty()
                        if (!response.isSuccessful) {
                            throw parseWorkerError(response.code, bodyText)
                        }
                        val json = JSONObject(bodyText)
                        val url = json.optString("url").trim()
                        if (url.isBlank()) {
                            throw WorkerMediaException(502, "INVALID_RESPONSE", "Signed URL was missing in response.")
                        }
                        url
                    }
                }
            }
            Result.success(signedUrl)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun deleteObject(
        objectKey: String,
        timeoutMs: Long = DEFAULT_CONTROL_TIMEOUT_MS
    ): Result<Boolean> = withContext(Dispatchers.IO) {
        val cleanKey = objectKey.trim().trimStart('/')
        if (cleanKey.isBlank()) return@withContext Result.success(true)
        val baseUrl = runCatching { requireConfiguredBaseUrl() }.getOrElse {
            return@withContext Result.failure(it)
        }
        return@withContext try {
            val deleted = withTimeout(timeoutMs) {
                executeWithAuthAndRetry(maxAttempts = 2) { token ->
                    val encodedKey = URLEncoder.encode(cleanKey, "UTF-8")
                    val request = Request.Builder()
                        .url(KindredMediaConfig.buildEndpoint(baseUrl, "/media/object?key=$encodedKey"))
                        .header("Authorization", "Bearer $token")
                        .delete()
                        .build()
                    executeCall(request).use { response ->
                        if (response.code == 404) {
                            return@executeWithAuthAndRetry true
                        }
                        val bodyText = response.body?.string().orEmpty()
                        if (!response.isSuccessful) {
                            throw parseWorkerError(response.code, bodyText)
                        }
                        true
                    }
                }
            }
            Result.success(deleted)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun downloadBytesAuthorized(
        url: String,
        timeoutMs: Long = DEFAULT_DOWNLOAD_TIMEOUT_MS
    ): Result<ByteArray> = withContext(Dispatchers.IO) {
        val cleanUrl = url.trim()
        if (cleanUrl.isBlank()) {
            return@withContext Result.failure(IllegalArgumentException("Media URL is empty."))
        }
        return@withContext try {
            val bytes = withTimeout(timeoutMs) {
                val request = buildAuthorizedDownloadRequest(cleanUrl)
                executeCall(request).use { response ->
                    if (!response.isSuccessful) {
                        val errBody = response.body?.string().orEmpty()
                        throw parseWorkerError(response.code, errBody)
                    }
                    val data = response.body?.bytes() ?: ByteArray(0)
                    if (data.isEmpty()) throw IOException("Downloaded media was empty.")
                    data
                }
            }
            Result.success(bytes)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun downloadToFileAuthorized(
        url: String,
        targetFile: File,
        timeoutMs: Long = DEFAULT_DOWNLOAD_TIMEOUT_MS
    ): Result<File> = withContext(Dispatchers.IO) {
        val cleanUrl = url.trim()
        if (cleanUrl.isBlank()) {
            return@withContext Result.failure(IllegalArgumentException("Media URL is empty."))
        }
        targetFile.parentFile?.mkdirs()
        val stagingFile = File(targetFile.parentFile, "${targetFile.name}.tmp")
        return@withContext try {
            withTimeout(timeoutMs) {
                val request = buildAuthorizedDownloadRequest(cleanUrl)
                executeCall(request).use { response ->
                    if (!response.isSuccessful) {
                        val errBody = response.body?.string().orEmpty()
                        throw parseWorkerError(response.code, errBody)
                    }
                    val bodyStream = response.body?.byteStream()
                        ?: throw IOException("Downloaded media body was empty.")
                    bodyStream.use { input ->
                        FileOutputStream(stagingFile).use { output ->
                            val buf = ByteArray(32 * 1024)
                            while (true) {
                                val read = input.read(buf)
                                if (read <= 0) break
                                output.write(buf, 0, read)
                            }
                            output.flush()
                        }
                    }
                }
                if (!stagingFile.exists() || stagingFile.length() <= 0L) {
                    stagingFile.delete()
                    throw IOException("Downloaded media file was empty.")
                }
                if (targetFile.exists()) targetFile.delete()
                if (!stagingFile.renameTo(targetFile)) {
                    stagingFile.copyTo(targetFile, overwrite = true)
                    stagingFile.delete()
                }
            }
            Result.success(targetFile)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        } finally {
            runCatching { if (stagingFile.exists()) stagingFile.delete() }
        }
    }

    private suspend fun buildAuthorizedDownloadRequest(url: String): Request {
        val builder = Request.Builder().url(url).get()
        if (shouldAttachBearerAuth(url, baseUrlProvider())) {
            val token = idTokenProvider(false)?.trim()
            if (!token.isNullOrBlank()) {
                builder.header("Authorization", "Bearer $token")
            }
        }
        return builder.build()
    }

    private suspend fun <T> executeWithAuthAndRetry(
        maxAttempts: Int,
        block: suspend (token: String) -> T
    ): T {
        var refreshedOnUnauthorized = false
        var forceTokenRefreshNext = false
        var lastError: Throwable? = null
        val safeAttempts = maxAttempts.coerceIn(1, 4)

        for (attempt in 1..safeAttempts) {
            val token = idTokenProvider(forceTokenRefreshNext)?.trim().orEmpty()
            forceTokenRefreshNext = false
            if (token.isBlank()) {
                throw WorkerMediaException(
                    httpStatus = 401,
                    errorCode = "AUTH_REQUIRED",
                    message = "Authentication required: please sign in before accessing media.",
                    isRetryable = false
                )
            }
            try {
                return block(token)
            } catch (e: CancellationException) {
                throw e
            } catch (e: WorkerMediaException) {
                lastError = e
                if (e.httpStatus == 401 && !refreshedOnUnauthorized && attempt < safeAttempts) {
                    refreshedOnUnauthorized = true
                    forceTokenRefreshNext = true
                    delay(200L)
                    continue
                }
                if (!e.isRetryable || attempt >= safeAttempts) {
                    throw e
                }
                delay(retryBackoffMs(attempt))
            } catch (e: IOException) {
                lastError = e
                if (attempt >= safeAttempts) {
                    throw e
                }
                delay(retryBackoffMs(attempt))
            }
        }
        throw lastError ?: IOException("Media request failed after $safeAttempts attempts.")
    }

    private fun retryBackoffMs(attempt: Int): Long = when (attempt) {
        1 -> 350L
        2 -> 900L
        else -> 1_800L
    }

    private fun requireConfiguredBaseUrl(): String {
        val url = baseUrlProvider().trim().trimEnd('/')
        if (!KindredMediaConfig.isConfiguredWorkerUrl(url)) {
            throw WorkerMediaException(
                httpStatus = 503,
                errorCode = "WORKER_URL_NOT_CONFIGURED",
                message = "Cloudflare Worker URL is still set to the placeholder ($url).",
                isRetryable = false
            )
        }
        return url
    }

    private suspend fun executeCall(request: Request): Response = suspendCancellableCoroutine { cont ->
        val call = httpClient.newCall(request)
        cont.invokeOnCancellation {
            runCatching { call.cancel() }
        }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (cont.isActive) {
                    cont.resumeWithException(e)
                }
            }

            override fun onResponse(call: Call, response: Response) {
                if (cont.isActive) {
                    cont.resume(response)
                } else {
                    response.close()
                }
            }
        })
    }

    private fun parseUploadResponse(bodyText: String): WorkerMediaUploadResponse {
        val json = JSONObject(bodyText)
        val mediaUrl = json.optString("mediaUrl").trim()
        val objectKey = json.optString("objectKey").trim()
        if (mediaUrl.isBlank() || objectKey.isBlank()) {
            throw WorkerMediaException(
                httpStatus = 502,
                errorCode = "INVALID_UPLOAD_RESPONSE",
                message = "Media backend returned an incomplete upload response.",
                isRetryable = true
            )
        }
        val thumb = json.optString("thumbnailUrl").trim().takeIf { it.isNotBlank() }
        val publicId = json.optString("cloudinaryPublicId").trim().takeIf { it.isNotBlank() }
        return WorkerMediaUploadResponse(
            objectKey = objectKey,
            storagePath = json.optString("storagePath").trim().ifBlank { objectKey },
            bucketBinding = json.optString("bucketBinding"),
            visibility = json.optString("visibility").ifBlank { "public" },
            mediaKind = json.optString("mediaKind"),
            contentType = json.optString("contentType"),
            byteSize = json.optLong("byteSize", 0L),
            ownerUid = json.optString("ownerUid"),
            mediaUrl = mediaUrl,
            originalUrl = json.optString("originalUrl").trim().ifBlank { mediaUrl },
            thumbnailUrl = thumb,
            cloudinaryPublicId = publicId,
            cloudinaryOptimized = json.optBoolean("cloudinaryOptimized", false),
            uploadedAt = json.optString("uploadedAt")
        )
    }

    private fun parseWorkerError(httpStatus: Int, bodyText: String): WorkerMediaException {
        val json = runCatching { JSONObject(bodyText) }.getOrNull()
        val code = json?.optString("error")?.trim().orEmpty().ifBlank { "HTTP_$httpStatus" }
        val rawMsg = json?.optString("message")?.trim().orEmpty()
        val retryable = httpStatus == 408 || httpStatus == 429 || httpStatus in 500..599
        val message = when (httpStatus) {
            401 -> rawMsg.ifBlank { "Session expired (HTTP 401). Please sign in again." }
            403 -> rawMsg.ifBlank { "Permission denied by media security policy (HTTP 403)." }
            413 -> rawMsg.ifBlank { "Selected media exceeds maximum allowed upload size." }
            415 -> rawMsg.ifBlank { "Unsupported media file type." }
            429 -> "Too many media requests right now. Retrying shortly."
            in 500..599 -> rawMsg.ifBlank { "Media server error (HTTP $httpStatus). Please retry." }
            else -> rawMsg.ifBlank { "Media upload failed (HTTP $httpStatus)." }
        }
        return WorkerMediaException(
            httpStatus = httpStatus,
            errorCode = code,
            message = message,
            isRetryable = retryable
        )
    }

    private class ProgressStreamingRequestBody(
        private val totalBytes: Long,
        private val mediaType: MediaType?,
        private val streamOpener: () -> java.io.InputStream,
        private val onProgress: (Float) -> Unit
    ) : RequestBody() {
        override fun contentType(): MediaType? = mediaType
        override fun contentLength(): Long = totalBytes
        override fun isOneShot(): Boolean = false

        override fun writeTo(sink: BufferedSink) {
            val safeTotal = totalBytes.coerceAtLeast(1L)
            val buffer = ByteArray(STREAM_BUFFER_BYTES)
            var uploaded = 0L
            var lastReportedPct = -1

            streamOpener().use { input ->
                while (true) {
                    val read = input.read(buffer)
                    if (read <= 0) break
                    sink.write(buffer, 0, read)
                    uploaded += read
                    val fraction = (uploaded.toFloat() / safeTotal.toFloat()).coerceIn(0f, 1f)
                    val pct = (fraction * 100f).toInt()
                    if (pct != lastReportedPct) {
                        lastReportedPct = pct
                        onProgress(fraction)
                    }
                }
            }
        }
    }

    private class PrivateMediaAuthInterceptor(
        private val baseUrlProvider: () -> String,
        private val idTokenProvider: suspend (forceRefresh: Boolean) -> String?
    ) : Interceptor {
        override fun intercept(chain: Interceptor.Chain): Response {
            val request = chain.request()
            val urlStr = request.url.toString()
            if (!shouldAttachBearerAuth(urlStr, baseUrlProvider()) ||
                request.header("Authorization") != null
            ) {
                return chain.proceed(request)
            }
            val token = kotlinx.coroutines.runBlocking {
                runCatching { idTokenProvider(false)?.trim() }.getOrNull()
            }
            if (token.isNullOrBlank()) {
                return chain.proceed(request)
            }
            val authedRequest = request.newBuilder()
                .header("Authorization", "Bearer $token")
                .build()
            return chain.proceed(authedRequest)
        }
    }

    companion object {
        const val DEFAULT_UPLOAD_TIMEOUT_MS = 90_000L
        const val DEFAULT_CONTROL_TIMEOUT_MS = 15_000L
        const val DEFAULT_DOWNLOAD_TIMEOUT_MS = 30_000L
        private const val DEFAULT_MAX_RETRY_ATTEMPTS = 3
        private const val STREAM_BUFFER_BYTES = 16 * 1024
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaTypeOrNull()

        fun defaultOkHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(45, TimeUnit.SECONDS)
            .writeTimeout(60, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()

        internal fun shouldAttachBearerAuth(url: String, configuredBaseUrl: String): Boolean {
            if (!KindredMediaConfig.isPrivateMediaUrl(url)) return false
            val baseHost = configuredBaseUrl
                .trim()
                .substringAfter("://", "")
                .substringBefore("/")
                .lowercase()
            if (baseHost.isBlank()) return false
            val requestHost = url
                .trim()
                .substringAfter("://", "")
                .substringBefore("/")
                .lowercase()
            return requestHost == baseHost
        }
    }
}
