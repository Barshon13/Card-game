package com.barshon.dak.network

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.SystemClock
import androidx.compose.runtime.Immutable
import com.barshon.dak.BuildConfig
import com.barshon.dak.data.AvatarLimits
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import kotlin.coroutines.resume
import java.net.HttpURLConnection
import java.net.URL

/**
 * Remote ads / update configuration.
 *
 * FAIL-CLOSED (P0-5): every ads flag defaults to `false` and every ad unit ID
 * defaults to blank. Ads can only turn on when a fetched (or last-known-good
 * cached) config explicitly sets the flags AND supplies unit IDs. A missing
 * JSON field, a malformed payload, or a failed fetch must never enable ads —
 * in particular the compiled defaults must never fall back to Google test
 * unit IDs.
 */
@Immutable
data class RemoteAdConfig(
    val enabled: Boolean = false,
    val admobEnabled: Boolean = false,
    val bannerEnabled: Boolean = false,
    val showBannerOnHome: Boolean = false,
    val showInterstitialAfterMatch: Boolean = false,
    val interstitialCooldownSec: Int = DEFAULT_INTERSTITIAL_COOLDOWN_SEC,
    val rewardedThemeEnabled: Boolean = false,
    val rewardedCooldownSec: Int = DEFAULT_REWARDED_COOLDOWN_SEC,
    val rewardedDailyCap: Int = DEFAULT_REWARDED_DAILY_CAP,
    /** v57 network switches. Default: Vungle only, Unity off. Missing
     * fields in an old Admin/RTDB save keep that default. */
    val unityEnabled: Boolean = false,
    val vungleEnabled: Boolean = true,
    /** Remote app/game IDs for the already-integrated SDKs; blank = compiled ID.
     * A brand-new network still needs its SDK in a new build. */
    val unityGameId: String = "",
    val vungleAppId: String = "",
    /** Unity placement overrides (v49); blank = compiled dashboard ID. */
    val unityBannerPlacement: String = "",
    val unityInterstitialPlacement: String = "",
    val unityRewardedPlacement: String = "",
    /**
     * v50: fullscreen (interstitial + rewarded) waterfall order.
     * Unity rewarded ran up to ~180s on Barshon's phone, so Vungle
     * (shorter ads) loads first and Unity is the fallback. Banner is
     * unaffected (Unity first, SponsorAdBanner). Remote/Admin can
     * flip this back to Unity-first without a new build; missing
     * field (old Admin save) keeps the Vungle-first default.
     */
    val fullscreenVungleFirst: Boolean = true,
    /** Vungle placement overrides (v51); blank = compiled dashboard ID. */
    val vungleBannerPlacement: String = "",
    val vungleInterstitialPlacement: String = "",
    val vungleRewardedPlacement: String = "",
    /** Play-live version Admin recorded; Dak only carries it for Admin safety checks. */
    val playLiveVersionCode: Int = 0,
    /** Announcement schedule (epoch ms); 0 = no bound. */
    val announcementStartAt: Long = 0L,
    val announcementEndAt: Long = 0L,
    val minRequiredVersionCode: Int = BuildConfig.VERSION_CODE,
    val latestVersionCode: Int = BuildConfig.VERSION_CODE,
    val updateTitle: String = DEFAULT_UPDATE_TITLE,
    val updateMessage: String = DEFAULT_UPDATE_MESSAGE,
    val title: String = "",
    val subtitle: String = "",
    val imageUrl: String = "",
    val clickUrl: String = "",
    val showOnHome: Boolean = false,
    val showAfterMatch: Boolean = false,
    /** Admin announcement (RTDB /adminConfig): dismissible dialog on Home. */
    val announcementEnabled: Boolean = false,
    val announcementText: String = "",
    /** Admin maintenance mode: blocks ONLINE create/join; offline/Bluetooth stay playable. */
    val maintenanceEnabled: Boolean = false,
    val maintenanceMessage: String = "",
) {
    val isDisplayable: Boolean
        get() = enabled && !admobEnabled && (title.isNotBlank() || subtitle.isNotBlank() || imageUrl.isNotBlank())

    /**
     * Master switch: `enabled=false` turns EVERY ad path off (init,
     * banner, interstitial, rewarded), whatever the per-placement flags
     * say. All callers must gate on these derived properties, never on
     * the raw flags. Since v48 ads run direct on Unity + Liftoff/Vungle
     * (AdMob rejected); the legacy `admobEnabled` field name is kept
     * for Admin/RTDB/Remote-Config compatibility and is now the
     * direct-networks master switch. Placements are compiled into
     * AdManager, so the legacy AdMob unit-ID fields no longer gate
     * anything (blanking them in remote-ads.json turns ads OFF on old
     * AdMob builds while v48+ keeps serving direct).
     */
    val isDirectAdsEnabled: Boolean
        get() = enabled && admobEnabled

    val isBannerEnabled: Boolean
        get() = isDirectAdsEnabled && bannerEnabled

    val isInterstitialEnabled: Boolean
        get() = isDirectAdsEnabled && showInterstitialAfterMatch

    val isRewardedEnabled: Boolean
        get() = isDirectAdsEnabled && rewardedThemeEnabled

    /** True when at least one placement could actually load an ad. */
    val isUnityEnabled: Boolean get() = isDirectAdsEnabled && unityEnabled
    val isVungleEnabled: Boolean get() = isDirectAdsEnabled && vungleEnabled

    /** True when at least one placement could actually load an ad. */
    val anyPlacementEnabled: Boolean
        get() = (isUnityEnabled || isVungleEnabled) &&
            (isBannerEnabled || isInterstitialEnabled || isRewardedEnabled)

    val hasValidClickUrl: Boolean
        get() = isSafeHttpsUrl(clickUrl)

    val currentVersionCode: Int
        get() = BuildConfig.VERSION_CODE

    val isForceUpdateRequired: Boolean
        get() = BuildConfig.VERSION_CODE < minRequiredVersionCode

    val isSoftUpdateAvailable: Boolean
        get() = !isForceUpdateRequired && BuildConfig.VERSION_CODE < latestVersionCode

    /** Serializes back to the `remote-ads.json` shape for last-known-good caching. */
    fun toJsonString(): String = JSONObject()
        .put("enabled", enabled)
        .put("admobEnabled", admobEnabled)
        .put("bannerEnabled", bannerEnabled)
        .put("showBannerOnHome", showBannerOnHome)
        .put("showInterstitialAfterMatch", showInterstitialAfterMatch)
        .put("interstitialCooldownSec", interstitialCooldownSec)
        .put("rewardedThemeEnabled", rewardedThemeEnabled)
        .put("rewardedCooldownSec", rewardedCooldownSec)
        .put("rewardedDailyCap", rewardedDailyCap)
        .put("unityEnabled", unityEnabled)
        .put("vungleEnabled", vungleEnabled)
        .put("unityGameId", unityGameId)
        .put("vungleAppId", vungleAppId)
        .put("unityBannerPlacement", unityBannerPlacement)
        .put("unityInterstitialPlacement", unityInterstitialPlacement)
        .put("unityRewardedPlacement", unityRewardedPlacement)
        .put("fullscreenVungleFirst", fullscreenVungleFirst)
        .put("vungleBannerPlacement", vungleBannerPlacement)
        .put("vungleInterstitialPlacement", vungleInterstitialPlacement)
        .put("vungleRewardedPlacement", vungleRewardedPlacement)
        .put("playLiveVersionCode", playLiveVersionCode)
        .put("minRequiredVersionCode", minRequiredVersionCode)
        .put("latestVersionCode", latestVersionCode)
        .put("updateTitle", updateTitle)
        .put("updateMessage", updateMessage)
        .put("title", title)
        .put("subtitle", subtitle)
        .put("imageUrl", imageUrl)
        .put("clickUrl", clickUrl)
        .put("showOnHome", showOnHome)
        .put("showAfterMatch", showAfterMatch)
        .put(
            "announcement",
            JSONObject().put("enabled", announcementEnabled).put("text", announcementText)
                .put("startAt", announcementStartAt).put("endAt", announcementEndAt),
        )
        .put(
            "maintenance",
            JSONObject().put("enabled", maintenanceEnabled).put("message", maintenanceMessage),
        )
        .toString()

    companion object {
        const val DEFAULT_INTERSTITIAL_COOLDOWN_SEC = 180

        /** Minimum gap between two shown rewarded ads (15 min, IVT safety). */
        const val DEFAULT_REWARDED_COOLDOWN_SEC = 900

        /** Max rewarded ads shown per calendar day (IVT safety). */
        const val DEFAULT_REWARDED_DAILY_CAP = 8

        /**
         * Sane floor for a remote `rewardedCooldownSec`. The settled
         * default stays [DEFAULT_REWARDED_COOLDOWN_SEC] (900s); a remote
         * value may lower it for testing but never to 0, which would
         * remove the IVT minimum gap entirely.
         */
        const val MIN_REWARDED_COOLDOWN_SEC = 60

        /** Sane ceiling for a remote `rewardedDailyCap` (settled default 8). */
        const val MAX_REWARDED_DAILY_CAP = 20

        /**
         * Clamps a remote `rewardedCooldownSec` into
         * [MIN_REWARDED_COOLDOWN_SEC]..one day. Missing/invalid falls
         * back to the default via the caller's fallback.
         */
        fun sanitizeRewardedCooldownSec(raw: Long): Int =
            raw.coerceIn(MIN_REWARDED_COOLDOWN_SEC.toLong(), 86_400L).toInt()

        /**
         * Clamps a remote `rewardedDailyCap`. Fail-safe: a non-positive
         * value means the default cap, never "unlimited", and no remote
         * value may raise it past [MAX_REWARDED_DAILY_CAP].
         */
        fun sanitizeRewardedDailyCap(raw: Long): Int =
            if (raw <= 0L) DEFAULT_REWARDED_DAILY_CAP
            else raw.coerceAtMost(MAX_REWARDED_DAILY_CAP.toLong()).toInt()


        /** Unity placement ID: letters/digits/underscore/dash, else blank. */
        fun sanitizePlacementId(raw: String?): String {
            val trimmed = raw?.trim().orEmpty()
            return if (trimmed.length in 1..64 &&
                trimmed.all { it.isLetterOrDigit() || it == '_' || it == '-' }
            ) trimmed else ""
        }

        const val DEFAULT_UPDATE_TITLE = "Update Available"
        const val DEFAULT_UPDATE_MESSAGE =
            "A new version of DAK is available on Google Play with smoother multiplayer and gameplay improvements."

        /**
         * Sanity bound for remote version codes. A value more than this many
         * releases ahead of the installed build (or of the latest known
         * release) is treated as a typo/absurd and ignored, so one bad edit
         * of the unsigned remote JSON cannot brick every install with a
         * permanent force-update prompt (e.g. 210 instead of 21).
         */
        const val MAX_VERSION_CODE_AHEAD = 50

        /**
         * Sanitizes `(minRequiredVersionCode, latestVersionCode)` from an
         * untrusted remote payload against the installed [currentVersionCode].
         *
         * Rules:
         * - `latest` is accepted only if it is in `1..current + 50`;
         *   otherwise it is ignored and treated as `current` (no soft prompt).
         * - `minRequired` is accepted only if it is in
         *   `1..min(latest + 50, current + 50)`; otherwise it is ignored and
         *   treated as `min(latest, current)` (no force update for this
         *   install — failing open on updates is safer than bricking).
         * - `latest` is then raised to at least `minRequired`.
         */
        fun sanitizeVersionCodes(
            minRequiredRaw: Int,
            latestRaw: Int,
            currentVersionCode: Int,
        ): Pair<Int, Int> {
            val current = currentVersionCode.coerceAtLeast(1)
            val latest = if (latestRaw in 1..(current + MAX_VERSION_CODE_AHEAD)) {
                latestRaw
            } else {
                current
            }
            val minCeiling = minOf(latest + MAX_VERSION_CODE_AHEAD, current + MAX_VERSION_CODE_AHEAD)
            val minRequired = if (minRequiredRaw in 1..minCeiling) {
                minRequiredRaw
            } else {
                minOf(latest, current)
            }
            return minRequired to maxOf(latest, minRequired)
        }

        /**
         * How long a persisted last-known-good config stays authoritative
         * without a successful GitHub refetch. Past this, the cache is
         * dropped for the all-off defaults: a stale ads-on cache cannot
         * outlive an ads-off decision, and a stale `minRequiredVersionCode`
         * cannot force-block (offline bot play included) indefinitely.
         * A successful fetch always replaces the cache, so the legit
         * re-enable path (edit `remote-ads.json`, next fetch) is unaffected.
         */
        const val CACHE_TTL_MS = 3L * 24 * 60 * 60 * 1000

        /** Clock skew tolerated before a cache timestamp counts as manipulated. */
        const val CACHE_CLOCK_SKEW_MS = 5 * 60 * 1000L

        /**
         * True when a cache written at [fetchedAtMs] may still be applied at
         * [nowMs]. Missing/legacy timestamps (0) and future timestamps
         * (clock wound forward at write time, then back) are expired.
         */
        fun isCacheFresh(fetchedAtMs: Long, nowMs: Long, ttlMs: Long = CACHE_TTL_MS): Boolean {
            if (fetchedAtMs <= 0L) return false
            if (fetchedAtMs > nowMs + CACHE_CLOCK_SKEW_MS) return false
            return nowMs - fetchedAtMs < ttlMs
        }

        /** [cached] while fresh, otherwise the fail-closed defaults. */
        fun effectiveCachedConfig(cached: RemoteAdConfig, fetchedAtMs: Long, nowMs: Long): RemoteAdConfig =
            if (isCacheFresh(fetchedAtMs, nowMs)) cached else RemoteAdConfig()

        /**
         * Merges a Firebase Remote Config [candidate] over the GitHub-derived
         * [base] (last-known-good cache or all-off defaults) when the GitHub
         * fetch fails. GitHub `remote-ads.json` is authoritative for ads:
         * Remote Config can only turn an ads flag further OFF, never turn
         * ads on over the GitHub kill-switch, and ad unit IDs / sponsor
         * fields always come from [base]. Only update-version fields may
         * come from [candidate] (already sanity-clamped by the caller).
         * The merged result must never be persisted as last-known-good.
         */
        fun mergeRemoteConfigFallback(base: RemoteAdConfig, candidate: RemoteAdConfig): RemoteAdConfig =
            base.copy(
                enabled = base.enabled && candidate.enabled,
                admobEnabled = base.admobEnabled && candidate.admobEnabled,
                bannerEnabled = base.bannerEnabled && candidate.bannerEnabled,
                showBannerOnHome = base.showBannerOnHome && candidate.showBannerOnHome,
                showInterstitialAfterMatch =
                    base.showInterstitialAfterMatch && candidate.showInterstitialAfterMatch,
                rewardedThemeEnabled = base.rewardedThemeEnabled && candidate.rewardedThemeEnabled,
                minRequiredVersionCode = candidate.minRequiredVersionCode,
                latestVersionCode = candidate.latestVersionCode,
                updateTitle = candidate.updateTitle,
                updateMessage = candidate.updateMessage,
            )

        /**
         * Sponsor image/click URLs: https-only, public destination only.
         * There is deliberately NO host allowlist (a sponsor may live on
         * any public host), so the checks below are what stop a hostile
         * or compromised remote config from pointing the image fetch /
         * click at the device or LAN: cleartext, userinfo (phishing
         * lookalike + credential leak), any explicit port other than
         * 443, single-label / internal-suffix hostnames, and IP literals
         * that are not global unicast (loopback, private, link-local,
         * CGNAT, multicast, reserved, documentation, IPv4-mapped /
         * tunnelling IPv6, and inet_aton spellings such as `127.1`,
         * `0177.0.0.1`, `0x7f000001` that resolvers still honour).
         * Pure JVM parsing so the rule is unit-testable. Residual: a
         * public hostname that resolves (or rebinds) to a private
         * address is not detectable here without DNS + pinning.
         */
        fun isSafeHttpsUrl(raw: String?): Boolean {
            val trimmed = raw?.trim().orEmpty()
            if (trimmed.isEmpty() || trimmed.length > 2048) return false
            if (trimmed.any { it <= ' ' || it == '\\' || it.code == 127 }) return false
            val uri = runCatching { java.net.URI(trimmed) }.getOrNull() ?: return false
            if (uri.scheme?.lowercase() != "https") return false
            if (uri.userInfo != null || uri.rawAuthority?.contains('@') == true) return false
            if (uri.port != -1 && uri.port != 443) return false
            val host = uri.host?.lowercase()?.removeSurrounding("[", "]").orEmpty()
            if (host.isBlank() || '%' in host) return false
            return if (':' in host) isPublicIpv6Literal(host) else isPublicHostnameOrIpv4(host)
        }

        private fun isPublicHostnameOrIpv4(host: String): Boolean {
            val name = host.removeSuffix(".")
            if (name.isBlank()) return false
            val labels = name.split('.')
            if (labels.any { it.isEmpty() }) return false
            fun isNumericLabel(label: String): Boolean =
                label.all { it.isDigit() } ||
                    (label.length > 2 && label.startsWith("0x") &&
                        label.drop(2).all { it.isDigit() || it in 'a'..'f' })
            if (labels.all(::isNumericLabel)) {
                // IP-literal spelling: only canonical dotted-quad decimal
                // (no leading zeros = no octal ambiguity) may pass, and
                // only if it is global unicast. `127.1`, `2130706433`,
                // `0x7f.0.0.1` etc. are rejected outright.
                if (labels.size != 4) return false
                val octets = labels.map { label ->
                    if (label.length > 1 && label.startsWith("0")) return false
                    label.toIntOrNull()?.takeIf { it in 0..255 } ?: return false
                }
                return isPublicIpv4(octets)
            }
            // WHATWG "ends in a number" hosts are IP-parse attempts, not names.
            if (isNumericLabel(labels.last())) return false
            // Single-label names (localhost, intranet, router) never pass.
            if (labels.size < 2) return false
            val internalSuffixes = setOf(
                "localhost", "local", "internal", "intranet", "home",
                "lan", "corp", "onion", "invalid", "test", "example",
            )
            return labels.last() !in internalSuffixes
        }

        private fun isPublicIpv4(o: List<Int>): Boolean {
            val (a, b) = o[0] to o[1]
            return when {
                a == 0 || a == 10 || a == 127 -> false // software / private / loopback
                a == 100 && b in 64..127 -> false // CGNAT 100.64.0.0/10
                a == 169 && b == 254 -> false // link-local
                a == 172 && b in 16..31 -> false // private
                a == 192 && b == 0 -> false // 192.0.0.0/24 + TEST-NET-1 192.0.2.0/24
                a == 192 && b == 88 && o[2] == 99 -> false // deprecated 6to4 relay
                a == 192 && b == 168 -> false // private
                a == 198 && b in 18..19 -> false // benchmarking 198.18.0.0/15
                a == 198 && b == 51 && o[2] == 100 -> false // TEST-NET-2
                a == 203 && b == 0 && o[2] == 113 -> false // TEST-NET-3
                a >= 224 -> false // multicast + reserved + broadcast
                else -> true
            }
        }

        private fun isPublicIpv6Literal(host: String): Boolean {
            val halves = host.split("::")
            if (halves.size > 2) return false
            fun parseSide(side: String): List<Int>? {
                if (side.isEmpty()) return emptyList()
                val parts = side.split(':')
                val groups = mutableListOf<Int>()
                for ((index, part) in parts.withIndex()) {
                    if ('.' in part) {
                        // Embedded IPv4 tail counts as two groups; it is
                        // only ever accepted inside a global prefix below
                        // (IPv4-mapped/compatible forms fail the /3 check).
                        if (index != parts.lastIndex) return null
                        val octets = part.split('.').map {
                            it.toIntOrNull()?.takeIf { v -> v in 0..255 } ?: return null
                        }
                        if (octets.size != 4) return null
                        groups += (octets[0] shl 8) or octets[1]
                        groups += (octets[2] shl 8) or octets[3]
                    } else {
                        if (part.isEmpty() || part.length > 4) return null
                        groups += part.toIntOrNull(16) ?: return null
                    }
                }
                return groups
            }
            val head = parseSide(halves[0]) ?: return false
            val groups = if (halves.size == 2) {
                val tail = parseSide(halves[1]) ?: return false
                if (head.size + tail.size >= 8) return false
                head + List(8 - head.size - tail.size) { 0 } + tail
            } else {
                if (head.size != 8) return false
                head
            }
            // Global unicast 2000::/3 only: excludes loopback,
            // unspecified, ULA, link-local, multicast, IPv4-mapped.
            if (groups[0] !in 0x2000..0x3fff) return false
            return when {
                groups[0] == 0x2001 && groups[1] == 0x0000 -> false // Teredo
                groups[0] == 0x2001 && groups[1] == 0x0002 && groups[2] == 0 -> false // benchmarking
                groups[0] == 0x2001 && groups[1] == 0x0db8 -> false // documentation
                groups[0] == 0x2001 && (groups[1] shr 4) == 0x002 -> false // ORCHIDv2 /28
                groups[0] == 0x2002 -> false // 6to4 (embeds an IPv4)
                groups[0] == 0x3fff && (groups[1] shr 12) == 0 -> false // documentation /20
                else -> true
            }
        }
    }
}


