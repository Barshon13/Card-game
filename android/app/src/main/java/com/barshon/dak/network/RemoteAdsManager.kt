package com.barshon.dak.network

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.runtime.Immutable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

@Immutable
data class RemoteSponsorAd(
    val enabled: Boolean = false,
    val admobEnabled: Boolean = false,
    val title: String = "Sponsored",
    val subtitle: String = "Tap to learn more",
    val imageUrl: String = "",
    val clickUrl: String = "",
    val showOnHome: Boolean = true,
    val showAfterMatch: Boolean = true,
) {
    val isDisplayable: Boolean
        get() = enabled && (title.isNotBlank() || subtitle.isNotBlank() || imageUrl.isNotBlank())

    val hasValidClickUrl: Boolean
        get() = isSafeHttpUrl(clickUrl)

    companion object {
        fun isSafeHttpUrl(raw: String?): Boolean {
            val trimmed = raw?.trim().orEmpty()
            if (trimmed.isEmpty()) return false
            val uri = runCatching { Uri.parse(trimmed) }.getOrNull() ?: return false
            val scheme = uri.scheme?.lowercase()
            return (scheme == "https" || scheme == "http") && !uri.host.isNullOrBlank()
        }
    }
}

/**
 * Lightweight zero-dependency Remote Sponsor Ads fetcher backed by GitHub `remote-ads.json`.
 * Fails silently offline so gameplay and startup are never blocked.
 */
object RemoteAdsManager {

    private const val REMOTE_ADS_URL =
        "https://raw.githubusercontent.com/Barshon13/Card-game/main/remote-ads.json"
    private const val CONNECT_TIMEOUT_MS = 5_000
    private const val READ_TIMEOUT_MS = 5_000
    private const val MAX_IMAGE_BYTES = 1_500_000

    suspend fun fetchSponsorAd(): RemoteSponsorAd = withContext(Dispatchers.IO) {
        runCatching {
            val conn = (URL(REMOTE_ADS_URL).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                useCaches = false
                setRequestProperty("Cache-Control", "no-cache")
                setRequestProperty("Accept", "application/json")
            }
            try {
                if (conn.responseCode !in 200..299) {
                    return@runCatching RemoteSponsorAd()
                }
                val body = conn.inputStream.bufferedReader().use { it.readText() }
                parseJson(body)
            } finally {
                conn.disconnect()
            }
        }.getOrDefault(RemoteSponsorAd())
    }

    suspend fun fetchAdImageBitmap(imageUrl: String): Bitmap? = withContext(Dispatchers.IO) {
        if (!RemoteSponsorAd.isSafeHttpUrl(imageUrl)) return@withContext null
        runCatching {
            val conn = (URL(imageUrl.trim()).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                instanceFollowRedirects = true
            }
            try {
                if (conn.responseCode !in 200..299) return@runCatching null
                val contentLength = conn.contentLength
                if (contentLength > MAX_IMAGE_BYTES) return@runCatching null
                val bytes = conn.inputStream.use { input ->
                    val out = java.io.ByteArrayOutputStream()
                    val buf = ByteArray(8192)
                    var total = 0
                    while (true) {
                        val read = input.read(buf)
                        if (read <= 0) break
                        total += read
                        if (total > MAX_IMAGE_BYTES) return@runCatching null
                        out.write(buf, 0, read)
                    }
                    out.toByteArray()
                }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            } finally {
                conn.disconnect()
            }
        }.getOrNull()
    }

    fun openSponsorLink(context: Context, clickUrl: String) {
        if (!RemoteSponsorAd.isSafeHttpUrl(clickUrl)) return
        runCatching {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(clickUrl.trim())).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }
    }

    private fun parseJson(raw: String): RemoteSponsorAd {
        val obj = JSONObject(raw)
        return RemoteSponsorAd(
            enabled = obj.optBoolean("enabled", false),
            admobEnabled = obj.optBoolean("admobEnabled", false),
            title = obj.optString("title", "Sponsored").trim().take(60),
            subtitle = obj.optString("subtitle", "Tap to learn more").trim().take(90),
            imageUrl = obj.optString("imageUrl", "").trim(),
            clickUrl = obj.optString("clickUrl", "").trim(),
            showOnHome = obj.optBoolean("showOnHome", true),
            showAfterMatch = obj.optBoolean("showAfterMatch", true),
        )
    }
}
