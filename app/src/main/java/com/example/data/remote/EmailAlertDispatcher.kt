package com.example.data.remote

import android.os.Build
import com.example.data.model.AlertDeliveryStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.net.InetAddress
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit

class EmailAlertDispatcher(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build(),
) {

    fun validateHttpsWebhookUrl(rawUrl: String): Result<String> {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty()) return Result.success("")
        return runCatching {
            val parsed = URL(trimmed)
            require(parsed.protocol.equals("https", ignoreCase = true)) {
                "Secure backend webhook must use HTTPS."
            }
            val host = parsed.host.lowercase()
            require(host.isNotBlank()) { "Invalid webhook hostname." }
            require(
                host != "localhost" &&
                    host != "127.0.0.1" &&
                    host != "::1" &&
                    !host.startsWith("10.") &&
                    !host.startsWith("192.168.") &&
                    !host.startsWith("169.254.")
            ) {
                "Private or loopback addresses are blocked for security."
            }
            trimmed
        }
    }

    suspend fun dispatchSecurityEmail(
        webhookUrl: String,
        recipientEmail: String,
        subject: String,
        body: String,
        eventCategory: String,
    ): AlertDeliveryStatus = withContext(Dispatchers.IO) {
        val cleanUrl = webhookUrl.trim()
        if (cleanUrl.isEmpty()) {
            return@withContext AlertDeliveryStatus.QUEUED_IN_CLOUD
        }
        val validation = validateHttpsWebhookUrl(cleanUrl)
        if (validation.isFailure) {
            return@withContext AlertDeliveryStatus.FAILED
        }
        try {
            val host = URL(cleanUrl).host
            val resolved = InetAddress.getByName(host)
            if (resolved.isLoopbackAddress || resolved.isSiteLocalAddress || resolved.isLinkLocalAddress) {
                return@withContext AlertDeliveryStatus.FAILED
            }

            val utcFmt = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply {
                timeZone = TimeZone.getTimeZone("UTC")
            }
            val payload = JSONObject().apply {
                put("to", recipientEmail)
                put("subject", subject)
                put("text", body)
                put("category", eventCategory)
                put("device", "${Build.MANUFACTURER} ${Build.MODEL}")
                put("timestamp", utcFmt.format(Date()))
                put("app", "Device Guard")
            }

            val request = Request.Builder()
                .url(cleanUrl)
                .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
                .header("Content-Type", "application/json")
                .build()

            client.newCall(request).execute().use { response ->
                if (response.isSuccessful) AlertDeliveryStatus.DISPATCHED
                else AlertDeliveryStatus.FAILED
            }
        } catch (_: Exception) {
            AlertDeliveryStatus.FAILED
        }
    }
}