/**
 * Reactive remote ads & AdMob config fetcher backed by GitHub `remote-ads.json`
 * with Firebase Remote Config fallback via `UpdateManager`.
 *
 * Fail-closed contract (P0-5):
 * - Until [configLoaded] is true (a last-known-good cached config was read,
 *   or a fetch attempt resolved), no MobileAds init, preload, or banner may
 *   run — callers must gate on [configLoaded] in addition to the flags.
 * - The last successfully fetched config is persisted and re-applied on the
 *   next cold start via [initialize], so an explicit "ads off" (or "ads on")
 *   survives offline launches. With no cache, the compiled defaults are
 *   all-off.
 * - A failed or malformed fetch keeps the cached/default config; it never
 *   synthesizes an all-on config.
 * - [fetchConfig] is single-flight: concurrent callers (ViewModel sponsor
 *   load, MainActivity update check) share one network fetch.
 */
object RemoteAdsManager {

    const val REMOTE_ADS_URL =
        "https://raw.githubusercontent.com/Barshon13/Card-game/main/remote-ads.json"

    /**
     * Primary config source since v37: Firebase RTDB `/adminConfig`,
     * written only by the Dak Admin app (rules: public read, admin-uid
     * write). GitHub `remote-ads.json` remains the fallback when the node
     * is absent/unreadable (e.g. rules not yet published), and the
     * fail-closed defaults remain the last resort. Ads are OFF by default
     * in both sources until Barshon turns them on in the admin app.
     */
    private const val ADMIN_CONFIG_PATH = "adminConfig"
    private const val DATABASE_URL =
        "https://dak-be904-default-rtdb.asia-southeast1.firebasedatabase.app/"
    private const val ADMIN_CONFIG_TIMEOUT_MS = 4_000L
    private const val CONNECT_TIMEOUT_MS = 5_000
    private const val READ_TIMEOUT_MS = 5_000

