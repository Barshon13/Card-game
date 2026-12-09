package com.barshon.dak.network

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.runtime.Immutable
import com.barshon.dak.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

@Immutable
data class RemoteAdConfig(
    val enabled: Boolean = true,
    val admobEnabled: Boolean = true,
    val bannerEnabled: Boolean = true,
    val showBannerOnHome: Boolean = true,
    val showInterstitialAfterMatch: Boolean = true,
    val interstitialCooldownSec: Int = DEFAULT_INTERSTITIAL_COOLDOWN_SEC,
    val rewardedThemeEnabled: Boolean = true,
    val bannerAdUnitId: String = DEFAULT_TEST_BANNER_ID,
    val interstitialAdUnitId: String = DEFAULT_TEST_INTERSTITIAL_ID,
    val rewardedAdUnitId: String = DEFAULT_TEST_REWARDED_ID,
    val minRequiredVersionCode: Int = BuildConfig.VERSION_CODE,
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

    companion object {
        const val DEFAULT_TEST_BANNER_ID = "ca-app-pub-3940256099942544/6300978111"
        const val DEFAULT_TEST_INTERSTITIAL_ID = "ca-app-pub-3940256099942544/1033173712"
        const val DEFAULT_TEST_REWARDED_ID = "ca-app-pub-3940256099942544/5224354917"
        const val DEFAULT_INTERSTITIAL_COOLDOWN_SEC = 180
        const val DEFAULT_UPDATE_TITLE = "Update Available"
        const val DEFAULT_UPDATE_MESSAGE =
            "A new version of DAK is available on Google Play with smoother multiplayer and gameplay improvements."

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
 * Reactive remote ads & AdMob config fetcher backed by GitHub `remote-ads.json`
 * with Firebase Remote Config fallback via `UpdateManager`.
 */
object RemoteAdsManager {

    const val REMOTE_ADS_URL =
        "https://raw.githubusercontent.com/Barshon13/Card-game/main/remote-ads.json"
    private const val CONNECT_TIMEOUT_MS = 5_000
    private const val READ_TIMEOUT_MS = 5_000
    private const val MAX_IMAGE_BYTES = 1_500_000

    private val _config = MutableStateFlow(RemoteAdConfig())
    val config: StateFlow<RemoteAdConfig> = _config.asStateFlow()

    suspend fun fetchSponsorAd(): RemoteAdConfig = withContext(Dispatchers.IO) {
        val fetchedResult = runCatching {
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
                    error("HTTP ${conn.responseCode}")
                }
                val body = conn.inputStream.bufferedReader().use { it.readText() }
                parseJson(body)
            } finally {
                conn.disconnect()
            }
        }

        val resolved = fetchedResult.getOrNull() ?: run {
            UpdateManager.fetchFirebaseRemoteConfigFallback(_config.value)
        }

        _config.value = resolved
        UpdateManager.syncFromRemoteAdConfig(resolved)
        resolved
    }

    internal fun updateConfigInternal(updated: RemoteAdConfig) {
        _config.value = updated
    }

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

    internal fun parseJson(raw: String): RemoteAdConfig {
        val obj = JSONObject(raw)
        val bannerId = obj.optString("bannerAdUnitId", RemoteAdConfig.DEFAULT_TEST_BANNER_ID)
            .trim()
            .ifBlank { RemoteAdConfig.DEFAULT_TEST_BANNER_ID }
        val interstitialId = obj.optString("interstitialAdUnitId", RemoteAdConfig.DEFAULT_TEST_INTERSTITIAL_ID)
            .trim()
            .ifBlank { RemoteAdConfig.DEFAULT_TEST_INTERSTITIAL_ID }
        val rewardedId = obj.optString("rewardedAdUnitId", RemoteAdConfig.DEFAULT_TEST_REWARDED_ID)
            .trim()
            .ifBlank { RemoteAdConfig.DEFAULT_TEST_REWARDED_ID }

        val bannerEnabled = if (obj.has("bannerEnabled")) {
            obj.optBoolean("bannerEnabled", true)
        } else {
            obj.optBoolean("showBannerOnHome", true)
        }
        val showBannerOnHome = if (obj.has("showBannerOnHome")) {
            obj.optBoolean("showBannerOnHome", bannerEnabled)
        } else {
            bannerEnabled
        }
        val cooldownSec = readLong(
            obj,
            "interstitialCooldownSec",
            RemoteAdConfig.DEFAULT_INTERSTITIAL_COOLDOWN_SEC.toLong(),
        ).coerceIn(15L, 600L).toInt()
        val rewardedThemeEnabled = obj.optBoolean("rewardedThemeEnabled", true)

        val minReq = readVersionCode(obj, "minRequiredVersionCode", BuildConfig.VERSION_CODE)
            .coerceAtLeast(1)
        val latest = readVersionCode(obj, "latestVersionCode", BuildConfig.VERSION_CODE)
            .coerceAtLeast(minReq)
        val updateTitle = obj.optString("updateTitle", RemoteAdConfig.DEFAULT_UPDATE_TITLE)
            .trim()
            .ifBlank { RemoteAdConfig.DEFAULT_UPDATE_TITLE }
            .take(80)
        val updateMessage = obj.optString("updateMessage", RemoteAdConfig.DEFAULT_UPDATE_MESSAGE)
            .trim()
            .ifBlank { RemoteAdConfig.DEFAULT_UPDATE_MESSAGE }
            .take(240)

        return RemoteAdConfig(
            enabled = obj.optBoolean("enabled", true),
            admobEnabled = obj.optBoolean("admobEnabled", true),
            bannerEnabled = bannerEnabled,
            showBannerOnHome = showBannerOnHome,
            showInterstitialAfterMatch = obj.optBoolean("showInterstitialAfterMatch", true),
            interstitialCooldownSec = cooldownSec,
            rewardedThemeEnabled = rewardedThemeEnabled,
            bannerAdUnitId = bannerId,
            interstitialAdUnitId = interstitialId,
            rewardedAdUnitId = rewardedId,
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

    private fun readVersionCode(obj: JSONObject, key: String, fallback: Int): Int {
        return readLong(obj, key, fallback.toLong())
            .takeIf { it in 1..Int.MAX_VALUE.toLong() }
            ?.toInt()
            ?: fallback
    }

    private fun readLong(obj: JSONObject, key: String, fallback: Long): Long {
        val raw = obj.opt(key)
        return when (raw) {
            is Number -> raw.toString().toLongOrNull()
            is String -> raw.trim().toLongOrNull()
            else -> null
        } ?: fallback
    }
}
