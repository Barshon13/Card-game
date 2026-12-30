package com.barshon.dak.network

import com.barshon.dak.BuildConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * P0-5 fail-closed remote config: compiled defaults, missing/partial/malformed
 * JSON, and the anti-brick version-code sanity bound.
 */
class RemoteAdsManagerTest {

    @Test
    fun `compiled defaults are all ads off with blank unit ids`() {
        val cfg = RemoteAdConfig()
        assertFalse(cfg.enabled)
        assertFalse(cfg.admobEnabled)
        assertFalse(cfg.bannerEnabled)
        assertFalse(cfg.showBannerOnHome)
        assertFalse(cfg.showInterstitialAfterMatch)
        assertFalse(cfg.rewardedThemeEnabled)
        assertFalse(cfg.showOnHome)
        assertFalse(cfg.showAfterMatch)
        assertFalse(cfg.isDisplayable)
        // No force/soft update from defaults.
        assertEquals(BuildConfig.VERSION_CODE, cfg.minRequiredVersionCode)
        assertEquals(BuildConfig.VERSION_CODE, cfg.latestVersionCode)
    }

    @Test
    fun `update config defaults are ads off`() {
        val cfg = RemoteAdConfig()
        assertFalse(cfg.admobEnabled)
        assertFalse(cfg.bannerEnabled)
        assertFalse(cfg.rewardedThemeEnabled)
        assertFalse(cfg.isForceUpdateRequired)
        assertFalse(cfg.isSoftUpdateAvailable)
    }

    @Test
    fun `empty json object means ads off not all on`() {
        val cfg = RemoteAdsManager.parseJson("{}")
        assertFalse(cfg.enabled)
        assertFalse(cfg.admobEnabled)
        assertFalse(cfg.bannerEnabled)
        assertFalse(cfg.showBannerOnHome)
        assertFalse(cfg.showInterstitialAfterMatch)
        assertFalse(cfg.rewardedThemeEnabled)
    }

    @Test
    fun `partial json only enables explicitly set flags`() {
        val cfg = RemoteAdsManager.parseJson(
            """{"admobEnabled":true}""",
        )
        assertTrue(cfg.admobEnabled)
        // Everything not mentioned stays off / blank (no test-ID fallback).
        assertFalse(cfg.bannerEnabled)
        assertFalse(cfg.showBannerOnHome)
        assertFalse(cfg.showInterstitialAfterMatch)
        assertFalse(cfg.rewardedThemeEnabled)
    }

    @Test
    fun `legacy admob unit ids in json are ignored`() {
        val cfg = RemoteAdsManager.parseJson(
            """{"admobEnabled":true,"bannerEnabled":true,"bannerAdUnitId":"ca-app-pub-1/2"}""",
        )
        assertTrue(cfg.admobEnabled)
        assertTrue(cfg.bannerEnabled)
    }

    @Test
    fun `explicit ads off json parses as off`() {
        // Shape of the live remote-ads.json while ads are disabled.
        val cfg = RemoteAdsManager.parseJson(
            """
            {
              "enabled": false,
              "admobEnabled": false,
              "bannerEnabled": false,
              "showBannerOnHome": true,
              "showInterstitialAfterMatch": true,
              "rewardedThemeEnabled": true,
              "minRequiredVersionCode": 21,
              "latestVersionCode": 25
            }
            """.trimIndent(),
        )
        assertFalse(cfg.admobEnabled)
        assertFalse(cfg.bannerEnabled)
        assertEquals(21, cfg.minRequiredVersionCode)
        assertEquals(25, cfg.latestVersionCode)
    }

    @Test
    fun `malformed json throws so callers keep previous config`() {
        for (raw in listOf("", "not json", "{", "[1,2]", "null")) {
            try {
                RemoteAdsManager.parseJson(raw)
                fail("expected parse failure for: $raw")
            } catch (expected: Exception) {
                // Expected: fetch layer treats this as failure and keeps
                // the last-known-good / all-off config.
            }
        }
    }