    /**
     * Per-stage fetch caps. Every stage (RTDB adminConfig, GitHub
     * remote-ads.json, Firebase Remote Config fallback) is bounded at
     * ~5s so a hung stage can never hold [fetchMutex] — and with it the
     * kill-switch / force-update config — for the whole process. The
     * overall cap is only a backstop above the sum of the stages.
     */
    private const val GITHUB_FETCH_TIMEOUT_MS = 5_000L
    private const val OVERALL_FETCH_TIMEOUT_MS = 20_000L

    /** Hard cap on a config body; the real JSON is ~1 KB. */
    const val MAX_CONFIG_BODY_BYTES = 64 * 1024
    private const val MAX_IMAGE_BYTES = 1_500_000
    private const val PREFS_NAME = "dak_remote_ads"
    private const val PREF_KEY_LAST_KNOWN_GOOD = "last_known_good_config_json"
    private const val PREF_KEY_LAST_KNOWN_GOOD_FETCHED_AT_MS = "last_known_good_fetched_at_ms"

    /** A successful fetch is reused for this long instead of re-fetching. */
    private const val FETCH_REUSE_WINDOW_MS = 5 * 60 * 1000L

    private val _config = MutableStateFlow(RemoteAdConfig())
    val config: StateFlow<RemoteAdConfig> = _config.asStateFlow()

