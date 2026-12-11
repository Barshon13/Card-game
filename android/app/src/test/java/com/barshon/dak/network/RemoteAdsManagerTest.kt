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
        assertEquals("", cfg.bannerAdUnitId)
        assertEquals("", cfg.interstitialAdUnitId)
        assertEquals("", cfg.rewardedAdUnitId)
        assertFalse(cfg.isDisplayable)
        // No force/soft update from defaults.
        assertEquals(BuildConfig.VERSION_CODE, cfg.minRequiredVersionCode)
        assertEquals(BuildConfig.VERSION_CODE, cfg.latestVersionCode)
    }

    @Test
    fun `update config defaults are ads off`() {
        val cfg = UpdateConfig()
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
        assertEquals("", cfg.bannerAdUnitId)
        assertEquals("", cfg.interstitialAdUnitId)
        assertEquals("", cfg.rewardedAdUnitId)
    }

    @Test
    fun `partial json only enables explicitly set flags`() {
        val cfg = RemoteAdsManager.parseJson(
            """{"admobEnabled":true,"bannerAdUnitId":"ca-app-pub-1/2"}""",
        )
        assertTrue(cfg.admobEnabled)
        assertEquals("ca-app-pub-1/2", cfg.bannerAdUnitId)
        // Everything not mentioned stays off / blank (no test-ID fallback).
        assertFalse(cfg.bannerEnabled)
        assertFalse(cfg.showBannerOnHome)
        assertFalse(cfg.showInterstitialAfterMatch)
        assertFalse(cfg.rewardedThemeEnabled)
        assertEquals("", cfg.interstitialAdUnitId)
        assertEquals("", cfg.rewardedAdUnitId)
    }

    @Test
    fun `blank unit ids stay blank`() {
        val cfg = RemoteAdsManager.parseJson(
            """{"admobEnabled":true,"bannerEnabled":true,"bannerAdUnitId":"  "}""",
        )
        assertEquals("", cfg.bannerAdUnitId)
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
            bannerAdUnitId = "ca-app-pub-1/2",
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
        assertEquals(original.bannerAdUnitId, restored.bannerAdUnitId)
        assertEquals(original.minRequiredVersionCode, restored.minRequiredVersionCode)
        assertEquals(original.latestVersionCode, restored.latestVersionCode)
        assertEquals(original.title, restored.title)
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
}