    @Test
    fun `config round trips through json for last known good cache`() {
        val original = RemoteAdConfig(
            enabled = true,
            admobEnabled = true,
            bannerEnabled = true,
            showBannerOnHome = true,
            rewardedThemeEnabled = true,
            minRequiredVersionCode = 21,
            latestVersionCode = 25,
            title = "DAK",
        )
        val restored = RemoteAdsManager.parseJson(original.toJsonString())
        assertEquals(original.enabled, restored.enabled)
        assertEquals(original.admobEnabled, restored.admobEnabled)
        assertEquals(original.bannerEnabled, restored.bannerEnabled)
        assertEquals(original.showBannerOnHome, restored.showBannerOnHome)
        assertEquals(original.rewardedThemeEnabled, restored.rewardedThemeEnabled)
        assertEquals(original.minRequiredVersionCode, restored.minRequiredVersionCode)
        assertEquals(original.latestVersionCode, restored.latestVersionCode)
        assertEquals(original.title, restored.title)
    }

    @Test
    fun `fullscreen vungle first defaults on and remote can flip it`() {
        // v50: Unity rewarded ran ~180s; missing field keeps Vungle-first.
        assertEquals(true, RemoteAdConfig().fullscreenVungleFirst)
        assertEquals(true, RemoteAdsManager.parseJson("{}").fullscreenVungleFirst)
        assertEquals(
            false,
            RemoteAdsManager.parseJson("{\"fullscreenVungleFirst\":false}")
                .fullscreenVungleFirst,
        )
        val restored = RemoteAdsManager.parseJson(
            RemoteAdConfig(fullscreenVungleFirst = false).toJsonString(),
        )
        assertEquals(false, restored.fullscreenVungleFirst)
    }

    @Test
    fun `vungle only by default and network codes are remote`() {
        assertEquals(false, RemoteAdConfig().unityEnabled)
        assertEquals(true, RemoteAdConfig().vungleEnabled)
        val missing = RemoteAdsManager.parseJson("{}")
        assertEquals(false, missing.unityEnabled)
        assertEquals(true, missing.vungleEnabled)
        val parsed = RemoteAdsManager.parseJson(
            "{\"unityEnabled\":true,\"vungleEnabled\":false," +
                "\"unityGameId\":\"123456\",\"vungleAppId\":\"abc123\"}",
        )
        assertEquals(true, parsed.unityEnabled)
        assertEquals(false, parsed.vungleEnabled)
        assertEquals("123456", parsed.unityGameId)
        assertEquals("abc123", parsed.vungleAppId)
        val restored = RemoteAdsManager.parseJson(parsed.toJsonString())
        assertEquals(true, restored.unityEnabled)
        assertEquals(false, restored.vungleEnabled)
        assertEquals("123456", restored.unityGameId)
        assertEquals("abc123", restored.vungleAppId)
    }

    @Test
    fun `vungle placements and announcement schedule parse and round trip`() {
        val parsed = RemoteAdsManager.parseJson(
            "{\"vungleRewardedPlacement\":\"DAK_REWARDED-8122290\"," +
                "\"playLiveVersionCode\":50," +
                "\"announcement\":{\"enabled\":true,\"text\":\"hi\"," +
                "\"startAt\":9999999999999,\"endAt\":0}}",
        )
        assertEquals("DAK_REWARDED-8122290", parsed.vungleRewardedPlacement)
        assertEquals(50, parsed.playLiveVersionCode)
        // Future schedule: announcement not active yet.
        assertEquals(false, parsed.announcementEnabled)
        assertEquals(9999999999999L, parsed.announcementStartAt)
        val restored = RemoteAdsManager.parseJson(
            RemoteAdConfig(
                vungleBannerPlacement = "DAK_BANNER-2382960",
                announcementEnabled = true, announcementText = "hi",
            ).toJsonString(),
        )
        assertEquals("DAK_BANNER-2382960", restored.vungleBannerPlacement)
        assertEquals(true, restored.announcementEnabled)
    }