    private val _configLoaded = MutableStateFlow(false)

    /**
     * True once a config source has resolved: last-known-good cache read at
     * startup, or a fetch attempt finished (success, or failure falling back
     * to cache/defaults). Ads additionally require the config flags
     * themselves to be explicitly true, so a failed first fetch with no
     * cache still leaves ads off.
     */
    val configLoaded: StateFlow<Boolean> = _configLoaded.asStateFlow()

    /**
     * Milliseconds since the last successful config fetch this process,
     * or null when none has succeeded yet (cache/defaults only). Used by
     * the show-time kill-switch recheck: a long-lived foreground session
     * must not keep serving ads on an arbitrarily old config.
     */
    fun configAgeMs(): Long? {
        val last = lastSuccessfulFetchElapsedMs
        if (last <= 0L) return null
        return (SystemClock.elapsedRealtime() - last).coerceAtLeast(0L)
    }

    /**
     * Show-time / periodic staleness recheck, bounded: no-op while the
     * last successful fetch is inside the reuse window, otherwise one
     * single-flight [fetchConfig] in the background (itself stage-capped,
     * see [GITHUB_FETCH_TIMEOUT_MS]). Never blocks the ad show that
     * triggered it — the current show uses the last known config and the
     * next show/banner refresh sees the kill-switch. The RTDB
     * adminConfig listener already applies admin changes instantly;
     * this covers the GitHub/Remote-Config fallback path.
     */
    fun refreshIfStaleAsync(context: Context) {
        val age = configAgeMs()
        if (age != null && age < FETCH_REUSE_WINDOW_MS) return
        val appContext = context.applicationContext
        refreshScope.launch {
            runCatching { fetchConfig(appContext) }
        }
    }

