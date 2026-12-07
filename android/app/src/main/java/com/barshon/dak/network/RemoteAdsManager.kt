package com.barshon.dak.network

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.runtime.Immutable
import com.barshon.dak.BuildConfig
import com.google.android.gms.tasks.Tasks
import com.google.firebase.remoteconfig.FirebaseRemoteConfig
import com.google.firebase.remoteconfig.FirebaseRemoteConfigSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.TimeUnit

@Immutable
data class RemoteAdConfig(
    val enabled: Boolean = true,
    val admobEnabled: Boolean = true,
    val showBannerOnHome: Boolean = true,
    val showInterstitialAfterMatch: Boolean = true,
    val bannerAdUnitId: String = DEFAULT_TEST_BANNER_ID,
    val interstitialAdUnitId: String = DEFAULT_TEST_INTERSTITIAL_ID,
    val minRequiredVersionCode: Int = 1,
    val latestVersionCode: Int = BuildConfig.VERSION_CODE,
    val updateTitle: String = DEFAULT_UPDATE_TITLE,
    val updateMessage: String = DEFAULT_UPDATE_MESSAGE,
    val title: String = "DAK 2v2 Card Game",
    val subtitle: String = "Play Solo, Online Room & Offline Bluetooth",
    val imageUrl: String = "",
    val clickUrl: String = "",
    val showOnHome: Boolean = true,
    val showAfterMatch: Boolean = true,
) {
    val isDisplayable: Boolean
        get() = enabled && !admobEnabled && (title.isNotBlank() || subtitle.isNotBlank() || imageUrl.isNotBlank())

    val hasValidClickUrl: Boolean
        get() = isSafeHttpUrl(clickUrl)

    val isForceUpdateRequired: Boolean
        get() = BuildConfig.VERSION_CODE < minRequiredVersionCode

    val isSoftUpdateAvailable: Boolean
        get() = BuildConfig.VERSION_CODE >= minRequiredVersionCode && BuildConfig.VERSION_CODE < latestVersionCode

    companion object {
        const val DEFAULT_TEST_BANNER_ID = "ca-app-pub-3940256099942544/6300978111"
        const val DEFAULT_TEST_INTERSTITIAL_ID = "ca-app-pub-3940256099942544/1033173712"
        const val DEFAULT_UPDATE_TITLE = "New DAK Update Available"
        const val DEFAULT_UPDATE_MESSAGE =
            "Update DAK on Google Play for the latest multiplayer stability, smart AI bidding, and smooth card table improvements."

        fun isSafeHttpUrl(raw: String?): Boolean {
            val trimmed = raw?.trim().orEmpty()
            if (trimmed.isEmpty()) return false
            val uri = runCatching { Uri.parse(trimmed) }.getOrNull() ?: return false
            val scheme = uri.scheme?.lowercase()
            return (scheme == "https" || scheme == "http") && !uri.host.isNullOrBlank()
        }
    }
}

typealias RemoteSponsorAd = RemoteAdConfig

/**
 * Dual-Source Remote Config & Update Enforcement Manager:
 * 1. Primary source: GitHub `remote-ads.json` (`admobEnabled`, `minRequiredVersionCode`, `latestVersionCode`, `updateTitle`, `updateMessage`, etc.)
 * 2. Automatic fallback: Firebase Remote Config (`FirebaseRemoteConfig`) if GitHub is unreachable or blocked.
 */
object RemoteAdsManager {

    private const val REMOTE_ADS_URL =
        "https://raw.githubusercontent.com/Barshon13/Card-game/main/remote-ads.json"
    private const val CONNECT_TIMEOUT_MS = 5_000
    private const val READ_TIMEOUT_MS = 5_000
    private const val MAX_IMAGE_BYTES = 1_500_000

    private val _config = MutableStateFlow(RemoteAdConfig())
    val config: StateFlow<RemoteAdConfig> = _config.asStateFlow()