    @Test
    fun `sane version codes pass through`() {
        val (min, latest) = RemoteAdConfig.sanitizeVersionCodes(21, 25, 25)
        assertEquals(21, min)
        assertEquals(25, latest)
    }

    @Test
    fun `force update to a near future version is honored`() {
        val (min, latest) = RemoteAdConfig.sanitizeVersionCodes(26, 26, 25)
        assertEquals(26, min)
        assertEquals(26, latest)
    }

    @Test
    fun `typo min required far ahead is ignored instead of bricking`() {
        // 210 instead of 21, latest 25, installed 25.
        val (min, latest) = RemoteAdConfig.sanitizeVersionCodes(210, 25, 25)
        assertEquals(25, latest)
        assertTrue("min must not force update, was $min", min <= 25)
    }

    @Test
    fun `absurd latest and min together are ignored`() {
        val (min, latest) = RemoteAdConfig.sanitizeVersionCodes(210, 210, 25)
        assertEquals(25, latest)
        assertTrue(min <= 25)
    }

    @Test
    fun `non positive version codes are ignored`() {
        val (min, latest) = RemoteAdConfig.sanitizeVersionCodes(0, -3, 25)
        assertEquals(25, latest)
        assertTrue(min in 1..25)
    }

    @Test
    fun `latest below min is raised to min`() {
        val (min, latest) = RemoteAdConfig.sanitizeVersionCodes(26, 25, 25)
        assertEquals(26, min)
        assertEquals(26, latest)
    }

    @Test
    fun `absurd version codes in json are clamped`() {
        val cfg = RemoteAdsManager.parseJson(
            """{"minRequiredVersionCode":210,"latestVersionCode":25}""",
        )
        assertEquals(25, cfg.latestVersionCode)
        assertTrue(cfg.minRequiredVersionCode <= BuildConfig.VERSION_CODE)
    }

    @Test
    fun `master enabled false turns every admob placement off`() {
        val cfg = RemoteAdConfig(
            enabled = false,
            admobEnabled = true,
            bannerEnabled = true,
            showInterstitialAfterMatch = true,
            rewardedThemeEnabled = true,
        )
        assertFalse(cfg.isDirectAdsEnabled)
        assertFalse(cfg.isBannerEnabled)
        assertFalse(cfg.isInterstitialEnabled)
        assertFalse(cfg.isRewardedEnabled)
        assertFalse(cfg.anyPlacementEnabled)
    }

    @Test
    fun `blank legacy unit id does not disable direct placements`() {
        // v48: Unity/Vungle placements are compiled in; the legacy
        // AdMob unit-ID fields must not gate direct ads.
        val cfg = RemoteAdConfig(
            enabled = true,
            admobEnabled = true,
            bannerEnabled = true,
            rewardedThemeEnabled = true,
        )
        assertTrue(cfg.isBannerEnabled)
        assertTrue(cfg.isRewardedEnabled)
        assertTrue(cfg.anyPlacementEnabled)
    }

    @Test
    fun `remote config fallback cannot turn ads on over github kill switch`() {
        val base = RemoteAdConfig() // GitHub ads-off / defaults
        val candidate = RemoteAdConfig(
            enabled = true,
            admobEnabled = true,
            bannerEnabled = true,
            showInterstitialAfterMatch = true,
            rewardedThemeEnabled = true,
            minRequiredVersionCode = 26,
            latestVersionCode = 27,
        )
        val merged = RemoteAdConfig.mergeRemoteConfigFallback(base, candidate)
        assertFalse(merged.enabled)
        assertFalse(merged.admobEnabled)
        assertFalse(merged.anyPlacementEnabled)
        // Update-version fields may still come from Remote Config.
        assertEquals(26, merged.minRequiredVersionCode)
        assertEquals(27, merged.latestVersionCode)
    }