    private val fetchMutex = Mutex()

    /**
     * Version gate for every config apply (v51). [fetchMutex] alone did
     * not stop a stale writer overwriting a newer config: the startup
     * cache read ([initialize]), the RTDB live listener and
     * [updateConfigInternal] all applied outside it, and a slow fetch
     * could land after the listener had already applied a newer admin
     * config (and then persist the stale one as last-known-good).
     * Every apply now runs under [configGate] and bumps
     * [configGeneration]; a fetch captures the generation it started
     * from and may only apply/persist if it is still current, and the
     * cache may only apply onto generation 0 (nothing newer applied).
     */
    private val configGate = Any()
    private var configGeneration: Long = 0L

    private fun currentConfigGeneration(): Long =
        synchronized(configGate) { configGeneration }

    /** Fire-and-forget scope for show-time staleness rechecks. */
    private val refreshScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var lastSuccessfulFetchElapsedMs: Long = 0L

    @Volatile
    private var cacheLoadAttempted: Boolean = false

    /** Wall time the applied cache was fetched (0 = none / already refetched). */
    @Volatile
    private var appliedCacheFetchedAtMs: Long = 0L

    /**
     * Applies the persisted last-known-good config, if any. Call once early
     * in startup (before ads init). With no cache this is a no-op
     * and the all-off defaults stay in effect until the first fetch resolves.
     */
    fun initialize(context: Context) {
        // Atomic claim + stale-cache gate: if a fetch/listener already
        // applied a newer config (generation > 0), the persisted cache
        // must never overwrite it, however late this call arrives.
        synchronized(configGate) {
            if (cacheLoadAttempted || configGeneration > 0L) return
            cacheLoadAttempted = true
        }
        val prefs = runCatching {
            context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        }.getOrNull() ?: return
        val cachedJson = runCatching { prefs.getString(PREF_KEY_LAST_KNOWN_GOOD, null) }
            .getOrNull() ?: return
        val cached = runCatching { parseJson(cachedJson) }.getOrNull() ?: return
        val fetchedAtMs = runCatching {
            prefs.getLong(PREF_KEY_LAST_KNOWN_GOOD_FETCHED_AT_MS, 0L)
        }.getOrDefault(0L)
        // TTL: an expired cache (incl. legacy caches with no timestamp)
        // falls back to the all-off defaults instead of applying stale
        // ads-on / force-update state. The startup fetch then re-resolves.
        val effective = RemoteAdConfig.effectiveCachedConfig(
            cached,
            fetchedAtMs,
            System.currentTimeMillis(),
        )
        synchronized(configGate) {
            if (configGeneration > 0L) return
            appliedCacheFetchedAtMs = if (effective === cached) fetchedAtMs else 0L
            applyConfigLocked(effective)
        }
    }

    /** Caller must hold [configGate]. Bumps the generation. */
    private fun applyConfigLocked(resolved: RemoteAdConfig) {
        configGeneration++
        _config.value = resolved
        _configLoaded.value = true
        UpdateManager.syncFromRemoteAdConfig(resolved)
    }

    /** Unconditional newest apply (live listener / internal update). */
    private fun applyConfig(resolved: RemoteAdConfig) {
        synchronized(configGate) { applyConfigLocked(resolved) }
    }

    /**
     * Applies [resolved] only if no newer config landed since
     * [expectedGeneration] was captured; apply+persist are atomic
     * under the gate so a stale fetch can neither overwrite nor
     * persist over a newer listener config. Returns the config now
     * in effect (the newer one when this write was dropped).
     */
    private fun applyConfigIfCurrent(
        expectedGeneration: Long,
        resolved: RemoteAdConfig,
        persistContext: Context? = null,
    ): RemoteAdConfig = synchronized(configGate) {
        if (configGeneration != expectedGeneration) {
            _config.value
        } else {
            applyConfigLocked(resolved)
            if (persistContext != null) {
                persistLastKnownGood(persistContext, resolved)
            }
            resolved
        }
    }

    private fun persistLastKnownGood(context: Context?, resolved: RemoteAdConfig) {
        if (context == null) return
        runCatching {
            context.applicationContext
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(PREF_KEY_LAST_KNOWN_GOOD, resolved.toJsonString())
                .putLong(PREF_KEY_LAST_KNOWN_GOOD_FETCHED_AT_MS, System.currentTimeMillis())
                .apply()
        }
    }