    suspend fun fetchSponsorAd(): RemoteAdConfig = withContext(Dispatchers.IO) {
        val githubResult = runCatching {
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
                    throw IllegalStateException("HTTP ${conn.responseCode}")
                }
                val body = conn.inputStream.bufferedReader().use { it.readText() }
                parseJson(body)
            } finally {
                conn.disconnect()
            }
        }.getOrNull()

        val resolved = githubResult ?: fetchFromFirebaseRemoteConfigFallback() ?: _config.value
        _config.value = resolved
        resolved
    }

    private fun fetchFromFirebaseRemoteConfigFallback(): RemoteAdConfig? = runCatching {
        val remoteConfig = FirebaseRemoteConfig.getInstance()
        val settings = FirebaseRemoteConfigSettings.Builder()
            .setMinimumFetchIntervalInSeconds(300L)
            .build()
        Tasks.await(remoteConfig.setConfigSettingsAsync(settings), 3, TimeUnit.SECONDS)

        val defaults = mapOf<String, Any>(
            "enabled" to false,
            "admobEnabled" to true,
            "showBannerOnHome" to true,
            "showInterstitialAfterMatch" to true,
            "bannerAdUnitId" to RemoteAdConfig.DEFAULT_TEST_BANNER_ID,
            "interstitialAdUnitId" to RemoteAdConfig.DEFAULT_TEST_INTERSTITIAL_ID,
            "minRequiredVersionCode" to 1L,
            "latestVersionCode" to BuildConfig.VERSION_CODE.toLong(),
            "updateTitle" to RemoteAdConfig.DEFAULT_UPDATE_TITLE,
            "updateMessage" to RemoteAdConfig.DEFAULT_UPDATE_MESSAGE,
            "title" to "DAK 2v2 Card Game",
            "subtitle" to "Play Solo, Online Room & Offline Bluetooth",
            "imageUrl" to "",
            "clickUrl" to "",
            "showOnHome" to true,
            "showAfterMatch" to true,
        )
        Tasks.await(remoteConfig.setDefaultsAsync(defaults), 3, TimeUnit.SECONDS)
        runCatching {
            Tasks.await(remoteConfig.fetchAndActivate(), 5, TimeUnit.SECONDS)
        }

        // Support either a full JSON string key "remote_ads_json" or individual Firebase Remote Config keys
        val embeddedJson = remoteConfig.getString("remote_ads_json").trim()
        if (embeddedJson.startsWith("{") && embeddedJson.endsWith("}")) {
            return@runCatching parseJson(embeddedJson)
        }

        val bannerId = remoteConfig.getString("bannerAdUnitId")
            .trim()
            .ifBlank { RemoteAdConfig.DEFAULT_TEST_BANNER_ID }
        val interstitialId = remoteConfig.getString("interstitialAdUnitId")
            .trim()
            .ifBlank { RemoteAdConfig.DEFAULT_TEST_INTERSTITIAL_ID }
        val minReq = remoteConfig.getLong("minRequiredVersionCode").toInt().coerceAtLeast(1)
        val latest = remoteConfig.getLong("latestVersionCode").toInt().coerceAtLeast(minReq)
        val upTitle = remoteConfig.getString("updateTitle")
            .trim()
            .ifBlank { RemoteAdConfig.DEFAULT_UPDATE_TITLE }
            .take(70)
        val upMsg = remoteConfig.getString("updateMessage")
            .trim()
            .ifBlank { RemoteAdConfig.DEFAULT_UPDATE_MESSAGE }
            .take(240)

        RemoteAdConfig(
            enabled = remoteConfig.getBoolean("enabled"),
            admobEnabled = remoteConfig.getBoolean("admobEnabled"),
            showBannerOnHome = remoteConfig.getBoolean("showBannerOnHome"),
            showInterstitialAfterMatch = remoteConfig.getBoolean("showInterstitialAfterMatch"),
            bannerAdUnitId = bannerId,
            interstitialAdUnitId = interstitialId,
            minRequiredVersionCode = minReq,
            latestVersionCode = latest,
            updateTitle = upTitle,
            updateMessage = upMsg,
            title = remoteConfig.getString("title").trim().ifBlank { "DAK 2v2 Card Game" }.take(60),
            subtitle = remoteConfig.getString("subtitle").trim().ifBlank { "Tap to learn more" }.take(90),
            imageUrl = remoteConfig.getString("imageUrl").trim(),
            clickUrl = remoteConfig.getString("clickUrl").trim(),
            showOnHome = remoteConfig.getBoolean("showOnHome"),
            showAfterMatch = remoteConfig.getBoolean("showAfterMatch"),
        )
    }.getOrNull()

    suspend fun fetchAdImageBitmap(imageUrl: String): Bitmap? = withContext(Dispatchers.IO) {
        if (!RemoteAdConfig.isSafeHttpUrl(imageUrl)) return@withContext null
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
        if (!RemoteAdConfig.isSafeHttpUrl(clickUrl)) return
        runCatching {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(clickUrl.trim())).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }
    }

    private fun parseJson(raw: String): RemoteAdConfig {
        val obj = JSONObject(raw)
        val bannerId = obj.optString("bannerAdUnitId", RemoteAdConfig.DEFAULT_TEST_BANNER_ID)
            .trim()
            .ifBlank { RemoteAdConfig.DEFAULT_TEST_BANNER_ID }
        val interstitialId = obj.optString("interstitialAdUnitId", RemoteAdConfig.DEFAULT_TEST_INTERSTITIAL_ID)
            .trim()
            .ifBlank { RemoteAdConfig.DEFAULT_TEST_INTERSTITIAL_ID }
        val minReq = obj.optInt("minRequiredVersionCode", 1).coerceAtLeast(1)
        val latest = obj.optInt("latestVersionCode", BuildConfig.VERSION_CODE).coerceAtLeast(minReq)
        val updateTitle = obj.optString("updateTitle", RemoteAdConfig.DEFAULT_UPDATE_TITLE)
            .trim()
            .ifBlank { RemoteAdConfig.DEFAULT_UPDATE_TITLE }
            .take(70)
        val updateMessage = obj.optString("updateMessage", RemoteAdConfig.DEFAULT_UPDATE_MESSAGE)
            .trim()
            .ifBlank { RemoteAdConfig.DEFAULT_UPDATE_MESSAGE }
            .take(240)

        return RemoteAdConfig(
            enabled = obj.optBoolean("enabled", true),
            admobEnabled = obj.optBoolean("admobEnabled", true),
            showBannerOnHome = obj.optBoolean("showBannerOnHome", true),
            showInterstitialAfterMatch = obj.optBoolean("showInterstitialAfterMatch", true),
            bannerAdUnitId = bannerId,
            interstitialAdUnitId = interstitialId,
            minRequiredVersionCode = minReq,
            latestVersionCode = latest,
            updateTitle = updateTitle,
            updateMessage = updateMessage,
            title = obj.optString("title", "Sponsored").trim().take(60),
            subtitle = obj.optString("subtitle", "Tap to learn more").trim().take(90),
            imageUrl = obj.optString("imageUrl", "").trim(),
            clickUrl = obj.optString("clickUrl", "").trim(),
            showOnHome = obj.optBoolean("showOnHome", true),
            showAfterMatch = obj.optBoolean("showAfterMatch", true),
        )
    }
}