    @Test
    fun `remote config fallback can turn ads further off`() {
        val base = RemoteAdConfig(
            enabled = true,
            admobEnabled = true,
            bannerEnabled = true,
        )
        val merged = RemoteAdConfig.mergeRemoteConfigFallback(
            base,
            RemoteAdConfig(enabled = true, admobEnabled = false),
        )
        assertFalse(merged.isDirectAdsEnabled)
        assertFalse(merged.isBannerEnabled)
        // Unit IDs still come from the GitHub-derived base.
    }

    @Test
    fun `cache ttl expires stale ads on and force update`() {
        val now = 1_700_000_000_000L
        val cached = RemoteAdConfig(
            enabled = true,
            admobEnabled = true,
            minRequiredVersionCode = 99,
            latestVersionCode = 99,
        )
        val freshAt = now - RemoteAdConfig.CACHE_TTL_MS + 1
        assertEquals(cached, RemoteAdConfig.effectiveCachedConfig(cached, freshAt, now))
        val staleAt = now - RemoteAdConfig.CACHE_TTL_MS - 1
        val expired = RemoteAdConfig.effectiveCachedConfig(cached, staleAt, now)
        assertFalse(expired.admobEnabled)
        assertEquals(BuildConfig.VERSION_CODE, expired.minRequiredVersionCode)
    }

    @Test
    fun `legacy and future cache timestamps are expired`() {
        val now = 1_700_000_000_000L
        assertFalse(RemoteAdConfig.isCacheFresh(0L, now))
        assertFalse(RemoteAdConfig.isCacheFresh(now + 24 * 60 * 60 * 1000L, now))
        assertTrue(RemoteAdConfig.isCacheFresh(now - 60_000L, now))
    }

    @Test
    fun `interstitial cooldown survives process death via monotonic delta`() {
        val wall = 1_700_000_000_000L
        // Shown 60s ago (same boot): 120s of the 180s cooldown remain,
        // even if the wall clock was wound forward meanwhile.
        val remaining = interstitialCooldownRemainingMs(
            lastShownWallMs = wall,
            lastShownElapsedMs = 500_000L,
            nowWallMs = wall + 24 * 60 * 60 * 1000L,
            nowElapsedMs = 560_000L,
            cooldownSec = 180,
        )
        assertEquals(120_000L, remaining)
    }

    @Test
    fun `interstitial cooldown wall fallback is clamped`() {
        val wall = 1_700_000_000_000L
        // Reboot (elapsed reset) + clock wound back: full cooldown, no more.
        assertEquals(
            180_000L,
            interstitialCooldownRemainingMs(wall, 500_000L, wall - 86_400_000L, 10_000L, 180),
        )
        // Reboot + 60s wall elapsed: 120s remain.
        assertEquals(
            120_000L,
            interstitialCooldownRemainingMs(wall, 500_000L, wall + 60_000L, 10_000L, 180),
        )
        // Never shown / cooldown over.
        assertEquals(0L, interstitialCooldownRemainingMs(0L, 0L, wall, 10_000L, 180))
        assertEquals(
            0L,
            interstitialCooldownRemainingMs(wall, 500_000L, wall + 999_000L, 900_000L, 180),
        )
    }

    @Test
    fun `rewarded cooldown and daily cap default when fields missing`() {
        val cfg = RemoteAdsManager.parseJson("{}")
        assertEquals(900, cfg.rewardedCooldownSec)
        assertEquals(8, cfg.rewardedDailyCap)
        assertEquals(900, RemoteAdConfig().rewardedCooldownSec)
        assertEquals(8, RemoteAdConfig().rewardedDailyCap)
    }