    /**
     * Single-flight config fetch shared by the sponsor-ad load and the
     * update check (previously the same JSON was fetched twice and raced).
     *
     * On GitHub fetch failure/malformed JSON, falls back to Firebase Remote
     * Config seeded with the current (cached or all-off default) config; if
     * that also yields nothing explicit, the current config is kept as-is.
     */
    /**
     * [bypassReuseWindow] is for foreground resume: the 5-minute reuse
     * window is right for in-session callers, but a process returning
     * from the background must not sit on a kill-switch/force-update
     * config fetched minutes ago just because it is still "recent".
     * Callers gate the bypass on [configAgeMs] so rapid resume cycles
     * (dialogs, rotation) do not refetch every time.
     */
    suspend fun fetchConfig(
        context: Context? = null,
        bypassReuseWindow: Boolean = false,
    ): RemoteAdConfig {
        if (context != null) initialize(context)
        // Backstop: even if a stage misbehaves past its own cap, the
        // mutex is released and the current config is kept instead of
        // locking config (kill-switch/force-update) process-wide.
        return withTimeoutOrNull(OVERALL_FETCH_TIMEOUT_MS) {
            fetchConfigLocked(context, bypassReuseWindow)
        } ?: _config.value
    }

    private suspend fun fetchConfigLocked(
        context: Context?,
        bypassReuseWindow: Boolean = false,
    ): RemoteAdConfig {
        return fetchMutex.withLock {
            val startGeneration = currentConfigGeneration()
            val now = SystemClock.elapsedRealtime()
            if (!bypassReuseWindow &&
                _configLoaded.value &&
                lastSuccessfulFetchElapsedMs > 0L &&
                now - lastSuccessfulFetchElapsedMs < FETCH_REUSE_WINDOW_MS
            ) {
                return@withLock _config.value
            }
            withContext(Dispatchers.IO) {
                // 1) RTDB /adminConfig (admin app) is primary.
                val adminFetched = fetchAdminConfig(context)
                if (adminFetched != null) {
                    lastSuccessfulFetchElapsedMs = SystemClock.elapsedRealtime()
                    appliedCacheFetchedAtMs = 0L
                    // Dropped (returning the newer config) if the live
                    // listener applied while this fetch was in flight.
                    return@withContext applyConfigIfCurrent(
                        startGeneration, adminFetched, context,
                    )
                }
                // 2) GitHub remote-ads.json fallback, stage-capped so a
                // trickling/hung response cannot hold the fetch mutex.
                val fetched = withTimeoutOrNull(GITHUB_FETCH_TIMEOUT_MS) {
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
                            error("HTTP ${conn.responseCode}")
                        }
                        if (conn.contentLength > MAX_CONFIG_BODY_BYTES) {
                            error("config body too large")
                        }
                        val body = conn.inputStream.use { input ->
                            val out = java.io.ByteArrayOutputStream()
                            val buf = ByteArray(8192)
                            var total = 0
                            while (true) {
                                val read = input.read(buf)
                                if (read <= 0) break
                                total += read
                                if (total > MAX_CONFIG_BODY_BYTES) {
                                    error("config body too large")
                                }
                                out.write(buf, 0, read)
                            }
                            out.toString(Charsets.UTF_8.name())
                        }
                        // Throws on malformed JSON: treated as fetch failure,
                        // keeping the last-known-good / all-off config.
                        parseJson(body)
                    } finally {
                        conn.disconnect()
                    }
                    }.getOrNull()
                }

