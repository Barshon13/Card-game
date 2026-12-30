package com.barshon.dak.admin

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * GitHub mirror of the admin config.
 *
 * Every Save writes Firebase RTDB /adminConfig AND updates
 * remote-ads.json in Barshon13/Card-game (main) through the GitHub
 * Contents API, so the GitHub fallback Dak reads when Firebase is
 * unreachable always matches what Barshon saved in Admin.
 *
 * The GitHub token is entered by Barshon in Admin settings, kept only
 * on his phone, encrypted with an AndroidKeyStore AES-GCM key that
 * never leaves the device. It is never hardcoded, never sent anywhere
 * except api.github.com, and never written to Firebase or the repo.
 * A fine-grained token with Contents read/write on this one repo is
 * enough.
 */
object GithubTokenStore {
    private const val PREFS = "dak_admin_github"
    private const val KEY_IV = "token_iv"
    private const val KEY_CIPHER = "token_cipher"
    private const val KEY_ALIAS = "dak_admin_github_token"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"

    fun hasToken(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_CIPHER, null) != null

    fun saveToken(context: Context, token: String) {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, secretKey())
        val encrypted = cipher.doFinal(token.trim().toByteArray(Charsets.UTF_8))
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_IV, Base64.encodeToString(cipher.iv, Base64.NO_WRAP))
            .putString(KEY_CIPHER, Base64.encodeToString(encrypted, Base64.NO_WRAP))
            .apply()
    }

    fun loadToken(context: Context): String? = runCatching {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val iv = prefs.getString(KEY_IV, null) ?: return null
        val encrypted = prefs.getString(KEY_CIPHER, null) ?: return null
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(
            Cipher.DECRYPT_MODE,
            secretKey(),
            GCMParameterSpec(128, Base64.decode(iv, Base64.NO_WRAP)),
        )
        String(cipher.doFinal(Base64.decode(encrypted, Base64.NO_WRAP)), Charsets.UTF_8)
    }.getOrNull()

    fun clearToken(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .remove(KEY_IV)
            .remove(KEY_CIPHER)
            .apply()
    }

    private fun secretKey(): SecretKey {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (keyStore.getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry)?.let {
            return it.secretKey
        }
        val generator = KeyGenerator.getInstance(
            KeyProperties.KEY_ALGORITHM_AES,
            "AndroidKeyStore",
        )
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return generator.generateKey()
    }
}

data class GithubSyncResult(val success: Boolean, val message: String)

/** remote-ads.json body for this config, in the repo file's field order. */
fun AdminConfig.toRemoteAdsJson(): String {
    fun q(value: String): String = JSONObject.quote(value.trim())
    return buildString {
        appendLine("{")
        appendLine("  \"enabled\": $enabled,")
        appendLine("  \"admobEnabled\": $admobEnabled,")
        appendLine("  \"bannerEnabled\": $bannerEnabled,")
        appendLine("  \"showBannerOnHome\": $showBannerOnHome,")
        appendLine("  \"showInterstitialAfterMatch\": $showInterstitialAfterMatch,")
        appendLine("  \"interstitialCooldownSec\": $interstitialCooldownSec,")
        appendLine("  \"rewardedThemeEnabled\": $rewardedThemeEnabled,")
        appendLine("  \"rewardedCooldownSec\": $rewardedCooldownSec,")
        appendLine("  \"rewardedDailyCap\": $rewardedDailyCap,")
        appendLine("  \"unityEnabled\": $unityEnabled,")
        appendLine("  \"vungleEnabled\": $vungleEnabled,")
        appendLine("  \"unityGameId\": ${q(unityGameId)},")
        appendLine("  \"vungleAppId\": ${q(vungleAppId)},")
        appendLine("  \"unityBannerPlacement\": ${q(unityBannerPlacement)},")
        appendLine("  \"unityInterstitialPlacement\": ${q(unityInterstitialPlacement)},")
        appendLine("  \"unityRewardedPlacement\": ${q(unityRewardedPlacement)},")
        appendLine("  \"fullscreenVungleFirst\": $fullscreenVungleFirst,")
        appendLine("  \"vungleBannerPlacement\": ${q(vungleBannerPlacement)},")
        appendLine("  \"vungleInterstitialPlacement\": ${q(vungleInterstitialPlacement)},")
        appendLine("  \"vungleRewardedPlacement\": ${q(vungleRewardedPlacement)},")
        appendLine("  \"playLiveVersionCode\": $playLiveVersionCode,")
        appendLine("  \"minRequiredVersionCode\": $minRequiredVersionCode,")
        appendLine("  \"latestVersionCode\": $latestVersionCode,")
        appendLine("  \"updateTitle\": ${q(updateTitle.take(80))},")
        appendLine("  \"updateMessage\": ${q(updateMessage.take(240))},")
        appendLine("  \"title\": ${q(title)},")
        appendLine("  \"subtitle\": ${q(subtitle)},")
        appendLine("  \"imageUrl\": ${q(imageUrl)},")
        appendLine("  \"clickUrl\": ${q(clickUrl)},")
        appendLine("  \"showOnHome\": $showOnHome,")
        appendLine("  \"showAfterMatch\": $showAfterMatch,")
        appendLine("  \"announcement\": {")
        appendLine("    \"enabled\": $announcementEnabled,")
        appendLine("    \"text\": ${q(announcementText.take(300))},")
        appendLine("    \"startAt\": $announcementStartAt,")
        appendLine("    \"endAt\": $announcementEndAt")
        appendLine("  },")
        appendLine("  \"maintenance\": {")
        appendLine("    \"enabled\": $maintenanceEnabled,")
        appendLine("    \"message\": ${q(maintenanceMessage.take(300))}")
        appendLine("  }")
        appendLine("}")
    }
}