    @Test
    fun `rewarded cooldown and daily cap parse and clamp`() {
        val cfg = RemoteAdsManager.parseJson(
            """{"rewardedCooldownSec": 600, "rewardedDailyCap": 5}""",
        )
        assertEquals(600, cfg.rewardedCooldownSec)
        assertEquals(5, cfg.rewardedDailyCap)
        // Cooldown floor: explicit 0 / tiny values clamp to the sane
        // 60s minimum gap; absurd values clamp to one day.
        assertEquals(
            60,
            RemoteAdsManager.parseJson("""{"rewardedCooldownSec": 0}""").rewardedCooldownSec,
        )
        assertEquals(
            60,
            RemoteAdsManager.parseJson("""{"rewardedCooldownSec": 5}""").rewardedCooldownSec,
        )
        assertEquals(
            86_400,
            RemoteAdsManager.parseJson("""{"rewardedCooldownSec": 999999}""").rewardedCooldownSec,
        )
        // Fail-safe cap: non-positive means the default, never unlimited.
        assertEquals(
            8,
            RemoteAdsManager.parseJson("""{"rewardedDailyCap": 0}""").rewardedDailyCap,
        )
        assertEquals(
            8,
            RemoteAdsManager.parseJson("""{"rewardedDailyCap": -3}""").rewardedDailyCap,
        )
        assertEquals(
            20,
            RemoteAdsManager.parseJson("""{"rewardedDailyCap": 500}""").rewardedDailyCap,
        )
    }

    @Test
    fun `rewarded cooldown and daily cap round trip through cache json`() {
        val original = RemoteAdConfig(rewardedCooldownSec = 600, rewardedDailyCap = 5)
        val restored = RemoteAdsManager.parseJson(original.toJsonString())
        assertEquals(600, restored.rewardedCooldownSec)
        assertEquals(5, restored.rewardedDailyCap)
    }

    @Test
    fun `rewarded cooldown remaining uses monotonic delta and expires`() {
        val wall = 1_700_000_000_000L
        // Shown 5 min ago, 15 min cooldown: 10 min remain even if the
        // wall clock was wound forward meanwhile.
        assertEquals(
            600_000L,
            rewardedCooldownRemainingMs(wall, 500_000L, wall + 86_400_000L, 800_000L, 900),
        )
        // Cooldown fully elapsed / never shown / explicitly off.
        assertEquals(
            0L,
            rewardedCooldownRemainingMs(wall, 500_000L, wall + 900_000L, 1_400_000L, 900),
        )
        assertEquals(0L, rewardedCooldownRemainingMs(0L, 0L, wall, 10_000L, 900))
        assertEquals(
            0L,
            rewardedCooldownRemainingMs(wall, 500_000L, wall, 500_000L, 0),
        )
    }

    @Test
    fun `rewarded daily cap blocks at cap and resets next day`() {
        assertFalse(rewardedDailyCapReached("2026-12-13", 7, "2026-12-13", 8))
        assertTrue(rewardedDailyCapReached("2026-12-13", 8, "2026-12-13", 8))
        assertTrue(rewardedDailyCapReached("2026-12-13", 9, "2026-12-13", 8))
        // Yesterday's count never blocks today; no stored state is fine.
        assertFalse(rewardedDailyCapReached("2026-12-12", 8, "2026-12-13", 8))
        assertFalse(rewardedDailyCapReached(null, 0, "2026-12-13", 8))
        // Fail-safe: non-positive cap means the default 8.
        assertTrue(rewardedDailyCapReached("2026-12-13", 8, "2026-12-13", 0))
        assertFalse(rewardedDailyCapReached("2026-12-13", 7, "2026-12-13", 0))
    }