                if (fetched != null) {
                    lastSuccessfulFetchElapsedMs = SystemClock.elapsedRealtime()
                    appliedCacheFetchedAtMs = 0L
                    applyConfigIfCurrent(startGeneration, fetched, context)
                } else {
                    // GitHub unreachable: Remote Config may only turn ads
                    // further off and supply update-version fields (see
                    // mergeRemoteConfigFallback). The result is applied
                    // for this process only and NEVER persisted as
                    // last-known-good, so it cannot override the GitHub
                    // ads-off kill-switch on the next cold start.
                    // A cache that crossed its TTL while this process lived
                    // (and was never successfully refetched) also expires
                    // here instead of force-blocking / serving ads forever.
                    val base = if (lastSuccessfulFetchElapsedMs == 0L &&
                        appliedCacheFetchedAtMs > 0L &&
                        !RemoteAdConfig.isCacheFresh(
                            appliedCacheFetchedAtMs,
                            System.currentTimeMillis(),
                        )
                    ) {
                        appliedCacheFetchedAtMs = 0L
                        RemoteAdConfig()
                    } else {
                        _config.value
                    }
                    val fallback = runCatching {
                        UpdateManager.fetchFirebaseRemoteConfigFallback(base)
                    }.getOrDefault(base)
                    // Never persisted (see above) and never over a
                    // newer listener config that landed mid-fetch.
                    applyConfigIfCurrent(startGeneration, fallback)
                }
            }
        }
    }

    @Volatile
    private var adminConfigListenerRegistered: Boolean = false

    /**
     * Reads RTDB `/adminConfig` once (4s cap) and, on success, keeps a
     * live listener so admin changes (ads toggle, announcement,
     * maintenance, version) apply without an app restart. Returns null
     * when Firebase is unavailable, the node is absent/empty, or rules
     * deny the read (not yet published) — caller falls back to GitHub.
     * Blank ad unit IDs are filled from the last-known-good cache only;
     * with no cache they stay blank (fail-closed).
     */
    private suspend fun fetchAdminConfig(context: Context?): RemoteAdConfig? {
        if (context == null) return null
        val ref = runCatching {
            if (com.google.firebase.FirebaseApp.getApps(context).isEmpty()) {
                com.google.firebase.FirebaseApp.initializeApp(context)
            }
            com.google.firebase.database.FirebaseDatabase.getInstance(DATABASE_URL)
                .getReference(ADMIN_CONFIG_PATH)
        }.getOrNull() ?: return null

        val snapshot = withTimeoutOrNull(ADMIN_CONFIG_TIMEOUT_MS) {
            suspendCancellableCoroutine<com.google.firebase.database.DataSnapshot?> { cont ->
                ref.get()
                    .addOnSuccessListener { if (cont.isActive) cont.resume(it) }
                    .addOnFailureListener { if (cont.isActive) cont.resume(null) }
            }
        } ?: return null
        if (!snapshot.exists() || snapshot.childrenCount == 0L) return null
        val parsed = parseAdminSnapshot(snapshot) ?: return null

        if (!adminConfigListenerRegistered) {
            adminConfigListenerRegistered = true
            runCatching {
                ref.addValueEventListener(object :
                    com.google.firebase.database.ValueEventListener {
                    override fun onDataChange(snap: com.google.firebase.database.DataSnapshot) {
                        if (!snap.exists() || snap.childrenCount == 0L) return
                        val updated = parseAdminSnapshot(snap) ?: return
                        lastSuccessfulFetchElapsedMs = SystemClock.elapsedRealtime()
                        appliedCacheFetchedAtMs = 0L
                        // Newest writer: apply+persist atomically so an
                        // in-flight stale fetch cannot interleave.
                        synchronized(configGate) {
                            applyConfigLocked(updated)
                            persistLastKnownGood(context, updated)
                        }
                    }

                    override fun onCancelled(
                        error: com.google.firebase.database.DatabaseError,
                    ) {
                        // Rules revoked/denied: keep current config; the
                        // next fetchConfig falls back to GitHub.
                        adminConfigListenerRegistered = false
                    }
                })
            }.onFailure { adminConfigListenerRegistered = false }
        }
        return parsed
    }

    /** RTDB snapshot -> JSONObject -> same fail-closed [parseJson] path. */
    private fun parseAdminSnapshot(
        snapshot: com.google.firebase.database.DataSnapshot,
    ): RemoteAdConfig? = runCatching {
        fun toJson(value: Any?): Any? = when (value) {
            is Map<*, *> -> JSONObject().apply {
                value.forEach { (k, v) -> put(k.toString(), toJson(v)) }
            }
            is List<*> -> org.json.JSONArray().apply { value.forEach { put(toJson(it)) } }
            else -> value
        }
        val raw = snapshot.value as? Map<*, *> ?: return@runCatching null
        val parsed = parseJson((toJson(raw) as JSONObject).toString())
        val cached = _config.value
        parsed.copy(
            unityBannerPlacement = parsed.unityBannerPlacement.ifBlank { cached.unityBannerPlacement },
            unityInterstitialPlacement = parsed.unityInterstitialPlacement.ifBlank { cached.unityInterstitialPlacement },
            unityRewardedPlacement = parsed.unityRewardedPlacement.ifBlank { cached.unityRewardedPlacement },
        )
    }.getOrNull()

    /** Backwards-compatible name for the sponsor-ad load path. */
    suspend fun fetchSponsorAd(context: Context? = null): RemoteAdConfig = fetchConfig(context)

    internal fun updateConfigInternal(updated: RemoteAdConfig) {
        applyConfig(updated)
    }

    suspend fun fetchAdImageBitmap(imageUrl: String): Bitmap? = withContext(Dispatchers.IO) {
        if (!RemoteAdConfig.isSafeHttpsUrl(imageUrl)) return@withContext null
        runCatching {
            // Redirects are followed manually (max 3 hops) and every hop
            // is revalidated: automatic following would let a public
            // sponsor URL bounce the fetch to http or a private/LAN
            // address that isSafeHttpsUrl rejected as the first URL.
            var currentUrl = imageUrl.trim()
            var bytes: ByteArray? = null
            var hops = 0
            while (bytes == null) {
                val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = CONNECT_TIMEOUT_MS
                    readTimeout = READ_TIMEOUT_MS
                    instanceFollowRedirects = false
                }
                try {
                    when (conn.responseCode) {
                        in 200..299 -> {
                            if (conn.contentLength > MAX_IMAGE_BYTES) {
                                return@runCatching null
                            }
                            bytes = conn.inputStream.use { input ->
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
                        }
                        301, 302, 303, 307, 308 -> {
                            if (++hops > 3) return@runCatching null
                            val location = conn.getHeaderField("Location")
                                ?: return@runCatching null
                            val next = runCatching {
                                java.net.URI(currentUrl).resolve(location.trim()).toString()
                            }.getOrNull() ?: return@runCatching null
                            if (!RemoteAdConfig.isSafeHttpsUrl(next)) {
                                return@runCatching null
                            }
                            currentUrl = next
                        }
                        else -> return@runCatching null
                    }
                } finally {
                    conn.disconnect()
                }
            }
            val imageBytes = bytes ?: return@runCatching null
            // Bounds before pixels: a sponsor image is remote input.
            // Reject absurd dimensions (>4096px) outright and sample
            // accepted images to <=1024px so decode cannot OOM.
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(imageBytes, 0, imageBytes.size, bounds)
            if (bounds.outWidth !in 1..4096 || bounds.outHeight !in 1..4096) {
                return@runCatching null
            }
            val opts = BitmapFactory.Options().apply {
                inSampleSize = AvatarLimits.sampleSizeForMaxEdge(
                    bounds.outWidth,
                    bounds.outHeight,
                    1024,
                )
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            BitmapFactory.decodeByteArray(imageBytes, 0, imageBytes.size, opts)
        }.getOrNull()
    }

    /**
     * Click-time revalidation: the ONLY sponsor click path. Callers must
     * not open [clickUrl] themselves — a config cached/parsed earlier is
     * rechecked against the current rules at the moment of the tap.
     */
    fun openSponsorLink(context: Context, clickUrl: String) {
        if (!RemoteAdConfig.isSafeHttpsUrl(clickUrl)) return
        runCatching {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(clickUrl.trim())).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }
    }

    /**
     * Parses `remote-ads.json`. Fail-closed: every missing ads flag is
     * `false` and every missing/blank ad unit ID stays blank (no test-ID
     * fallback), so `{}` or a partial payload means "ads off", never "all
     * ads on". Throws on malformed JSON; callers keep the previous config.
     */
    internal fun parseJson(raw: String): RemoteAdConfig {
        // Body size cap for every source (GitHub, RTDB snapshot JSON,
        // Remote Config JSON, cache): an oversized payload is treated
        // as malformed and the previous config is kept.
        require(raw.length <= MAX_CONFIG_BODY_BYTES) { "config body too large" }
        val obj = JSONObject(raw)

        val bannerEnabled = obj.optBoolean("bannerEnabled", false)
        val showBannerOnHome = obj.optBoolean("showBannerOnHome", false)
        val cooldownSec = readLong(
            obj,
            "interstitialCooldownSec",
            RemoteAdConfig.DEFAULT_INTERSTITIAL_COOLDOWN_SEC.toLong(),
        ).coerceIn(15L, 600L).toInt()
        val rewardedThemeEnabled = obj.optBoolean("rewardedThemeEnabled", false)
        val rewardedCooldownSec = RemoteAdConfig.sanitizeRewardedCooldownSec(
            readLong(
                obj,
                "rewardedCooldownSec",
                RemoteAdConfig.DEFAULT_REWARDED_COOLDOWN_SEC.toLong(),
            ),
        )
        val rewardedDailyCap = RemoteAdConfig.sanitizeRewardedDailyCap(
            readLong(
                obj,
                "rewardedDailyCap",
                RemoteAdConfig.DEFAULT_REWARDED_DAILY_CAP.toLong(),
            ),
        )

        val (minReq, latest) = RemoteAdConfig.sanitizeVersionCodes(
            minRequiredRaw = readVersionCode(obj, "minRequiredVersionCode", BuildConfig.VERSION_CODE),
            latestRaw = readVersionCode(obj, "latestVersionCode", BuildConfig.VERSION_CODE),
            currentVersionCode = BuildConfig.VERSION_CODE,
        )
        val updateTitle = obj.optString("updateTitle", RemoteAdConfig.DEFAULT_UPDATE_TITLE)
            .trim()
            .ifBlank { RemoteAdConfig.DEFAULT_UPDATE_TITLE }
            .take(80)
        val updateMessage = obj.optString("updateMessage", RemoteAdConfig.DEFAULT_UPDATE_MESSAGE)
            .trim()
            .ifBlank { RemoteAdConfig.DEFAULT_UPDATE_MESSAGE }
            .take(240)

        return RemoteAdConfig(
            enabled = obj.optBoolean("enabled", false),
            admobEnabled = obj.optBoolean("admobEnabled", false),
            bannerEnabled = bannerEnabled,
            showBannerOnHome = showBannerOnHome,
            showInterstitialAfterMatch = obj.optBoolean("showInterstitialAfterMatch", false),
            interstitialCooldownSec = cooldownSec,
            rewardedThemeEnabled = rewardedThemeEnabled,
            rewardedCooldownSec = rewardedCooldownSec,
            rewardedDailyCap = rewardedDailyCap,
            unityEnabled = obj.optBoolean("unityEnabled", false),
            vungleEnabled = obj.optBoolean("vungleEnabled", true),
            unityGameId = RemoteAdConfig.sanitizePlacementId(obj.optString("unityGameId", "")),
            vungleAppId = RemoteAdConfig.sanitizePlacementId(obj.optString("vungleAppId", "")),
            unityBannerPlacement = RemoteAdConfig.sanitizePlacementId(obj.optString("unityBannerPlacement", "")),
            unityInterstitialPlacement = RemoteAdConfig.sanitizePlacementId(obj.optString("unityInterstitialPlacement", "")),
            unityRewardedPlacement = RemoteAdConfig.sanitizePlacementId(obj.optString("unityRewardedPlacement", "")),
            fullscreenVungleFirst = obj.optBoolean("fullscreenVungleFirst", true),
            vungleBannerPlacement = RemoteAdConfig.sanitizePlacementId(obj.optString("vungleBannerPlacement", "")),
            vungleInterstitialPlacement = RemoteAdConfig.sanitizePlacementId(obj.optString("vungleInterstitialPlacement", "")),
            vungleRewardedPlacement = RemoteAdConfig.sanitizePlacementId(obj.optString("vungleRewardedPlacement", "")),
            playLiveVersionCode = readVersionCode(obj, "playLiveVersionCode", 0),
            minRequiredVersionCode = minReq,
            latestVersionCode = latest,
            updateTitle = updateTitle,
            updateMessage = updateMessage,
            title = obj.optString("title", "").trim().take(60),
            subtitle = obj.optString("subtitle", "").trim().take(90),
            // Sponsor URLs must pass isSafeHttpsUrl (https, public host,
            // no userinfo/non-443 port); anything else drops to blank.
            imageUrl = obj.optString("imageUrl", "").trim()
                .takeIf { RemoteAdConfig.isSafeHttpsUrl(it) }.orEmpty(),
            clickUrl = obj.optString("clickUrl", "").trim()
                .takeIf { RemoteAdConfig.isSafeHttpsUrl(it) }.orEmpty(),
            showOnHome = obj.optBoolean("showOnHome", false),
            showAfterMatch = obj.optBoolean("showAfterMatch", false),
            // Admin announcement/maintenance: nested {enabled,text|message}
            // (RTDB /adminConfig shape) or flat announcementEnabled/... keys.
            announcementEnabled = run {
                val ann = obj.optJSONObject("announcement")
                val on = ann?.optBoolean("enabled", false)
                    ?: obj.optBoolean("announcementEnabled", false)
                val startAt = ann?.optLong("startAt", 0L) ?: obj.optLong("announcementStartAt", 0L)
                val endAt = ann?.optLong("endAt", 0L) ?: obj.optLong("announcementEndAt", 0L)
                val nowMs = System.currentTimeMillis()
                on && (startAt <= 0L || nowMs >= startAt) && (endAt <= 0L || nowMs <= endAt)
            },
            announcementStartAt = obj.optJSONObject("announcement")?.optLong("startAt", 0L)
                ?: obj.optLong("announcementStartAt", 0L),
            announcementEndAt = obj.optJSONObject("announcement")?.optLong("endAt", 0L)
                ?: obj.optLong("announcementEndAt", 0L),
            announcementText = (obj.optJSONObject("announcement")?.optString("text", "")
                ?: obj.optString("announcementText", "")).trim().take(300),
            maintenanceEnabled = obj.optJSONObject("maintenance")?.optBoolean("enabled", false)
                ?: obj.optBoolean("maintenanceEnabled", false),
            maintenanceMessage = (obj.optJSONObject("maintenance")?.optString("message", "")
                ?: obj.optString("maintenanceMessage", "")).trim().take(300),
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