private const val GITHUB_CONTENTS_URL =
    "https://api.github.com/repos/Barshon13/Card-game/contents/remote-ads.json"

/**
 * Hard cap on a GitHub API response body. The Contents GET for the
 * ~1 KB remote-ads.json (base64 content + metadata) is a few KB;
 * anything near this cap is not the expected response and must not
 * be read whole into memory.
 */
private const val MAX_GITHUB_RESPONSE_BYTES = 256 * 1024

/**
 * Update remote-ads.json on main via the Contents API.
 * GET first for the current blob sha (required for updates), then PUT.
 */
suspend fun syncRemoteAdsToGithub(token: String, config: AdminConfig): GithubSyncResult =
    withContext(Dispatchers.IO) {
        runCatching {
            val (getCode, getBody) = githubRequest(token, "GET", "$GITHUB_CONTENTS_URL?ref=main", null)
            val sha: String? = when (getCode) {
                200 -> JSONObject(getBody).optString("sha").ifBlank { null }
                404 -> null // file missing: PUT creates it
                else -> return@withContext GithubSyncResult(
                    false,
                    githubErrorMessage(getCode),
                )
            }

            val payload = JSONObject().apply {
                put("message", "chore: sync remote-ads.json from Dak Admin")
                put(
                    "content",
                    Base64.encodeToString(
                        config.toRemoteAdsJson().toByteArray(Charsets.UTF_8),
                        Base64.NO_WRAP,
                    ),
                )
                put("branch", "main")
                if (sha != null) put("sha", sha)
            }
            val (putCode, _) = githubRequest(token, "PUT", GITHUB_CONTENTS_URL, payload.toString())
            if (putCode == 200 || putCode == 201) {
                GithubSyncResult(true, "✓ GitHub: remote-ads.json আপডেট হয়েছে")
            } else {
                GithubSyncResult(false, githubErrorMessage(putCode))
            }
        }.getOrElse { e ->
            // Raw exception text (hostnames, socket wording) stays out
            // of the Admin status line; HTTP failures keep their code
            // via githubErrorMessage above.
            GithubSyncResult(
                false,
                if (e is java.io.IOException) {
                    "GitHub: internet সংযোগ দেখে আবার Save করো"
                } else {
                    "GitHub: sync হয়নি — আবার Save করো"
                },
            )
        }
    }

private fun githubErrorMessage(code: Int): String = when (code) {
    401 -> "GitHub: token ভুল বা মেয়াদ শেষ (401)"
    403 -> "GitHub: token-এ এই repo-র Contents write অনুমতি নেই (403)"
    404 -> "GitHub: repo/file পাওয়া যায়নি — token-এর repo access দেখো (404)"
    409 -> "GitHub: file বদলে গেছে, আবার Save করো (409)"
    422 -> "GitHub: অনুরোধ গ্রহণ হয়নি (422)"
    else -> "GitHub: sync হয়নি — আবার Save করো (HTTP $code)"
}

private fun githubRequest(
    token: String,
    method: String,
    url: String,
    body: String?,
): Pair<Int, String> {
    val connection = (URL(url).openConnection() as HttpURLConnection).apply {
        requestMethod = method
        connectTimeout = 15_000
        readTimeout = 15_000
        setRequestProperty("Authorization", "Bearer $token")
        setRequestProperty("Accept", "application/vnd.github+json")
        setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
        if (body != null) {
            doOutput = true
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
        }
    }
    try {
        if (body != null) {
            connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
        }
        val code = connection.responseCode
        if (connection.contentLength > MAX_GITHUB_RESPONSE_BYTES) {
            error("GitHub response too large")
        }
        val stream = if (code in 200..299) connection.inputStream else connection.errorStream
        // Bounded read: contentLength can lie or be absent (chunked),
        // so enforce the cap while streaming, not just up front.
        val text = stream?.use { input ->
            val out = ByteArrayOutputStream()
            val buf = ByteArray(8192)
            var total = 0
            while (true) {
                val read = input.read(buf)
                if (read <= 0) break
                total += read
                if (total > MAX_GITHUB_RESPONSE_BYTES) {
                    error("GitHub response too large")
                }
                out.write(buf, 0, read)
            }
            out.toString(Charsets.UTF_8.name())
        } ?: ""
        return code to text
    } finally {
        connection.disconnect()
    }
}