    @Test
    fun `admin announcement and maintenance parse nested and flat, ads stay off`() {
        val nested = RemoteAdsManager.parseJson(
            """{"enabled":false,"announcement":{"enabled":true,"text":"Hello"},
               "maintenance":{"enabled":true,"message":"Back soon"}}""",
        )
        assertTrue(nested.announcementEnabled)
        assertEquals("Hello", nested.announcementText)
        assertTrue(nested.maintenanceEnabled)
        assertEquals("Back soon", nested.maintenanceMessage)
        assertFalse(nested.isDirectAdsEnabled)

        val flat = RemoteAdsManager.parseJson(
            """{"announcementEnabled":true,"announcementText":"Hi",
               "maintenanceEnabled":false,"maintenanceMessage":""}""",
        )
        assertTrue(flat.announcementEnabled)
        assertEquals("Hi", flat.announcementText)
        assertFalse(flat.maintenanceEnabled)

        // Round-trip through the last-known-good cache shape.
        val roundTrip = RemoteAdsManager.parseJson(nested.toJsonString())
        assertEquals(nested.announcementText, roundTrip.announcementText)
        assertEquals(nested.maintenanceMessage, roundTrip.maintenanceMessage)
        assertTrue(roundTrip.maintenanceEnabled)

        // Defaults: no announcement, no maintenance.
        val defaults = RemoteAdsManager.parseJson("{}")
        assertFalse(defaults.announcementEnabled)
        assertFalse(defaults.maintenanceEnabled)
    }

    @Test
    fun `next rewarded daily state increments today and resets tomorrow`() {
        assertEquals(
            "2026-12-13" to 4,
            nextRewardedDailyState("2026-12-13", 3, "2026-12-13"),
        )
        assertEquals(
            "2026-12-14" to 1,
            nextRewardedDailyState("2026-12-13", 8, "2026-12-14"),
        )
        assertEquals("2026-12-13" to 1, nextRewardedDailyState(null, 0, "2026-12-13"))
    }

    @Test
    fun `direct placements enabled by flags alone without legacy unit ids`() {
        val cfg = RemoteAdsManager.parseJson(
            """{"enabled":true,"admobEnabled":true,"bannerEnabled":true,
               "bannerAdUnitId":"ca-app-pub-1234567890123456/6076513556"}""",
        )
        // v48+: direct Unity/Vungle placements need no AdMob unit ID.
        assertTrue(cfg.isBannerEnabled)
    }

    @Test
    fun `sponsor urls are https only`() {
        assertTrue(RemoteAdConfig.isSafeHttpsUrl("https://example.com/ad.png"))
        assertTrue(RemoteAdConfig.isSafeHttpsUrl("https://cdn.example.co.uk:443/ad.png"))
        assertTrue(RemoteAdConfig.isSafeHttpsUrl("https://8.8.8.8/ad.png"))
        assertTrue(RemoteAdConfig.isSafeHttpsUrl("https://[2606:4700:4700::1111]/ad.png"))
        assertFalse(RemoteAdConfig.isSafeHttpsUrl("http://example.com/ad.png"))
        assertFalse(RemoteAdConfig.isSafeHttpsUrl("javascript:alert(1)"))
        assertFalse(RemoteAdConfig.isSafeHttpsUrl(""))
        assertFalse(RemoteAdConfig.isSafeHttpsUrl(null))
        // Userinfo lookalikes and non-443 ports.
        assertFalse(RemoteAdConfig.isSafeHttpsUrl("https://example.com@evil.example/"))
        assertFalse(RemoteAdConfig.isSafeHttpsUrl("https://user:pass@example.com/"))
        assertFalse(RemoteAdConfig.isSafeHttpsUrl("https://example.com:8443/ad.png"))
        assertFalse(RemoteAdConfig.isSafeHttpsUrl("https://example.com:80/ad.png"))
        // Loopback / private / link-local / CGNAT / reserved IPv4,
        // including inet_aton spellings resolvers still honour.
        for (host in listOf(
            "127.0.0.1", "127.1", "2130706433", "0177.0.0.1", "0x7f000001",
            "10.0.0.5", "172.16.0.1", "172.31.255.255", "192.168.1.1",
            "169.254.169.254", "100.64.0.1", "0.0.0.0", "224.0.0.1",
            "255.255.255.255", "192.0.2.1", "198.51.100.1", "203.0.113.1",
        )) {
            assertFalse(host, RemoteAdConfig.isSafeHttpsUrl("https://$host/ad.png"))
        }
        // Single-label and internal-suffix hostnames.
        for (host in listOf(
            "localhost", "router", "printer.local", "nas.home",
            "db.internal", "host.lan", "metadata.google.internal",
        )) {
            assertFalse(host, RemoteAdConfig.isSafeHttpsUrl("https://$host/ad.png"))
        }
        // Non-global IPv6: loopback, ULA, link-local, multicast,
        // IPv4-mapped, documentation, Teredo/6to4 tunnelling.
        for (host in listOf(
            "[::1]", "[::]", "[fd00::1]", "[fe80::1]", "[ff02::1]",
            "[::ffff:127.0.0.1]", "[::ffff:8.8.8.8]", "[2001:db8::1]",
            "[2001::1]", "[2002:7f00:1::1]",
        )) {
            assertFalse(host, RemoteAdConfig.isSafeHttpsUrl("https://$host/ad.png"))
        }
        val cfg = RemoteAdsManager.parseJson(
            """{"imageUrl":"http://example.com/a.png","clickUrl":"https://example.com"}""",
        )
        assertEquals("", cfg.imageUrl)
        assertEquals("https://example.com", cfg.clickUrl)
    }

