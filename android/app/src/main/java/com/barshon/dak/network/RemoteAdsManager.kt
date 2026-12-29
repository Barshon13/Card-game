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
    val bannerAdUnitId: String = "",
    val interstitialAdUnitId: String = "",
    val rewardedAdUnitId: String = "",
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
    val isAdMobEnabled: Boolean
        get() = enabled && admobEnabled

    val isBannerEnabled: Boolean
        get() = isAdMobEnabled && bannerEnabled

    val isInterstitialEnabled: Boolean
        get() = isAdMobEnabled && showInterstitialAfterMatch

    val isRewardedEnabled: Boolean
        get() = isAdMobEnabled && rewardedThemeEnabled

    /** True when at least one placement could actually load an ad. */
    val anyAdMobPlacementEnabled: Boolean
        get() = isBannerEnabled || isInterstitialEnabled || isRewardedEnabled

    val hasValidClickUrl: Boolean
        get() = isSafeHttpsUrl(clickUrl)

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
        .put("bannerAdUnitId", bannerAdUnitId)
        .put("interstitialAdUnitId", interstitialAdUnitId)
        .put("rewardedAdUnitId", rewardedAdUnitId)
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

        /**
         * Dak's own AdMob publisher prefix. A remote config (GitHub JSON,
         * RTDB adminConfig, Remote Config JSON, or the cache) may only
         * ever point placements at this publisher: a typo or a compromised
         * config naming another publisher would divert revenue, so any
         * other unit ID is dropped to blank (placement fail-closed off).
         */
        const val AD_UNIT_PUBLISHER_PREFIX = "ca-app-pub-5199665754619722/"

        /** [raw] if it is a Dak-publisher ad unit ID, else blank. */
        fun sanitizeAdUnitId(raw: String?): String {
            val trimmed = raw?.trim().orEmpty()
            if (!trimmed.startsWith(AD_UNIT_PUBLISHER_PREFIX)) return ""
            val suffix = trimmed.removePrefix(AD_UNIT_PUBLISHER_PREFIX)
            return if (suffix.length in 6..20 && suffix.all { it.isDigit() }) trimmed else ""
        }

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
         * Sponsor image/click URLs are https-only: cleartext is blocked
         * by the manifest anyway, so an http sponsor URL could only ever
         * fail (image) or downgrade the click. Pure JVM parsing so the
         * rule is unit-testable.
         */
        fun isSafeHttpsUrl(raw: String?): Boolean {
            val trimmed = raw?.trim().orEmpty()
            if (trimmed.isEmpty() || trimmed.length > 2048) return false
            val uri = runCatching { java.net.URI(trimmed) }.getOrNull() ?: return false
            return uri.scheme?.lowercase() == "https" && !uri.host.isNullOrBlank()
        }
    }
}

typealias RemoteSponsorAd = RemoteAdConfig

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
     * in startup (before consent/ads init). With no cache this is a no-op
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
    suspend fun fetchConfig(context: Context? = null): RemoteAdConfig {
        if (context != null) initialize(context)
        // Backstop: even if a stage misbehaves past its own cap, the
        // mutex is released and the current config is kept instead of
        // locking config (kill-switch/force-update) process-wide.
        return withTimeoutOrNull(OVERALL_FETCH_TIMEOUT_MS) {
            fetchConfigLocked(context)
        } ?: _config.value
    }

    private suspend fun fetchConfigLocked(context: Context?): RemoteAdConfig {
        return fetchMutex.withLock {
            val startGeneration = currentConfigGeneration()
            val now = SystemClock.elapsedRealtime()
            if (_configLoaded.value &&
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
            bannerAdUnitId = parsed.bannerAdUnitId.ifBlank { cached.bannerAdUnitId },
            interstitialAdUnitId = parsed.interstitialAdUnitId.ifBlank {
                cached.interstitialAdUnitId
            },
            rewardedAdUnitId = parsed.rewardedAdUnitId.ifBlank { cached.rewardedAdUnitId },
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
                // Bounds before pixels: a sponsor image is remote input.
                // Reject absurd dimensions (>4096px) outright and sample
                // accepted images to <=1024px so decode cannot OOM.
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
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
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
            } finally {
                conn.disconnect()
            }
        }.getOrNull()
    }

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
        // Publisher-validated: foreign/typo unit IDs drop to blank.
        val bannerId = RemoteAdConfig.sanitizeAdUnitId(obj.optString("bannerAdUnitId", ""))
        val interstitialId =
            RemoteAdConfig.sanitizeAdUnitId(obj.optString("interstitialAdUnitId", ""))
        val rewardedId = RemoteAdConfig.sanitizeAdUnitId(obj.optString("rewardedAdUnitId", ""))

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
            bannerAdUnitId = bannerId,
            interstitialAdUnitId = interstitialId,
            rewardedAdUnitId = rewardedId,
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
            // Sponsor URLs are https-only; anything else drops to blank.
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