    @Test
    fun `oversized config body is rejected`() {
        val huge = "{\"title\":\"" + "x".repeat(RemoteAdsManager.MAX_CONFIG_BODY_BYTES) + "\"}"
        try {
            RemoteAdsManager.parseJson(huge)
            fail("expected oversized config to throw")
        } catch (expected: Exception) {
            // Fetch layer keeps the previous config.
        }
    }

    @Test
    fun `daily cap now resists clock forward same boot`() {
        val wall = 1_700_000_000_000L
        // Clock wound forward a day, only 60s of monotonic time passed:
        // effective now is still ~the anchor day, so the cap day holds.
        assertEquals(
            wall + 60_000L,
            effectiveRewardedNowMs(wall, 500_000L, wall + 86_400_000L, 560_000L),
        )
        // Clock wound backward: effective now still advances monotonically.
        assertEquals(
            wall + 60_000L,
            effectiveRewardedNowMs(wall, 500_000L, wall - 86_400_000L, 560_000L),
        )
        // Reboot (elapsed reset) or no anchor: wall clock is trusted.
        assertEquals(
            wall + 86_400_000L,
            effectiveRewardedNowMs(wall, 500_000L, wall + 86_400_000L, 10_000L),
        )
        assertEquals(wall, effectiveRewardedNowMs(0L, 0L, wall, 10_000L))
    }

    @Test
    fun `ad retry delay backs off then caps and never stops`() {
        assertEquals(30_000L, adRetryDelayMs(0))
        assertEquals(60_000L, adRetryDelayMs(1))
        assertEquals(120_000L, adRetryDelayMs(2))
        // Beyond 3 attempts the delay stays capped (retries continue).
        assertEquals(120_000L, adRetryDelayMs(3))
        assertEquals(120_000L, adRetryDelayMs(50))
    }

    @Test
    fun `soft update snooze holds for same release and yields to newer`() {
        val now = 1_700_000_000_000L
        val until = now + 3L * 24 * 60 * 60 * 1000
        assertTrue(isSoftUpdateSnoozed(until, 38, 38, now))
        assertTrue(isSoftUpdateSnoozed(until, 38, 37, now))
        assertFalse(isSoftUpdateSnoozed(until, 38, 39, now))
        assertFalse(isSoftUpdateSnoozed(until, 38, 38, until + 1))
        assertFalse(isSoftUpdateSnoozed(0L, 0, 38, now))
    }
}
